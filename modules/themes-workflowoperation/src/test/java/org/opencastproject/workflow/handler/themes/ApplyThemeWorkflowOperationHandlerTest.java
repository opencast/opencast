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

package org.opencastproject.workflow.handler.themes;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.composer.api.ComposerService;
import org.opencastproject.composer.api.LaidOutElement;
import org.opencastproject.coverimage.CoverImageService;
import org.opencastproject.inspection.api.MediaInspectionService;
import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.staticfiles.api.StaticFileService;
import org.opencastproject.themes.Theme;
import org.opencastproject.themes.ThemesServiceDatabase;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationInstance.OperationState;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;
import org.opencastproject.workspace.api.Workspace;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.imageio.ImageIO;

/**
 * Unit tests for {@link ApplyThemeWorkflowOperationHandler}.
 */
public class ApplyThemeWorkflowOperationHandlerTest {

  private static final String SERIES_ID = "series";
  private static final long THEME_ID = 42L;
  private static final long BUMPER_DURATION = 3000L;
  private static final long TRAILER_DURATION = 4000L;
  private static final long TITLE_SLIDE_DURATION = 5000L;

  private static final MediaPackageElementFlavor PRESENTER_TRIMMED = flavor("presenter/trimmed");
  private static final MediaPackageElementFlavor PRESENTATION_TRIMMED = flavor("presentation/trimmed");
  private static final MediaPackageElementFlavor CAPTIONS_TRIMMED = flavor("captions/trimmed");

  @TempDir
  private Path tempDir;

  private ApplyThemeWorkflowOperationHandler handler;
  private MediaPackage mediaPackage;

  /** Theme returned by the themes database, or nothing if the series references a theme that does not exist */
  private Optional<Theme> theme;
  /** Value of the theme property of the series, or nothing if it is not set */
  private Optional<String> themeProperty;
  private boolean seriesUnauthorized;

  /** Files of the static file service */
  private final Map<String, byte[]> staticFiles = new HashMap<>();
  /** Jobs known to the service registry */
  private final Map<Long, Job> jobs = new HashMap<>();
  private final List<URI> deletedFiles = new ArrayList<>();
  private final List<Track[]> concatenations = new ArrayList<>();
  private final List<Track> composites = new ArrayList<>();
  private final List<String> composerCalls = new ArrayList<>();

  @BeforeEach
  public void setUp() throws Exception {
    mediaPackage = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    mediaPackage.setSeries(SERIES_ID);
    mediaPackage.add(videoTrack("presenter", PRESENTER_TRIMMED, 60000L, true));
    mediaPackage.add(videoTrack("presentation", PRESENTATION_TRIMMED, 60000L, false));
    mediaPackage.add(subtitleTrack());

    final Path episode = tempDir.resolve("episode.xml");
    Files.writeString(episode, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        + "<dublincore xmlns=\"http://www.opencastproject.org/xsd/1.0/dublincore/\""
        + " xmlns:dcterms=\"http://purl.org/dc/terms/\"><dcterms:title>Test</dcterms:title></dublincore>");
    mediaPackage.add(episode.toUri(), MediaPackageElement.Type.Catalog, MediaPackageElements.EPISODE);

    theme = Optional.of(theme(false, false, false, false, null));
    themeProperty = Optional.of(Long.toString(THEME_ID));
    seriesUnauthorized = false;

    staticFiles.put("bumper", new byte[] { 1 });
    staticFiles.put("trailer", new byte[] { 2 });
    staticFiles.put("watermark", png());

    handler = new ApplyThemeWorkflowOperationHandler();
    handler.setJobBarrierPollingInterval(0);
    handler.setServiceRegistry(fake(ServiceRegistry.class, Map.of(
        "getJob", args -> jobs.get((Long) args[0]))));
    handler.setWorkspace(workspace());
    handler.setSeriesService(seriesService());
    handler.setThemesServiceDatabase(fake(ThemesServiceDatabase.class, Map.of(
        "getTheme", args -> {
          if (theme.isEmpty()) {
            throw new NotFoundException();
          }
          return theme.get();
        })));
    handler.setStaticFileService(fake(StaticFileService.class, Map.of(
        "getFile", args -> new ByteArrayInputStream(staticFile((String) args[0])),
        "getFileName", args -> {
          staticFile((String) args[0]);
          return args[0] + ".bin";
        })));
    handler.setMediaInspectionService(fake(MediaInspectionService.class, Map.of(
        "inspect", args -> {
          final URI uri = (URI) args[0];
          final long duration = uri.getPath().endsWith("bumper.bin") ? BUMPER_DURATION : TRAILER_DURATION;
          return job(videoTrack("branding", flavor("branding/theme"), duration, true));
        })));
    handler.setComposerService(composerService());
    handler.setCoverImageService(fake(CoverImageService.class, Map.of(
        "generateCoverImage", args -> job(attachment("cover")))));
  }

  @Test
  public void testNoSeries() throws Exception {
    mediaPackage.setSeries(null);

    final WorkflowOperationResult result = run();

    assertEquals(Action.CONTINUE, result.getAction());
    assertCopied();
  }

  @Test
  public void testSeriesWithoutTheme() throws Exception {
    themeProperty = Optional.empty();

    run();

    assertCopied();
  }

  @Test
  public void testThemeWithoutActiveFeatures() throws Exception {
    run();

    assertCopied();
  }

  @Test
  public void testThemeDoesNotExist() {
    theme = Optional.empty();

    assertThrows(WorkflowOperationException.class, this::run);
  }

  @Test
  public void testSeriesNotAccessible() {
    seriesUnauthorized = true;

    assertThrows(WorkflowOperationException.class, this::run);
  }

  @Test
  public void testActiveBumperWithoutFile() {
    theme = Optional.of(new Theme(Optional.of(THEME_ID), new Date(), false, null, "theme", null,
        true, null, false, null, false, null, null, false, null, null, false, null, null));

    assertThrows(WorkflowOperationException.class, this::run);
    assertTrue(composerCalls.isEmpty());
  }

  @Test
  public void testMissingBumperFile() {
    theme = Optional.of(theme(true, false, false, false, null));
    staticFiles.remove("bumper");

    assertThrows(WorkflowOperationException.class, this::run);
    assertTrue(composerCalls.isEmpty());
  }

  @Test
  public void testBumperTitleSlideAndTrailer() throws Exception {
    theme = Optional.of(theme(true, true, true, false, null));

    final WorkflowOperationResult result = run();

    assertEquals(Action.CONTINUE, result.getAction());
    assertEquals(2, concatenations.size());
    for (Track[] parts : concatenations) {
      assertEquals(4, parts.length);
      assertEquals(BUMPER_DURATION, parts[0].getDuration());
      assertEquals(TITLE_SLIDE_DURATION, parts[1].getDuration());
      assertEquals(TRAILER_DURATION, parts[3].getDuration());
    }
    assertEquals(PRESENTER_TRIMMED, concatenations.get(0)[2].getFlavor());
    assertEquals(PRESENTATION_TRIMMED, concatenations.get(1)[2].getFlavor());

    final Track presenter = single("presenter/themed");
    assertEquals("concat", presenter.getURI().getPath().replaceAll(".*/", ""));
    assertArrayEquals(new String[] { "presenter-tag" }, presenter.getTags());
    single("presentation/themed");

    // Captions are shifted by the bumper and the title slide
    final Track captions = single("captions/themed");
    final String vtt = Files.readString(Path.of(captions.getURI()));
    assertTrue(vtt.contains("00:00:09.000 --> 00:00:10.000"), vtt);

    // Source tracks are left alone
    assertEquals(1, mediaPackage.getTracks(PRESENTER_TRIMMED).length);
    assertEquals(1, mediaPackage.getTracks(CAPTIONS_TRIMMED).length);

    // Temporary theme files are removed again
    assertTrue(deletedFiles.stream().anyMatch(uri -> uri.getPath().endsWith("bumper.bin")));
    assertTrue(deletedFiles.stream().anyMatch(uri -> uri.getPath().endsWith("trailer.bin")));
  }

  @Test
  public void testTrailerOnlyDoesNotShiftCaptions() throws Exception {
    theme = Optional.of(theme(false, true, false, false, null));

    run();

    assertEquals(2, concatenations.size());
    final Track captions = single("captions/themed");
    assertEquals(mediaPackage.getTracks(CAPTIONS_TRIMMED)[0].getURI(), captions.getURI());
  }

  @Test
  public void testWatermarkOnly() throws Exception {
    theme = Optional.of(theme(false, false, false, true, "topRight"));

    run();

    assertTrue(concatenations.isEmpty());
    assertEquals(2, composites.size());
    final Track presenter = single("presenter/themed");
    assertEquals("composite", presenter.getURI().getPath().replaceAll(".*/", ""));
    assertTrue(deletedFiles.stream().noneMatch(uri -> uri.equals(presenter.getURI())));
  }

  @Test
  public void testWatermarkAndBumperRemovesIntermediateTracks() throws Exception {
    theme = Optional.of(theme(true, false, false, true, "bottomLeft"));

    run();

    assertEquals(2, composites.size());
    assertEquals(2, concatenations.size());
    // The watermarked tracks are concatenated, not the original ones
    assertEquals("composite", concatenations.get(0)[1].getURI().getPath().replaceAll(".*/", ""));
    assertTrue(deletedFiles.stream().anyMatch(uri -> uri.getPath().endsWith("composite")));
  }

  @Test
  public void testAudioOnly() throws Exception {
    theme = Optional.of(theme(true, true, true, true, "topLeft"));
    for (Track track : mediaPackage.getTracks()) {
      if (track.hasVideo()) {
        mediaPackage.remove(track);
      }
    }
    mediaPackage.add(audioTrack());

    run();

    assertTrue(composerCalls.isEmpty());
    single("presenter/themed");
    assertEquals(mediaPackage.getTracks(CAPTIONS_TRIMMED)[0].getURI(), single("captions/themed").getURI());
  }

  @Test
  public void testNoSourceTracks() throws Exception {
    for (Track track : mediaPackage.getTracks()) {
      mediaPackage.remove(track);
    }

    assertEquals(Action.SKIP, run().getAction());
  }

  @Test
  public void testWatermarkLayout() throws Exception {
    assertEquals(-20, ApplyThemeWorkflowOperationHandler.watermarkLayout("bottomRight").getAnchorOffset()
        .getOffset().getX());
    assertThrows(WorkflowOperationException.class,
        () -> ApplyThemeWorkflowOperationHandler.watermarkLayout("center"));
  }

  /** Check that all source tracks were copied unchanged */
  private void assertCopied() {
    assertTrue(composerCalls.isEmpty());
    for (Track source : mediaPackage.getTracks()) {
      if (!"trimmed".equals(source.getFlavor().getSubtype())) {
        continue;
      }
      final Track copy = single(source.getFlavor().getType() + "/themed");
      assertEquals(source.getURI(), copy.getURI());
      assertNotEquals(source.getIdentifier(), copy.getIdentifier());
      assertArrayEquals(source.getTags(), copy.getTags());
    }
  }

  private Track single(String flavor) {
    final Track[] tracks = mediaPackage.getTracks(flavor(flavor));
    assertEquals(1, tracks.length, "Number of tracks with flavor " + flavor);
    return tracks[0];
  }

  private WorkflowOperationResult run() throws WorkflowOperationException {
    final WorkflowOperationInstance operation = new WorkflowOperationInstance("apply-theme", OperationState.RUNNING);
    operation.setTemplate("apply-theme");
    operation.setConfiguration("source-flavors", "*/trimmed");
    operation.setConfiguration("target-flavor", "*/themed");
    final Path stylesheet = tempDir.resolve("titleslide.xsl");
    try {
      Files.writeString(stylesheet, "<xsl/>");
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    operation.setConfiguration(ApplyThemeWorkflowOperationHandler.TITLE_SLIDE_STYLESHEET,
        stylesheet.toUri().toString());

    final WorkflowInstance workflow = new WorkflowInstance();
    workflow.setId(1);
    workflow.setMediaPackage(mediaPackage);
    workflow.setOperations(List.of(operation));
    return handler.start(workflow, null);
  }

  private static Theme theme(boolean bumper, boolean trailer, boolean titleSlide, boolean watermark,
          String watermarkPosition) {
    return new Theme(Optional.of(THEME_ID), new Date(), false, null, "theme", null,
        bumper, "bumper", trailer, "trailer", titleSlide, null, null, false, null, null,
        watermark, "watermark", watermarkPosition);
  }

  private byte[] staticFile(String id) throws NotFoundException {
    final byte[] content = staticFiles.get(id);
    if (content == null) {
      throw new NotFoundException(id);
    }
    return content;
  }

  private SeriesService seriesService() {
    return fake(SeriesService.class, Map.of(
        "getSeriesProperty", args -> {
          assertEquals(SERIES_ID, args[0]);
          assertEquals("theme", args[1]);
          if (seriesUnauthorized) {
            throw new UnauthorizedException("not allowed");
          }
          return themeProperty.orElseThrow(NotFoundException::new);
        }));
  }

  private ComposerService composerService() {
    return fake(ComposerService.class, Map.of(
        "concat", args -> {
          composerCalls.add("concat");
          concatenations.add((Track[]) args[args.length - 1]);
          return job(videoTrack("concat", flavor("concat/result"), 1L, true));
        },
        "composite", args -> {
          composerCalls.add("composite");
          @SuppressWarnings("unchecked")
          final Track track = ((LaidOutElement<Track>) args[2]).getElement();
          composites.add(track);
          return job(videoTrack("composite", track.getFlavor(), track.getDuration(), true));
        },
        "image", args -> {
          composerCalls.add("image");
          return jobWithPayload(MediaPackageElementParser.getArrayAsXml(List.of(attachment("frame"))));
        },
        "imageToVideo", args -> {
          composerCalls.add("imageToVideo");
          return job(videoTrack("titleslide", flavor("branding/theme"), TITLE_SLIDE_DURATION, false));
        }));
  }

  /** A workspace storing its files in the temporary directory */
  private Workspace workspace() {
    final Function<Object[], Object> put = args -> {
      final Path dir = tempDir.resolve((String) args[1]);
      Files.createDirectories(dir);
      final Path file = dir.resolve((String) args[2]);
      try (InputStream in = (InputStream) args[3]) {
        Files.copy(in, file);
      }
      return file.toUri();
    };
    return fake(Workspace.class, Map.of(
        "put", put,
        "get", args -> new File((URI) args[0]),
        "read", args -> Files.newInputStream(Path.of((URI) args[0])),
        "moveTo", args -> args[0],
        "delete", args -> {
          deletedFiles.add((URI) args[0]);
          return null;
        }));
  }

  private Track videoTrack(String name, MediaPackageElementFlavor flavor, long duration, boolean audio) {
    try {
      final Path file = tempDir.resolve(name);
      if (!Files.exists(file)) {
        Files.writeString(file, name);
      }
      return (Track) MediaPackageElementParser.getFromXml(
          "<track xmlns=\"http://mediapackage.opencastproject.org\" type=\"" + flavor + "\" id=\"" + name + "\">"
          + "<mimetype>video/mp4</mimetype><tags><tag>" + name + "-tag</tag></tags>"
          + "<url>" + file.toUri() + "</url><duration>" + duration + "</duration>"
          + (audio ? "<audio id=\"a\"><channels>2</channels></audio>" : "")
          + "<video id=\"v\"><framerate>25.0</framerate><resolution>1280x720</resolution></video>"
          + "</track>");
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Track audioTrack() throws Exception {
    final Path file = tempDir.resolve("audio");
    Files.writeString(file, "audio");
    return (Track) MediaPackageElementParser.getFromXml(
        "<track xmlns=\"http://mediapackage.opencastproject.org\" type=\"presenter/trimmed\" id=\"audio\">"
        + "<mimetype>audio/mp4</mimetype><url>" + file.toUri() + "</url><duration>60000</duration>"
        + "<audio id=\"a\"><channels>2</channels></audio></track>");
  }

  private Track subtitleTrack() throws Exception {
    final Path file = tempDir.resolve("captions.vtt");
    Files.writeString(file, "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHello\n", StandardCharsets.UTF_8);
    return (Track) MediaPackageElementParser.getFromXml(
        "<track xmlns=\"http://mediapackage.opencastproject.org\" type=\"captions/trimmed\" id=\"captions\">"
        + "<mimetype>text/vtt</mimetype><tags><tag>lang:en</tag></tags><url>" + file.toUri() + "</url></track>");
  }

  private Attachment attachment(String name) throws IOException {
    final Path file = tempDir.resolve(name);
    if (!Files.exists(file)) {
      Files.write(file, png());
    }
    final Attachment attachment = (Attachment) MediaPackageElementBuilderFactory.newInstance().newElementBuilder()
        .elementFromURI(file.toUri(), MediaPackageElement.Type.Attachment, flavor("branding/theme"));
    attachment.setIdentifier(name);
    return attachment;
  }

  private static byte[] png() throws IOException {
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB), "png", out);
    return out.toByteArray();
  }

  private Job job(MediaPackageElement payload) {
    try {
      return jobWithPayload(MediaPackageElementParser.getAsXml(payload));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Job jobWithPayload(String payload) {
    final JobImpl job = new JobImpl(jobs.size() + 1);
    job.setStatus(Job.Status.FINISHED);
    job.setPayload(payload);
    jobs.put(job.getId(), job);
    return job;
  }

  private static MediaPackageElementFlavor flavor(String flavor) {
    return MediaPackageElementFlavor.parseFlavor(flavor);
  }

  /** A function which may throw any exception */
  @FunctionalInterface
  private interface Function<A, B> {
    B apply(A a) throws Exception;
  }

  /**
   * Create a fake implementation of an interface. Only the given methods are implemented, all others fail.
   */
  @SuppressWarnings("unchecked")
  private static <T> T fake(Class<T> type, Map<String, Function<Object[], Object>> methods) {
    final InvocationHandler invocationHandler = (proxy, method, args) -> {
      if (method.getDeclaringClass() == Object.class) {
        return switch (method.getName()) {
          case "equals" -> proxy == args[0];
          case "hashCode" -> System.identityHashCode(proxy);
          default -> "Fake " + type.getSimpleName();
        };
      }
      final Function<Object[], Object> implementation = methods.get(method.getName());
      if (implementation == null) {
        throw new UnsupportedOperationException(type.getSimpleName() + "." + method.getName() + " "
            + Arrays.toString(method.getParameterTypes()));
      }
      return implementation.apply(args == null ? new Object[0] : args);
    };
    return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, invocationHandler);
  }
}
