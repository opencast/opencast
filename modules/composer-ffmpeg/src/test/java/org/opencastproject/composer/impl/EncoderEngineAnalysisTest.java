/*
 * Licensed to The Apereo Foundation under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional
 * information regarding copyright ownership.
 *
 *
 * The Apereo Foundation licenses this file to you under the Educational
 * Community License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License
 * at:
 *
 *   http://opensource.org/licenses/ecl2.txt
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 */

package org.opencastproject.composer.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

public class EncoderEngineAnalysisTest {

  /** Output of FFmpeg's loudnorm filter with print_format=json, shortened */
  private static final String LOUDNORM_OUTPUT = String.join("\n",
      "Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'in.mp4':",
      "  Metadata:",
      "    encoder         : Lavf62.3.100",
      "Stream mapping:",
      "  Stream #0:1 -> #0:0 (aac (native) -> pcm_s16le (native))",
      "[Parsed_loudnorm_0 @ 0x7f20b8004940] ",
      "{",
      "\t\"input_i\" : \"-24.51\",",
      "\t\"input_tp\" : \"-7.77\",",
      "\t\"input_lra\" : \"2.60\",",
      "\t\"input_thresh\" : \"-34.75\",",
      "\t\"output_i\" : \"-16.10\",",
      "\t\"output_tp\" : \"-1.50\",",
      "\t\"output_lra\" : \"1.80\",",
      "\t\"output_thresh\" : \"-26.41\",",
      "\t\"normalization_type\" : \"dynamic\",",
      "\t\"target_offset\" : \"0.10\"",
      "}",
      "[out#0/null @ 0x55ddb62bd700] video:0KiB audio:1875KiB subtitle:0KiB other streams:0KiB",
      "size=N/A time=00:00:05.00 bitrate=N/A speed= 112x elapsed=0:00:00.04",
      "");

  @Test
  public void testParseLoudnormOutput() {
    Map<String, String> result = EncoderEngine.parseAnalysisOutput(LOUDNORM_OUTPUT);
    assertEquals(10, result.size());
    assertEquals("-24.51", result.get("analysis.input_i"));
    assertEquals("-7.77", result.get("analysis.input_tp"));
    assertEquals("2.60", result.get("analysis.input_lra"));
    assertEquals("-34.75", result.get("analysis.input_thresh"));
    assertEquals("0.10", result.get("analysis.target_offset"));
    assertEquals("dynamic", result.get("analysis.normalization_type"));
  }

  @Test
  public void testParseUsesLastJsonObject() {
    String output = "{\"a\": \"1\"}\nsome output\n{\n\"a\": 2, \"b\": true\n}\nmore output\n";
    assertEquals(Map.of("analysis.a", "2", "analysis.b", "true"), EncoderEngine.parseAnalysisOutput(output));
  }

  @Test
  public void testParseIgnoresNonPrimitiveValues() {
    String output = "{\"a\": \"1\", \"b\": {\"c\": \"2\"}, \"d\": [1, 2], \"e\": null}";
    assertEquals(Map.of("analysis.a", "1"), EncoderEngine.parseAnalysisOutput(output));
  }

  @Test
  public void testParseIgnoresUnsafeValues() {
    String output = "{\"a\": \"-1.5\", \"b\": \"1 -y /tmp/x\", \"c\": \"#{in.video.path}\", \"d\": \"'\"}";
    assertEquals(Map.of("analysis.a", "-1.5"), EncoderEngine.parseAnalysisOutput(output));
  }

  @Test
  public void testParseWithoutJson() {
    assertTrue(EncoderEngine.parseAnalysisOutput("").isEmpty());
    assertTrue(EncoderEngine.parseAnalysisOutput("no json here\n").isEmpty());
    assertTrue(EncoderEngine.parseAnalysisOutput("unbalanced }\n").isEmpty());
    assertTrue(EncoderEngine.parseAnalysisOutput("{ invalid: json: here }").isEmpty());
  }

  @Test
  public void testNonFiniteValues() {
    assertFalse(EncoderEngine.hasNonFiniteValue(EncoderEngine.parseAnalysisOutput(LOUDNORM_OUTPUT)));
    assertFalse(EncoderEngine.hasNonFiniteValue(Map.of()));
    assertFalse(EncoderEngine.hasNonFiniteValue(Map.of("analysis.a", "information", "analysis.b", "-0.0")));
    for (String value : List.of("inf", "-inf", "+inf", " -inf ", "Infinity", "-Infinity", "nan", "NaN", "-nan")) {
      assertTrue(EncoderEngine.hasNonFiniteValue(Map.of("analysis.a", "1", "analysis.b", value)), value);
    }
  }

  @Test
  public void testAnalysisResultsInNestedConditionalExtension() throws Exception {
    EncoderEngine engine = new EncoderEngine("ffmpeg");
    Method buildCommand = EncoderEngine.class.getDeclaredMethod("buildCommand", String.class, Map.class);
    buildCommand.setAccessible(true);

    // Analysis results used in a conditional extension which itself is part of another conditional extension
    Map<String, String> params = Map.of(
        "ffmpeg.command.if-height-geq-720", "-s 1280x720 #{if-analyzed} high.mp4",
        EncoderEngine.IF_ANALYZED, "-af volume=#{analysis.gain}dB",
        "analysis.gain", "3.5");
    @SuppressWarnings("unchecked")
    List<String> command = (List<String>) buildCommand.invoke(engine,
        "-i in.mp4 #{if-analyzed} low.mp4 #{if-height-geq-720}", params);
    assertEquals(List.of("ffmpeg", "-nostdin", "-nostats", "-i", "in.mp4", "-af", "volume=3.5dB", "low.mp4",
        "-s", "1280x720", "-af", "volume=3.5dB", "high.mp4"), command);

    // Without analysis results, the conditional part is removed
    @SuppressWarnings("unchecked")
    List<String> commandWithoutAnalysis = (List<String>) buildCommand.invoke(engine,
        "-i in.mp4 #{if-analyzed} low.mp4", Map.of());
    assertEquals(List.of("ffmpeg", "-nostdin", "-nostats", "-i", "in.mp4", "low.mp4"), commandWithoutAnalysis);
  }
}
