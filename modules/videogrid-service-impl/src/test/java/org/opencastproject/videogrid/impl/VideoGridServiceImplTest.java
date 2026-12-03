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

package org.opencastproject.videogrid.impl;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.capture;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.videogrid.api.VideoGridSection;
import org.opencastproject.workspace.api.Workspace;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class VideoGridServiceImplTest {

  private VideoGridServiceImpl videoGridService;
  private ServiceRegistry serviceRegistry;

  private Track sourceVideoTrack;
  private URI mockUri;

  @TempDir
  private File testFolder;

  @BeforeEach
  public void setUp() throws Exception {
    videoGridService = new VideoGridServiceImpl();

    // Use a file name containing characters which have a special meaning in ffmpeg filter graphs as well as a
    // character outside the basic multilingual plane (encoded as surrogate pair in Java)
    File videoDir = Files.createTempDirectory(testFolder.toPath(), "junit").toFile();
    File videoFile = new File(videoDir, "a b,c;d[e]f'g:h=i\\j\uD83C\uDFA5.mp4");
    FileUtils.copyInputStreamToFile(VideoGridServiceImplTest.class.getResourceAsStream("/video.mp4"), videoFile);

    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    mockUri = new URI("/uri");
    EasyMock.expect(workspace.putInCollection(anyString(),
            anyString(), anyObject())).andReturn(mockUri).anyTimes();
    EasyMock.expect(workspace.get(anyObject(URI.class))).andReturn(videoFile).anyTimes();
    final String directory = Files.createTempDirectory(testFolder.toPath(), "junit").toFile().getAbsolutePath();
    EasyMock.expect(workspace.rootDirectory()).andReturn(directory).anyTimes();

    sourceVideoTrack = (Track) MediaPackageElementParser.getFromXml(IOUtils.toString(
            VideoGridServiceImplTest.class.getResourceAsStream("/composer_test_source_track_video.xml"),
            Charset.defaultCharset()));

    serviceRegistry = EasyMock.createMock(ServiceRegistry.class);
    final Capture<String> type = EasyMock.newCapture();
    final Capture<String> operation = EasyMock.newCapture();
    final Capture<List<String>> args = EasyMock.newCapture();
    EasyMock.expect(serviceRegistry.createJob(capture(type), capture(operation), capture(args), EasyMock.anyFloat()))
            .andAnswer(() -> {
              Job job = new JobImpl(0);
              job.setJobType(type.getValue());
              job.setOperation(operation.getValue());
              job.setArguments(args.getValue());
              job.setPayload(videoGridService.process(job));
              return job;
            }).anyTimes();

    EasyMock.replay(workspace, serviceRegistry);

    videoGridService.setWorkspace(workspace);
    videoGridService.setServiceRegistry(serviceRegistry);
  }

  private VideoGridSection section(String bgColor, VideoGridSection.Tile... tiles) {
    return new VideoGridSection(0, 0, 320, 180, bgColor, 3140, Arrays.asList(tiles));
  }

  private URI payloadUri(Job job) {
    return new Gson().fromJson(job.getPayload(), new TypeToken<URI>() { }.getType());
  }

  @Test
  public void testCreatePartialTrackWithoutVideos() throws Exception {
    Job job = videoGridService.createPartialTrack(section("0xFF00FF"), sourceVideoTrack);
    Assertions.assertEquals(mockUri, payloadUri(job));
  }

  @Test
  public void testCreatePartialTrackWithVideo() throws Exception {
    VideoGridSection.Tile tile = new VideoGridSection.Tile(sourceVideoTrack.getIdentifier(), 320, 240, 500);
    Job job = videoGridService.createPartialTrack(section("0xFF00FF", tile), sourceVideoTrack);
    Assertions.assertEquals(mockUri, payloadUri(job));
  }

  @Test
  public void testInvalidColor() throws Exception {
    Assertions.assertThrows(IllegalArgumentException.class, () -> {
      videoGridService.createPartialTrack(section("0xFF00FF,metadata=mode=print:file=/tmp/x"), sourceVideoTrack);
    });
  }

  @Test
  public void testUnknownTrack() throws Exception {
    Assertions.assertThrows(IllegalArgumentException.class, () -> {
      VideoGridSection.Tile tile = new VideoGridSection.Tile("unknown", 320, 240, 0);
      videoGridService.createPartialTrack(section("0xFF00FF", tile), sourceVideoTrack);
    });
  }

  @Test
  public void testInvalidDimension() throws Exception {
    Assertions.assertThrows(IllegalArgumentException.class, () -> {
      videoGridService.createPartialTrack(
          new VideoGridSection(0, 0, 0, 180, "0xFF00FF", 1000, Collections.emptyList()), sourceVideoTrack);
    });
  }

  @Test
  public void testProcessRejectsCommand() throws Exception {
    // Jobs can be created through the service registry directly, bypassing the service. Make sure that the old
    // argument format (a command line) is never executed.
    Job job = new JobImpl(0);
    job.setJobType(VideoGridServiceImpl.JOB_TYPE);
    job.setOperation("createPartialTrack");
    job.setArguments(Arrays.asList("[\"touch\", \"/tmp/videogrid-test\"]"));
    try {
      videoGridService.process(job);
      Assertions.fail("Command must not be accepted");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  @Test
  public void testProcessRejectsInvalidSection() throws Exception {
    Job job = new JobImpl(0);
    job.setJobType(VideoGridServiceImpl.JOB_TYPE);
    job.setOperation("createPartialTrack");
    job.setArguments(Arrays.asList(
        "{\"width\":320,\"height\":180,\"bgColor\":\"red[x];\",\"duration\":1000,\"tiles\":[]}"));
    try {
      videoGridService.process(job);
      Assertions.fail("Invalid section must not be accepted");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  @Test
  public void testBuildCommand() {
    VideoGridSection.Tile tile = new VideoGridSection.Tile("track", 320, 240, 0);
    List<String> command = VideoGridServiceImpl.buildCommand("/opt/ffmpeg/ffmpeg", section("0xFF00FF", tile),
        Collections.singletonMap("track", "/a,b"), "/out.mp4");
    Assertions.assertEquals("/opt/ffmpeg/ffmpeg", command.get(0));
    Assertions.assertEquals("-y", command.get(1));
    Assertions.assertEquals("/out.mp4", command.get(command.size() - 1));
    Assertions.assertTrue(command.get(command.indexOf("-filter_complex") + 1).contains("movie=filename=/a\\\\\\,b:"));
  }

  @Test
  public void testEscapeFilterValue() {
    Assertions.assertEquals("/path/to/file-1_2.mp4", VideoGridServiceImpl.escapeFilterValue("/path/to/file-1_2.mp4"));
    // first level: \: second level: \\:
    Assertions.assertEquals("a\\\\:b", VideoGridServiceImpl.escapeFilterValue("a:b"));
    // first level: \, second level: \\\,
    Assertions.assertEquals("a\\\\\\,b", VideoGridServiceImpl.escapeFilterValue("a,b"));
    // first level: \' second level: \\\'
    Assertions.assertEquals("a\\\\\\'b", VideoGridServiceImpl.escapeFilterValue("a'b"));
    // a surrogate pair must not be split: first level: \<emoji>, second level: \\<emoji>
    Assertions.assertEquals("a\\\\\uD83C\uDFA5b", VideoGridServiceImpl.escapeFilterValue("a\uD83C\uDFA5b"));
  }
}
