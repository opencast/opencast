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

import static org.easymock.EasyMock.capture;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.opencastproject.composer.api.EncoderException;
import org.opencastproject.composer.api.EncodingProfile;
import org.opencastproject.composer.api.LaidOutElement;
import org.opencastproject.composer.layout.AbsolutePositionLayoutSpec;
import org.opencastproject.composer.layout.Dimension;
import org.opencastproject.composer.layout.HorizontalCoverageLayoutSpec;
import org.opencastproject.composer.layout.LayoutManager;
import org.opencastproject.composer.layout.MultiShapeLayout;
import org.opencastproject.composer.layout.Serializer;
import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.mediapackage.attachment.AttachmentImpl;
import org.opencastproject.mediapackage.track.AudioStreamImpl;
import org.opencastproject.mediapackage.track.TrackImpl;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.serviceregistry.api.IncidentService;
import org.opencastproject.serviceregistry.api.Incidents;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.MimeType;
import org.opencastproject.util.data.Tuple;
import org.opencastproject.workspace.api.Workspace;

import com.google.gson.JsonParser;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.ComponentContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

/**
 * Tests the {@link ComposerServiceImpl}.
 */
public class ComposerServiceTest {
  /** The sources file to test with */
  private File sourceVideoOnly = null;
  private File sourceAudioOnly = null;
  private File sourceImage = null;
  private File sourceAVTS = null;

  /** The composer service to test */
  private ComposerServiceImpl composerService = null;

  /** FFmpeg binary location */
  private static final String FFMPEG_BINARY = "ffmpeg";

  /** File pointer to the testing dir to not pollute tmp */
  private static File testDir = new File("target");

  /** True to run the tests */
  private static boolean ffmpegInstalled = true;

  /** Logging facility */
  private static final Logger logger = LoggerFactory.getLogger(ComposerServiceTest.class);
  private Track sourceVideoTrack;
  private Track sourceAudioTrack;
  private Track sourceAVTSTrack; // Test that this ffmpeg works with TS files
  private Track inspectedTrack;
  private boolean inspectFailure;
  private int inspectResultLimit = -1;
  private Attachment watermarkImageAttachment;

  /** Encoding profile scanner */
  private EncodingProfileScanner profileScanner;

  @BeforeAll
  public static void testForFFmpeg() {
    try {
      Process p = new ProcessBuilder(FFMPEG_BINARY, "-version").start();
      if (p.waitFor() != 0) {
        throw new IllegalStateException();
      }
    } catch (Throwable t) {
      logger.warn("Skipping composer tests due to missing ffmpeg");
      ffmpegInstalled = false;
    }
  }

  private static File getFile(final String path) throws Exception {
    return new File(ComposerServiceTest.class.getResource(path).toURI());
  }

  @BeforeEach
  public void setUp() throws Exception {
    // Skip tests if FFmpeg is not installed
    Assumptions.assumeTrue(ffmpegInstalled);

    // Create video only file
    File f = getFile("/video.mp4");
    sourceVideoOnly = File.createTempFile(FilenameUtils.getBaseName(f.getName()), ".mp4", testDir);
    FileUtils.copyFile(f, sourceVideoOnly);

    f = getFile("/avts.mts");
    sourceAVTS = File.createTempFile(FilenameUtils.getBaseName(f.getName()), ".mts", testDir);
    FileUtils.copyFile(f, sourceAVTS);

    // Create another audio only file
    f = getFile("/audio.mp3");
    sourceAudioOnly = File.createTempFile(FilenameUtils.getBaseName(f.getName()), ".mp3", testDir);
    FileUtils.copyFile(f, sourceAudioOnly);

    // Create an image file
    f = getFile("/image.jpg");
    sourceImage = File.createTempFile(FilenameUtils.getBaseName(f.getName()), ".jpg", testDir);
    FileUtils.copyFile(f, sourceImage);

    // create the needed mocks
    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bc.getProperty(EasyMock.anyString())).andReturn(FFMPEG_BINARY);

    ComponentContext cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getBundleContext()).andReturn(bc).anyTimes();

    JaxbOrganization org = new DefaultOrganization();
    HashSet<JaxbRole> roles = new HashSet<>();
    roles.add(new JaxbRole(DefaultOrganization.DEFAULT_ORGANIZATION_ADMIN, org, ""));
    User user = new JaxbUser("admin", "test", org, roles);
    OrganizationDirectoryService orgDirectory = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(orgDirectory.getOrganization((String) EasyMock.anyObject())).andReturn(org).anyTimes();

    UserDirectoryService userDirectory = EasyMock.createNiceMock(UserDirectoryService.class);
    EasyMock.expect(userDirectory.loadUser("admin")).andReturn(user).anyTimes();

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();
    EasyMock.expect(securityService.getUser()).andReturn(user).anyTimes();

    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    final Capture<String> capture = EasyMock.newCapture();
    EasyMock.expect(workspace.toSafeName(EasyMock.capture(capture))).andAnswer(capture::getValue).anyTimes();
    EasyMock.expect(workspace.get(EasyMock.anyObject())).andReturn(sourceVideoOnly).anyTimes();
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.eq(false))).andReturn(sourceVideoOnly).anyTimes();

    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.eq(true))).andAnswer(() -> {
      File f1 = getFile("/video.mp4");
      File uniqueSourceVideo = File.createTempFile(FilenameUtils.getBaseName(f1.getName()), ".mp4", testDir);
      FileUtils.copyFile(f1, uniqueSourceVideo);
      return uniqueSourceVideo;
    }).anyTimes();

    profileScanner = new EncodingProfileScanner();
    File encodingProfile = getFile("/encodingprofiles.properties");
    assertNotNull(encodingProfile, "Encoding profile must exist");
    profileScanner.install(encodingProfile);

    // Finish setting up the mocks
    EasyMock.replay(bc, cc, orgDirectory, userDirectory, securityService, workspace);

    // Create an encoding engine factory

    inspectedTrack = (Track) MediaPackageElementParser.getFromXml(IOUtils.toString(
        ComposerServiceTest.class.getResourceAsStream("/composer_test_source_track_video.xml"),
        Charset.defaultCharset()));
    sourceVideoTrack = (Track) MediaPackageElementParser.getFromXml(IOUtils.toString(
        ComposerServiceTest.class.getResourceAsStream("/composer_test_source_track_video.xml"),
        Charset.defaultCharset()));
    sourceAudioTrack = (Track) MediaPackageElementParser.getFromXml(IOUtils.toString(
        ComposerServiceTest.class.getResourceAsStream("/composer_test_source_track_audio.xml"),
        Charset.defaultCharset()));
    watermarkImageAttachment = (Attachment) MediaPackageElementParser.getFromXml(IOUtils.toString(
        ComposerServiceTest.class.getResourceAsStream("/composer_test_watermark_attachment.xml"),
        Charset.defaultCharset()));
    sourceAVTSTrack = (Track) MediaPackageElementParser.getFromXml(IOUtils.toString(
        ComposerServiceTest.class.getResourceAsStream("/composer_test_source_track_transport_stream.xml"),
        Charset.defaultCharset()));

    // Create and populate the composer service
    composerService = new ComposerServiceImpl() {
      @Override
      protected List<Track> inspect(Job job, List<URI> uris, List<List<String>> tags) throws EncoderException {
        if (inspectFailure) {
          throw new EncoderException("Inspection of encoded file failed");
        }
        final var result = new ArrayList<Track>(uris.size());
        for (URI uri: uris) {
          if (inspectResultLimit < 0 || result.size() < inspectResultLimit) {
            result.add(inspectedTrack);
          }
        }
        return result;
      }
    };


    ServiceRegistry serviceRegistry = EasyMock.createMock(ServiceRegistry.class);
    final Capture<String> type = EasyMock.newCapture();
    final Capture<String> operation = EasyMock.newCapture();
    final Capture<List<String>> args = EasyMock.newCapture();
    EasyMock.expect(serviceRegistry.createJob(capture(type), capture(operation), capture(args), EasyMock.anyFloat()))
            .andAnswer(() -> {
              // you could do work here to return something different if you needed.
              Job job = new JobImpl(0);
              job.setJobType(type.getValue());
              job.setOperation(operation.getValue());
              job.setArguments(args.getValue());
              job.setPayload(composerService.process(job));
              return job;
            }).anyTimes();
    composerService.setServiceRegistry(serviceRegistry);
    composerService.setProfileScanner(profileScanner);
    composerService.setWorkspace(workspace);

    EasyMock.replay(serviceRegistry);
  }

  @AfterEach
  public void tearDown() throws Exception {
    FileUtils.deleteQuietly(sourceVideoOnly);
    FileUtils.deleteQuietly(sourceAudioOnly);
    FileUtils.deleteQuietly(sourceImage);
  }

  @Test
  public void testConcurrentExecutionWithSameSource() throws Exception {
    assertTrue(sourceVideoOnly.isFile());
    List<Job> jobs = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      jobs.add(composerService.image(sourceVideoTrack, "player-preview.http", 1D));
    }
    for (Job j : jobs) {
      MediaPackageElementParser.getFromXml(j.getPayload());
    }
  }

  @Test
  public void testEncode() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceVideoOnly).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceVideoOnly.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    Job job = composerService.encode(sourceVideoTrack, "av.copy");
    MediaPackageElementParser.getFromXml(job.getPayload());
  }

  @Test
  public void testParallelEncode() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceVideoOnly).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceVideoOnly.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    // Prepare job
    Job job = composerService.parallelEncode(sourceVideoTrack, "parallel.http");
    assertEquals(3, MediaPackageElementParser.getArrayFromXml(job.getPayload()).size());
  }

  /**
   * A workspace mock that stores the given synthetic output URIs, in order.
   * It is a strict mock on purpose: deleting anything that was not stored
   * through it, such as the source track or an unrelated file, fails the
   * test with an unexpected call instead of being silently accepted.
   */
  private Workspace workspaceStoringOutputs(URI... outputUris) throws Exception {
    Workspace workspace = EasyMock.createMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceVideoOnly).anyTimes();
    final Capture<String> capture = EasyMock.newCapture();
    EasyMock.expect(workspace.toSafeName(EasyMock.capture(capture))).andAnswer(capture::getValue).anyTimes();
    int[] stored = {0};
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andAnswer(() -> outputUris[stored[0]++]).times(outputUris.length);
    return workspace;
  }

  @Test
  public void testTrimDeletesCollectionFileWhenInspectionFails() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // The encoded file is stored in the collection before it is inspected.
    // If inspection then fails, the job has no payload naming the file, so
    // the composer itself has to delete it again. The stored output gets its
    // own URI, distinct from the source, so this also shows that neither
    // the source nor an unrelated file is deleted.
    URI outputUri = URI.create("https://example.org/files/collection/composer/trimmed-output.mp4");
    URI unrelatedUri = URI.create("https://example.org/files/collection/composer/unrelated.mp4");
    Assertions.assertNotEquals(outputUri, sourceVideoTrack.getURI());
    Assertions.assertNotEquals(outputUri, sourceVideoOnly.toURI());
    Assertions.assertNotEquals(outputUri, unrelatedUri);

    Workspace workspace = workspaceStoringOutputs(outputUri);
    workspace.delete(outputUri);
    EasyMock.expectLastCall().once();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    inspectFailure = true;
    Assertions.assertThrows(EncoderException.class,
            () -> composerService.trim(sourceVideoTrack, "trim.work", 0, 100));
    EasyMock.verify(workspace);
    assertTrue(sourceVideoOnly.isFile(), "source file must not be deleted");
  }

  @Test
  public void testTrimDeletesCollectionFileWhenInspectionReturnsNothing() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // An empty inspection result for a single stored file must not leak the
    // file or surface as an index error; it is an inspection failure.
    URI outputUri = URI.create("https://example.org/files/collection/composer/trimmed-output.mp4");
    Workspace workspace = workspaceStoringOutputs(outputUri);
    workspace.delete(outputUri);
    EasyMock.expectLastCall().once();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    inspectResultLimit = 0;
    Assertions.assertThrows(EncoderException.class,
            () -> composerService.trim(sourceVideoTrack, "trim.work", 0, 100));
    EasyMock.verify(workspace);
    assertTrue(sourceVideoOnly.isFile(), "source file must not be deleted");
  }

  @Test
  public void testParallelEncodeDeletesAllStoredFilesOnPartialInspectionResult() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // Three outputs are stored, but inspection only returns one track. All
    // three stored files have to be deleted, not just the unnamed ones.
    URI[] outputUris = {
        URI.create("https://example.org/files/collection/composer/parallel-output-0.mp4"),
        URI.create("https://example.org/files/collection/composer/parallel-output-1.mp4"),
        URI.create("https://example.org/files/collection/composer/parallel-output-2.mp4")
    };
    Workspace workspace = workspaceStoringOutputs(outputUris);
    for (URI outputUri : outputUris) {
      workspace.delete(outputUri);
      EasyMock.expectLastCall().once();
    }
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    inspectResultLimit = 1;
    Assertions.assertThrows(EncoderException.class,
            () -> composerService.parallelEncode(sourceVideoTrack, "parallel.http"));
    EasyMock.verify(workspace);
    assertTrue(sourceVideoOnly.isFile(), "source file must not be deleted");
  }

  @Test
  public void testParallelEncodeCleanupFailureDoesNotMaskInspectionFailure() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // Deleting the first stored file fails. The other stored files must
    // still be deleted, and the inspection failure, not the cleanup
    // failure, is what the job reports.
    URI[] outputUris = {
        URI.create("https://example.org/files/collection/composer/parallel-output-0.mp4"),
        URI.create("https://example.org/files/collection/composer/parallel-output-1.mp4"),
        URI.create("https://example.org/files/collection/composer/parallel-output-2.mp4")
    };
    Workspace workspace = workspaceStoringOutputs(outputUris);
    workspace.delete(outputUris[0]);
    EasyMock.expectLastCall().andThrow(new IOException("delete failed")).once();
    workspace.delete(outputUris[1]);
    EasyMock.expectLastCall().once();
    workspace.delete(outputUris[2]);
    EasyMock.expectLastCall().once();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    inspectFailure = true;
    EncoderException exception = Assertions.assertThrows(EncoderException.class,
            () -> composerService.parallelEncode(sourceVideoTrack, "parallel.http"));
    EasyMock.verify(workspace);
    assertTrue(sourceVideoOnly.isFile(), "source file must not be deleted");

    boolean inspectionFailureReported = false;
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
      Assertions.assertNotEquals("delete failed", cause.getMessage());
      if ("Inspection of encoded file failed".equals(cause.getMessage())) {
        inspectionFailureReported = true;
      }
    }
    assertTrue(inspectionFailureReported, "inspection failure should be reported, not the cleanup failure");
  }

  @Test
  public void testTrim() throws Exception {
    assertTrue(sourceVideoOnly.isFile());

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceVideoOnly).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceVideoOnly.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    Job job = composerService.trim(sourceVideoTrack, "trim.work", 0, 100);
    MediaPackageElementParser.getFromXml(job.getPayload());
  }

  @Test
  public void testMux() throws Exception {
    assertTrue(sourceVideoOnly.isFile());
    assertTrue(sourceAudioOnly.isFile());

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceVideoOnly).once();
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(sourceAudioOnly).once();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceVideoOnly.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    Job job = composerService.mux(sourceVideoTrack, sourceAudioTrack, "mux-av.copy");
    MediaPackageElementParser.getFromXml(job.getPayload());
  }

  @Test
  public void testConvertImage() throws Exception {
    assertTrue(sourceImage.isFile());

    Attachment imageAttachment = (Attachment) MediaPackageElementParser.getFromXml(IOUtils.toString(
            ComposerServiceTest.class.getResourceAsStream("/composer_test_source_attachment_image.xml"),
            Charset.defaultCharset()));

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject())).andReturn(sourceImage).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceImage.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    Job job = composerService.convertImage(imageAttachment, "image-conversion.http");
    MediaPackageElementParser.getFromXml(job.getPayload());
  }

  /**
   * Test method for
   * {@link ComposerServiceImpl#composite(Dimension, Optional, LaidOutElement, Optional, String, String, String)}
   */
  @Test
  public void testComposite() throws Exception {
    if (!ffmpegInstalled) {
      return;
    }

    Dimension outputDimension = new Dimension(500, 500);

    List<HorizontalCoverageLayoutSpec> layouts = new ArrayList<HorizontalCoverageLayoutSpec>();
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":1.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":1.0,\"top\":1.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":0.2,\"anchorOffset\":{\"referring\":{\"left\":0.0,\"top\":0.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":0.0,\"top\":0.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":0.0},"
                + "\"offset\":{\"y\":20,\"x\":20},\"reference\":{\"left\":1.0,\"top\":0.0}}}").getAsJsonObject()));

    List<Tuple<Dimension, HorizontalCoverageLayoutSpec>> shapes = new ArrayList<>();
    shapes.add(0, Tuple.tuple(new Dimension(300, 300), layouts.get(0)));
    shapes.add(1, Tuple.tuple(new Dimension(200, 200), layouts.get(1)));

    MultiShapeLayout multiShapeLayout = LayoutManager.multiShapeLayout(outputDimension, shapes);

    Optional<LaidOutElement<Attachment>> watermarkOption = Optional.<LaidOutElement<Attachment>> empty();
    LaidOutElement<Track> lowerLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(0));
    LaidOutElement<Track> upperLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(1));

    Job composite = composerService.composite(outputDimension, Optional.ofNullable(lowerLaidOutElement),
        upperLaidOutElement, watermarkOption, "composite.work", "black", "both");
        //  null or "both" means that both tracks are checked for audio and both audio tracks
        // are mixed into the final composite if they exist

    Track compositeTrack = (Track) MediaPackageElementParser.getFromXml(composite.getPayload());
    Assertions.assertNotNull(compositeTrack);
    inspectedTrack.setIdentifier(compositeTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, compositeTrack);
  }

  /**
   * Test method for {@link ComposerServiceImpl#concat(String, Dimension, boolean, Track...)}
   */
  @Test
  public void testConcatTransportStream() throws Exception {
    // Some versions of ffmpeg crashes
    Job concat = composerService.concat("concat.work", null, true, sourceAVTSTrack, sourceAVTSTrack);
    Track concatTrack = (Track) MediaPackageElementParser.getFromXml(concat.getPayload());
    Assertions.assertNotNull(concatTrack);
    inspectedTrack.setIdentifier(concatTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, concatTrack);
  }

  @Test
  public void testCompositeAudio() throws Exception {
    if (!ffmpegInstalled) {
      return;
    }

    Dimension outputDimension = new Dimension(500, 500);

    List<HorizontalCoverageLayoutSpec> layouts = new ArrayList<HorizontalCoverageLayoutSpec>();
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":1.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":1.0,\"top\":1.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":0.2,\"anchorOffset\":{\"referring\":{\"left\":0.0,\"top\":0.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":0.0,\"top\":0.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":0.0},"
                + "\"offset\":{\"y\":20,\"x\":20},\"reference\":{\"left\":1.0,\"top\":0.0}}}").getAsJsonObject()));

    List<Tuple<Dimension, HorizontalCoverageLayoutSpec>> shapes = new ArrayList<>();
    shapes.add(0, Tuple.tuple(new Dimension(300, 300), layouts.get(0)));
    shapes.add(1, Tuple.tuple(new Dimension(200, 200), layouts.get(1)));

    MultiShapeLayout multiShapeLayout = LayoutManager.multiShapeLayout(outputDimension, shapes);

    Optional<LaidOutElement<Attachment>> watermarkOption = Optional.<LaidOutElement<Attachment>> empty();
    LaidOutElement<Track> lowerLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(0));
    LaidOutElement<Track> upperLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(1));

    Job composite = composerService.composite(outputDimension, Optional.ofNullable(lowerLaidOutElement),
        upperLaidOutElement, watermarkOption, "composite.work", "black", "upper");
    Track compositeTrack = (Track) MediaPackageElementParser.getFromXml(composite.getPayload());
    Assertions.assertNotNull(compositeTrack);
    inspectedTrack.setIdentifier(compositeTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, compositeTrack);
  }

  @Test
  public void testCompositeAudioAndWatermark() throws Exception {
    if (!ffmpegInstalled) {
      return;
    }

    Dimension outputDimension = new Dimension(500, 500);

    List<HorizontalCoverageLayoutSpec> layouts = new ArrayList<HorizontalCoverageLayoutSpec>();
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":1.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":1.0,\"top\":1.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":0.2,\"anchorOffset\":{\"referring\":{\"left\":0.0,\"top\":0.0},"
                + "\"offset\":{\"y\":-20,\"x\":-20},\"reference\":{\"left\":0.0,\"top\":0.0}}}").getAsJsonObject()));
    layouts.add(Serializer.horizontalCoverageLayoutSpec(
            JsonParser.parseString(
                "{\"horizontalCoverage\":1.0,\"anchorOffset\":{\"referring\":{\"left\":1.0,\"top\":0.0},"
                + "\"offset\":{\"y\":20,\"x\":20},\"reference\":{\"left\":1.0,\"top\":0.0}}}").getAsJsonObject()));

    List<Tuple<Dimension, HorizontalCoverageLayoutSpec>> shapes = new ArrayList<>();
    shapes.add(0, Tuple.tuple(new Dimension(300, 300), layouts.get(0)));
    shapes.add(1, Tuple.tuple(new Dimension(200, 200), layouts.get(1)));

    MultiShapeLayout multiShapeLayout = LayoutManager.multiShapeLayout(outputDimension, shapes);

    //Setting this to null to bypass complaints about image possibly not being initialized...
    BufferedImage image = null;
    try {
      image = ImageIO.read(sourceImage);
    } catch (Exception e) {
      fail("Unable to read the watermark image attachment");
    }
    Dimension imageDimension = Dimension.dimension(image.getWidth(), image.getHeight());
    List<Tuple<Dimension, AbsolutePositionLayoutSpec>> watermarkShapes =
        new ArrayList<Tuple<Dimension, AbsolutePositionLayoutSpec>>();
    AbsolutePositionLayoutSpec layout = Serializer.absolutePositionLayoutSpec((
            JsonParser.parseString(
                "{\"horizontalCoverage\":0.1,\"anchorOffset\":{\"referring\":{\"left\":0.0,\"top\":0.0},"
                + "\"offset\":{\"y\":0,\"x\":0},\"reference\":{\"left\":0.010,\"top\":0.01}}}").getAsJsonObject()));
    watermarkShapes.add(0, Tuple.tuple(imageDimension, layout));
    MultiShapeLayout watermarkLayout = LayoutManager.absoluteMultiShapeLayout(outputDimension,
            watermarkShapes);
    Optional<LaidOutElement<Attachment>> watermarkOption = Optional.of(new LaidOutElement<Attachment>(
        watermarkImageAttachment, watermarkLayout.getShapes().get(0)));

    LaidOutElement<Track> lowerLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(0));
    LaidOutElement<Track> upperLaidOutElement = new LaidOutElement<Track>(sourceVideoTrack, multiShapeLayout.getShapes()
            .get(1));

    Job composite = composerService.composite(outputDimension, Optional.ofNullable(lowerLaidOutElement),
        upperLaidOutElement, watermarkOption, "composite.work", "black", "upper");
    Track compositeTrack = (Track) MediaPackageElementParser.getFromXml(composite.getPayload());
    Assertions.assertNotNull(compositeTrack);
    inspectedTrack.setIdentifier(compositeTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, compositeTrack);
  }

  @Test
  public void testRemapNames() throws Exception {
    long jobId = 1234567;
    final String[] outFiles = { "/master.m3u8", "/variant_0.m3u8", "/variant_1.m3u8", "/segment_0.mp4",
        "/segment_1.mp4" };
    List<File> testFiles = new ArrayList<File>();
    for (String of : outFiles) {
      File testFile = getFile(of);
      File f = new File(FilenameUtils.concat(testDir.getAbsolutePath(), testFile.getName()));
      FileUtils.copyFile(testFile, f);
      testFiles.add(f);
    }
    composerService.hlsFixReference(jobId, testFiles);
    for (int i = 0; i < 3; i++) {
      BufferedReader bufferedReader = new BufferedReader(new FileReader(testFiles.get(i)));
      Stream<String> stream = bufferedReader.lines();
      stream.filter(line -> !line.startsWith("#") && !line.trim().isEmpty()).forEach(line ->
          Assertions.assertTrue(line.startsWith("1234567")));
      stream = bufferedReader.lines();
      stream.filter(line -> line.startsWith("#EXT-X-MAP:URI=")).forEach(line ->
          Assertions.assertTrue(line.startsWith("#EXT-X-MAP:URI=1234567_")));
      bufferedReader.close();
    }
  }

  /**
   * Test method for {@link ComposerServiceImpl#concat(String, Dimension, boolean, Track...)}
   */
  @Test
  public void testConcat() throws Exception {
    Dimension outputDimension = new Dimension(500, 500);
    Job concat = composerService.concat("concat.work", outputDimension, false, sourceVideoTrack, sourceVideoTrack);
    Track concatTrack = (Track) MediaPackageElementParser.getFromXml(concat.getPayload());
    Assertions.assertNotNull(concatTrack);
    inspectedTrack.setIdentifier(concatTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, concatTrack);
  }

  /**
   * Test method for {@link ComposerServiceImpl#concat(String, Dimension, float, boolean, Track...)}
   */
  @Test
  public void testConcatWithFrameRate() throws Exception {
    Dimension outputDimension = new Dimension(500, 500);
    Job concat = composerService.concat("concat.work", outputDimension, 20.0f, false, sourceVideoTrack,
        sourceVideoTrack);
    Track concatTrack = (Track) MediaPackageElementParser.getFromXml(concat.getPayload());
    Assertions.assertNotNull(concatTrack);
    inspectedTrack.setIdentifier(concatTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, concatTrack);
  }

  /**
   * Test method for {@link ComposerServiceImpl#concat(String, Dimension, float, boolean, Track...)}
  */
  @Test
  public void testConcatWithSameCodec() throws Exception {
    Job concat = composerService.concat("concat.work", null, true, sourceVideoTrack, sourceVideoTrack);
    Track concatTrack = (Track) MediaPackageElementParser.getFromXml(concat.getPayload());
    Assertions.assertNotNull(concatTrack);
    inspectedTrack.setIdentifier(concatTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, concatTrack);
  }

  /**
   * Test method for
   * {@link org.opencastproject.composer.impl.ComposerServiceImpl#imageToVideo(Attachment, String, double)}
   */
  @Test
  public void testImageToVideo() throws Exception {
    if (!ffmpegInstalled) {
      return;
    }

    assertTrue(sourceImage.isFile());

    // Need different media files
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject())).andReturn(sourceImage).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(sourceImage.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);

    EncodingProfile imageToVideoProfile = profileScanner.getProfile("image-movie.work");

    Attachment attachment = AttachmentImpl.fromURI(sourceImage.toURI());
    attachment.setIdentifier("test image");

    Job imageToVideo = composerService.imageToVideo(attachment, imageToVideoProfile.getIdentifier(), 1L);
    Track imageToVideoTrack = (Track) MediaPackageElementParser.getFromXml(imageToVideo.getPayload());
    Assertions.assertNotNull(imageToVideoTrack);

    inspectedTrack.setIdentifier(imageToVideoTrack.getIdentifier());
    inspectedTrack.setMimeType(MimeType.mimeType("video", "mp4"));
    Assertions.assertEquals(inspectedTrack, imageToVideoTrack);
  }

  /**
   * Use the given file as the source of all tracks loaded from the workspace.
   */
  private void useSourceFile(File source) throws Exception {
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.get(EasyMock.anyObject(), EasyMock.anyBoolean())).andReturn(source).anyTimes();
    EasyMock.expect(workspace.putInCollection(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyObject()))
            .andReturn(source.toURI()).anyTimes();
    composerService.setWorkspace(workspace);
    EasyMock.replay(workspace);
  }

  /**
   * Create a copy of the given track with an audio stream.
   */
  private Track withAudioStream(Track track) {
    TrackImpl trackWithAudio = (TrackImpl) track.clone();
    trackWithAudio.addStream(new AudioStreamImpl("audio-1"));
    return trackWithAudio;
  }

  @Test
  public void testLoudnessNormalization() throws Exception {
    File source = File.createTempFile("audiovideo", ".mov", testDir);
    try {
      FileUtils.copyFile(getFile("/audiovideo.mov"), source);
      useSourceFile(source);

      // Plain and normalized output
      Job job = composerService.parallelEncode(withAudioStream(sourceVideoTrack), "loudnorm.http");
      assertEquals(2, MediaPackageElementParser.getArrayFromXml(job.getPayload()).size());
    } finally {
      FileUtils.deleteQuietly(source);
    }
  }

  @Test
  public void testLoudnessNormalizationOfSilentAudio() throws Exception {
    File source = File.createTempFile("silence", ".wav", testDir);
    try {
      Process ffmpeg = new ProcessBuilder(FFMPEG_BINARY, "-nostdin", "-y", "-f", "lavfi",
          "-i", "anullsrc=r=48000:cl=stereo", "-t", "2", source.getAbsolutePath())
          .redirectErrorStream(true)
          .redirectOutput(ProcessBuilder.Redirect.DISCARD)
          .start();
      assertEquals(0, ffmpeg.waitFor());
      useSourceFile(source);

      // Loudness of silence is -inf. The analysis result is ignored and only the plain output is created.
      Job job = composerService.parallelEncode(withAudioStream(sourceAudioTrack), "loudnorm.http");
      assertEquals(1, MediaPackageElementParser.getArrayFromXml(job.getPayload()).size());
    } finally {
      FileUtils.deleteQuietly(source);
    }
  }

  @Test
  public void testLoudnessNormalizationWithoutAudio() throws Exception {
    useSourceFile(sourceVideoOnly);

    // No audio means no analysis (which would fail) and only the plain output is created
    Job job = composerService.parallelEncode(sourceVideoTrack, "loudnorm.http");
    assertEquals(1, MediaPackageElementParser.getArrayFromXml(job.getPayload()).size());
  }

  @Test
  public void testAnalysisWithoutResultFails() throws Exception {
    useSourceFile(sourceAudioOnly);
    Track track = withAudioStream(sourceAudioTrack);

    // Failing analysis files an incident when encoding
    ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    final Capture<String> operation = EasyMock.newCapture();
    final Capture<List<String>> args = EasyMock.newCapture();
    EasyMock.expect(serviceRegistry.createJob(EasyMock.anyString(), capture(operation), capture(args),
            EasyMock.anyFloat()))
        .andAnswer(() -> {
          Job job = new JobImpl(0);
          job.setOperation(operation.getValue());
          job.setArguments(args.getValue());
          job.setPayload(composerService.process(job));
          return job;
        }).anyTimes();
    IncidentService incidentService = EasyMock.createNiceMock(IncidentService.class);
    EasyMock.expect(serviceRegistry.incident()).andReturn(new Incidents(serviceRegistry, incidentService))
        .atLeastOnce();
    EasyMock.replay(serviceRegistry, incidentService);
    composerService.setServiceRegistry(serviceRegistry);

    Assertions.assertThrows(EncoderException.class,
        () -> composerService.encode(track, "analysis-without-result.work"));
    EasyMock.verify(serviceRegistry);
    Assertions.assertThrows(EncoderException.class,
        () -> composerService.parallelEncode(track, "analysis-without-result.work"));
  }
}
