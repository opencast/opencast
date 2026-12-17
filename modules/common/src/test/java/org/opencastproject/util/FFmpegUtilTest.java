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

package org.opencastproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;

public class FFmpegUtilTest {

  private static BundleContext bundleContext(String key, String value) {
    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bc.getProperty(key)).andReturn(value).anyTimes();
    EasyMock.replay(bc);
    return bc;
  }

  @Test
  public void testDefaults() {
    assertEquals("ffmpeg", FFmpegUtil.ffmpegBinary(null));
    assertEquals("ffprobe", FFmpegUtil.ffprobeBinary(null));
    assertEquals("ffmpeg", FFmpegUtil.ffmpegBinary(bundleContext(FFmpegUtil.FFMPEG_BINARY_CONFIG, null)));
    assertEquals("ffprobe", FFmpegUtil.ffprobeBinary(bundleContext(FFmpegUtil.FFPROBE_BINARY_CONFIG, null)));
  }

  @Test
  public void testBlankFallsBackToDefault() {
    assertEquals("ffmpeg", FFmpegUtil.ffmpegBinary(bundleContext(FFmpegUtil.FFMPEG_BINARY_CONFIG, "  ")));
    assertEquals("ffprobe", FFmpegUtil.ffprobeBinary(bundleContext(FFmpegUtil.FFPROBE_BINARY_CONFIG, "")));
  }

  @Test
  public void testConfiguredBinary() {
    assertEquals("/opt/ffmpeg/ffmpeg",
        FFmpegUtil.ffmpegBinary(bundleContext(FFmpegUtil.FFMPEG_BINARY_CONFIG, " /opt/ffmpeg/ffmpeg ")));
    assertEquals("ffmpeg7", FFmpegUtil.ffmpegBinary(bundleContext(FFmpegUtil.FFMPEG_BINARY_CONFIG, "ffmpeg7")));
    assertEquals("/opt/ffmpeg/ffprobe",
        FFmpegUtil.ffprobeBinary(bundleContext(FFmpegUtil.FFPROBE_BINARY_CONFIG, "/opt/ffmpeg/ffprobe")));
  }
}
