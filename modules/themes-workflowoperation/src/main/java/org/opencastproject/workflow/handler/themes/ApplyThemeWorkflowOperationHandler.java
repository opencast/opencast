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

import static java.lang.String.format;
import static org.opencastproject.composer.layout.Offset.offset;

import org.opencastproject.composer.api.ComposerService;
import org.opencastproject.composer.api.EncoderException;
import org.opencastproject.composer.api.LaidOutElement;
import org.opencastproject.composer.layout.AbsolutePositionLayoutSpec;
import org.opencastproject.composer.layout.AnchorOffset;
import org.opencastproject.composer.layout.Anchors;
import org.opencastproject.composer.layout.Dimension;
import org.opencastproject.composer.layout.HorizontalCoverageLayoutSpec;
import org.opencastproject.composer.layout.LayoutManager;
import org.opencastproject.coverimage.CoverImageException;
import org.opencastproject.coverimage.CoverImageMetadata;
import org.opencastproject.coverimage.CoverImageService;
import org.opencastproject.inspection.api.MediaInspectionException;
import org.opencastproject.inspection.api.MediaInspectionService;
import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobContext;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.mediapackage.VideoStream;
import org.opencastproject.mediapackage.selector.TrackSelector;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCoreUtil;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.series.api.SeriesException;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.staticfiles.api.StaticFileService;
import org.opencastproject.subtitleparser.SubtitleParsingException;
import org.opencastproject.subtitleparser.webvttparser.WebVTTParser;
import org.opencastproject.subtitleparser.webvttparser.WebVTTSubtitle;
import org.opencastproject.subtitleparser.webvttparser.WebVTTWriter;
import org.opencastproject.themes.Theme;
import org.opencastproject.themes.ThemesServiceDatabase;
import org.opencastproject.themes.persistence.ThemesServiceDatabaseException;
import org.opencastproject.util.Checksum;
import org.opencastproject.util.ChecksumType;
import org.opencastproject.util.MimeTypes;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.UnknownFileTypeException;
import org.opencastproject.util.data.Tuple;
import org.opencastproject.workflow.api.AbstractWorkflowOperationHandler;
import org.opencastproject.workflow.api.ConfiguredTagsAndFlavors;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationHandler;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;
import org.opencastproject.workspace.api.Workspace;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;

/**
 * Applies the theme of the series of an event to its tracks.
 *
 * <p>
 * The operation always creates a target element for each selected source track. If the event has no theme or the
 * theme has no active feature, the source tracks are copied unchanged. Otherwise, the watermark is rendered into the
 * video tracks, the bumper, title slide and trailer are added, and subtitle tracks are shifted by the length of
 * everything added in front of the recording.
 * </p>
 */
@Component(
    immediate = true,
    service = WorkflowOperationHandler.class,
    property = {
        "service.description=Apply Theme Workflow Operation Handler",
        "workflow.operation=apply-theme"
    }
)
public class ApplyThemeWorkflowOperationHandler extends AbstractWorkflowOperationHandler {

  /** The logging facility */
  private static final Logger logger = LoggerFactory.getLogger(ApplyThemeWorkflowOperationHandler.class);

  /** Configuration keys */
  static final String CONCAT_ENCODING_PROFILE = "concat-encoding-profile";
  static final String WATERMARK_ENCODING_PROFILE = "watermark-encoding-profile";
  static final String TITLE_SLIDE_IMAGE_ENCODING_PROFILE = "title-slide-image-encoding-profile";
  static final String TITLE_SLIDE_VIDEO_ENCODING_PROFILE = "title-slide-video-encoding-profile";
  static final String TITLE_SLIDE_DURATION = "title-slide-duration";
  static final String TITLE_SLIDE_STYLESHEET = "title-slide-stylesheet";
  static final String TITLE_SLIDE_WIDTH = "title-slide-width";
  static final String TITLE_SLIDE_HEIGHT = "title-slide-height";

  /** Default values */
  private static final String DEFAULT_CONCAT_ENCODING_PROFILE = "concat.work";
  private static final String DEFAULT_WATERMARK_ENCODING_PROFILE = "composite.http";
  private static final String DEFAULT_TITLE_SLIDE_IMAGE_ENCODING_PROFILE = "player-preview.http";
  private static final String DEFAULT_TITLE_SLIDE_VIDEO_ENCODING_PROFILE = "image-movie.work";
  private static final double DEFAULT_TITLE_SLIDE_DURATION = 5.0;
  private static final String DEFAULT_TITLE_SLIDE_STYLESHEET = "file://${karaf.etc}/branding/coverimage.xsl";
  private static final int DEFAULT_TITLE_SLIDE_WIDTH = 1920;
  private static final int DEFAULT_TITLE_SLIDE_HEIGHT = 1080;

  /** Point in time (in seconds) of a video track to extract the title slide background from */
  private static final double TITLE_SLIDE_BACKGROUND_TIME = 1.0;

  /** Distance of the watermark from the edge of the video in pixels */
  private static final int WATERMARK_MARGIN = 20;

  /** Name of the series property referencing the theme */
  private static final String THEME_PROPERTY_NAME = "theme";

  private static final MediaPackageElementFlavor BRANDING_FLAVOR = new MediaPackageElementFlavor("branding", "theme");

  private static final MediaPackageElementBuilderFactory ELEMENT_BUILDER_FACTORY = MediaPackageElementBuilderFactory
      .newInstance();

  private SeriesService seriesService;
  private ThemesServiceDatabase themesServiceDatabase;
  private StaticFileService staticFileService;
  private ComposerService composerService;
  private CoverImageService coverImageService;
  private MediaInspectionService mediaInspectionService;
  private String karafEtc;

  @Override
  @Activate
  public void activate(ComponentContext cc) {
    super.activate(cc);
    karafEtc = cc.getBundleContext().getProperty("karaf.etc");
  }

  @Reference
  public void setSeriesService(SeriesService seriesService) {
    this.seriesService = seriesService;
  }

  @Reference
  public void setThemesServiceDatabase(ThemesServiceDatabase themesServiceDatabase) {
    this.themesServiceDatabase = themesServiceDatabase;
  }

  @Reference
  public void setStaticFileService(StaticFileService staticFileService) {
    this.staticFileService = staticFileService;
  }

  @Reference
  public void setComposerService(ComposerService composerService) {
    this.composerService = composerService;
  }

  @Reference
  public void setCoverImageService(CoverImageService coverImageService) {
    this.coverImageService = coverImageService;
  }

  @Reference
  public void setMediaInspectionService(MediaInspectionService mediaInspectionService) {
    this.mediaInspectionService = mediaInspectionService;
  }

  @Reference
  public void setWorkspace(Workspace workspace) {
    this.workspace = workspace;
  }

  @Reference
  @Override
  public void setServiceRegistry(ServiceRegistry serviceRegistry) {
    super.setServiceRegistry(serviceRegistry);
  }

  @Override
  public WorkflowOperationResult start(final WorkflowInstance workflowInstance, JobContext context)
          throws WorkflowOperationException {
    final MediaPackage mediaPackage = workflowInstance.getMediaPackage();
    final ConfiguredTagsAndFlavors tagsAndFlavors = getTagsAndFlavors(workflowInstance,
        Configuration.none, Configuration.atLeastOne, Configuration.many, Configuration.one);
    final Target target = new Target(tagsAndFlavors.getSingleTargetFlavor(), tagsAndFlavors.getTargetTags());

    final TrackSelector selector = new TrackSelector();
    tagsAndFlavors.getSrcFlavors().forEach(selector::addFlavor);
    final List<Track> sources = new ArrayList<>(selector.select(mediaPackage, false));
    if (sources.isEmpty()) {
      logger.info("No tracks matching {} in media package {}, skipping operation",
          tagsAndFlavors.getSrcFlavors(), mediaPackage.getIdentifier());
      return createResult(mediaPackage, Action.SKIP);
    }

    final Optional<Theme> theme = loadTheme(mediaPackage);
    final List<Track> videoTracks = sources.stream().filter(Track::hasVideo).toList();
    if (theme.isEmpty() || !isActive(theme.get()) || videoTracks.isEmpty()) {
      if (theme.isPresent() && isActive(theme.get())) {
        logger.info("No video tracks in media package {}, the theme is not applied", mediaPackage.getIdentifier());
      }
      for (Track source : sources) {
        copy(mediaPackage, source, target);
      }
      return createResult(mediaPackage, Action.CONTINUE);
    }

    logger.info("Applying theme {} to media package {}", theme.get().getId().orElse(null),
        mediaPackage.getIdentifier());
    final ThemeApplication application = new ThemeApplication(workflowInstance, theme.get(), target);
    try {
      application.apply(sources, videoTracks);
    } finally {
      application.cleanUp();
    }
    return createResult(mediaPackage, Action.CONTINUE, application.queueTime);
  }

  /**
   * Load the theme of the series of the media package.
   *
   * @return The theme or nothing if the event has no series or the series has no theme
   * @throws WorkflowOperationException
   *           If the theme of the series cannot be determined
   */
  private Optional<Theme> loadTheme(MediaPackage mediaPackage) throws WorkflowOperationException {
    final String series = mediaPackage.getSeries();
    if (series == null) {
      logger.info("Media package {} has no series and therefore no theme", mediaPackage.getIdentifier());
      return Optional.empty();
    }

    final String themeProperty;
    try {
      themeProperty = seriesService.getSeriesProperty(series, THEME_PROPERTY_NAME);
    } catch (NotFoundException e) {
      logger.info("Series {} of media package {} has no theme", series, mediaPackage.getIdentifier());
      return Optional.empty();
    } catch (SeriesException | UnauthorizedException e) {
      throw new WorkflowOperationException(format("Unable to read the theme of series %s", series), e);
    }

    final long themeId;
    try {
      themeId = Long.parseLong(StringUtils.trim(themeProperty));
    } catch (NumberFormatException e) {
      throw new WorkflowOperationException(format("Series %s references the invalid theme '%s'",
          series, themeProperty), e);
    }

    try {
      return Optional.of(themesServiceDatabase.getTheme(themeId));
    } catch (NotFoundException e) {
      throw new WorkflowOperationException(format("Series %s references theme %d, which does not exist",
          series, themeId), e);
    } catch (ThemesServiceDatabaseException e) {
      throw new WorkflowOperationException(format("Unable to load theme %d", themeId), e);
    }
  }

  private static boolean isActive(Theme theme) {
    return theme.isBumperActive() || theme.isTrailerActive() || theme.isTitleSlideActive()
        || theme.isWatermarkActive();
  }

  /**
   * Add a copy of a track with the target flavor and tags to the media package. The copy refers to the same file.
   */
  private Track copy(MediaPackage mediaPackage, Track source, Target target) {
    final Track copy = (Track) source.clone();
    copy.generateIdentifier();
    target.applyTo(copy, source);
    mediaPackage.addDerived(copy, source);
    return copy;
  }

  /**
   * Shift the timestamps of a WebVTT track and add the result to the media package.
   */
  private void shift(MediaPackage mediaPackage, Track source, long offset, Target target)
          throws WorkflowOperationException {
    final WebVTTSubtitle subtitle;
    try (InputStream in = new FileInputStream(workspace.get(source.getURI()))) {
      subtitle = new WebVTTParser().parse(in);
    } catch (IOException | NotFoundException | SubtitleParsingException e) {
      throw new WorkflowOperationException(format("Unable to read subtitle track %s", source.getURI()), e);
    }
    subtitle.shift(offset);

    final Track shifted = (Track) source.clone();
    shifted.generateIdentifier();
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      new WebVTTWriter().write(subtitle, out);
      final String fileName = FilenameUtils.getBaseName(source.getURI().getPath()) + ".vtt";
      final URI uri = workspace.put(mediaPackage.getIdentifier().toString(), shifted.getIdentifier(), fileName,
          new ByteArrayInputStream(out.toByteArray()));
      shifted.setURI(uri);
      try (InputStream in = workspace.read(uri)) {
        shifted.setChecksum(Checksum.create(ChecksumType.DEFAULT_TYPE, in));
      }
    } catch (IOException | NotFoundException e) {
      throw new WorkflowOperationException(format("Unable to store shifted subtitle track %s", source.getURI()), e);
    }
    target.applyTo(shifted, source);
    mediaPackage.addDerived(shifted, source);
  }

  /** Target flavor and tags of the elements created by this operation */
  private final class Target {
    private final MediaPackageElementFlavor flavor;
    private final ConfiguredTagsAndFlavors.TargetTags tags;

    private Target(MediaPackageElementFlavor flavor, ConfiguredTagsAndFlavors.TargetTags tags) {
      this.flavor = flavor;
      this.tags = tags;
    }

    /** Set the target flavor and tags on an element derived from a source element */
    private void applyTo(MediaPackageElement element, MediaPackageElement source) {
      element.setFlavor(flavor.applyTo(source.getFlavor()));
      element.clearTags();
      for (String tag : source.getTags()) {
        element.addTag(tag);
      }
      applyTargetTagsToElement(tags, element);
    }
  }

  /**
   * The application of a theme to the tracks of a media package. Keeps track of temporary files, which are removed
   * once the theme has been applied.
   */
  private final class ThemeApplication {
    private final MediaPackage mediaPackage;
    private final WorkflowOperationInstance operation;
    private final Theme theme;
    private final Target target;
    private final List<URI> temporaryFiles = new ArrayList<>();
    private long queueTime = 0;

    private ThemeApplication(WorkflowInstance workflowInstance, Theme theme, Target target) {
      this.mediaPackage = workflowInstance.getMediaPackage();
      this.operation = workflowInstance.getCurrentOperation();
      this.theme = theme;
      this.target = target;
    }

    private void apply(List<Track> sources, List<Track> videoTracks) throws WorkflowOperationException {
      // Load and prepare all parts of the theme first, so that an invalid theme fails before any media is processed
      final Optional<Track> bumper = theme.isBumperActive()
          ? Optional.of(loadVideo(theme.getBumperFile(), "bumper"))
          : Optional.empty();
      final Optional<Track> trailer = theme.isTrailerActive()
          ? Optional.of(loadVideo(theme.getTrailerFile(), "trailer"))
          : Optional.empty();
      final Optional<Attachment> watermark = theme.isWatermarkActive()
          ? Optional.of(loadAttachment(theme.getWatermarkFile(), "watermark"))
          : Optional.empty();
      final Optional<Track> titleSlide = theme.isTitleSlideActive()
          ? Optional.of(createTitleSlide(videoTracks))
          : Optional.empty();

      // Render the watermark into the video tracks
      final Map<Track, Track> mainParts = new LinkedHashMap<>();
      if (watermark.isPresent()) {
        final Map<Track, Job> jobs = new LinkedHashMap<>();
        for (Track track : videoTracks) {
          jobs.put(track, renderWatermark(track, watermark.get()));
        }
        waitFor(jobs.values());
        for (Map.Entry<Track, Job> entry : jobs.entrySet()) {
          mainParts.put(entry.getKey(), temporary(trackFrom(entry.getValue())));
        }
      } else {
        videoTracks.forEach(track -> mainParts.put(track, track));
      }

      // Add bumper, title slide and trailer
      final Map<Track, Job> concatJobs = new LinkedHashMap<>();
      for (Map.Entry<Track, Track> entry : mainParts.entrySet()) {
        final List<Track> parts = new ArrayList<>();
        bumper.ifPresent(parts::add);
        titleSlide.ifPresent(parts::add);
        parts.add(entry.getValue());
        trailer.ifPresent(parts::add);
        if (parts.size() > 1) {
          concatJobs.put(entry.getKey(), concat(entry.getKey(), parts));
        }
      }
      waitFor(concatJobs.values());

      for (Track source : videoTracks) {
        final Track result = concatJobs.containsKey(source)
            ? trackFrom(concatJobs.get(source))
            : mainParts.get(source);
        addResult(source, result);
      }

      // Subtitles need to be shifted by the length of everything added in front of the recording
      long offset = 0;
      for (Track prefix : List.of(bumper, titleSlide).stream().flatMap(Optional::stream).toList()) {
        if (prefix.getDuration() == null) {
          throw new WorkflowOperationException(format("Unable to determine the duration of %s", prefix.getURI()));
        }
        offset += prefix.getDuration();
      }

      for (Track source : sources) {
        if (source.hasVideo()) {
          continue;
        }
        if (source.hasAudio() || offset == 0) {
          // Audio-only tracks next to video tracks are not themed
          copy(mediaPackage, source, target);
        } else {
          shift(mediaPackage, source, offset, target);
        }
      }
    }

    /** Add a processed video track to the media package */
    private void addResult(Track source, Track result) throws WorkflowOperationException {
      if (result == source) {
        copy(mediaPackage, source, target);
        return;
      }
      temporaryFiles.remove(result.getURI());
      result.generateIdentifier();
      try {
        result.setURI(workspace.moveTo(result.getURI(), mediaPackage.getIdentifier().toString(),
            result.getIdentifier(), "themed." + FilenameUtils.getExtension(result.getURI().getPath())));
      } catch (NotFoundException | IOException e) {
        throw new WorkflowOperationException(format("Unable to move themed track %s", result.getURI()), e);
      }
      target.applyTo(result, source);
      mediaPackage.addDerived(result, source);
    }

    /** Put a file of the theme into the workspace */
    private URI loadFile(String fileId, String name) throws WorkflowOperationException {
      if (StringUtils.isBlank(fileId)) {
        throw new WorkflowOperationException(format("The %s of theme %s is active, but has no file",
            name, theme.getId().orElse(null)));
      }
      try (InputStream in = staticFileService.getFile(fileId)) {
        final String fileName = staticFileService.getFileName(fileId);
        return temporary(workspace.put(mediaPackage.getIdentifier().toString(), UUID.randomUUID().toString(),
            fileName, in));
      } catch (NotFoundException e) {
        throw new WorkflowOperationException(format("The %s file %s of theme %s does not exist",
            name, fileId, theme.getId().orElse(null)), e);
      } catch (IOException e) {
        throw new WorkflowOperationException(format("Unable to load the %s file %s of theme %s",
            name, fileId, theme.getId().orElse(null)), e);
      }
    }

    /** Load a video of the theme and inspect it */
    private Track loadVideo(String fileId, String name) throws WorkflowOperationException {
      final URI uri = loadFile(fileId, name);
      final Job job;
      try {
        job = mediaInspectionService.inspect(uri);
      } catch (MediaInspectionException e) {
        throw new WorkflowOperationException(format("Unable to inspect the %s of the theme", name), e);
      }
      waitFor(List.of(job));
      final Track track = trackFrom(job);
      if (!track.hasVideo()) {
        throw new WorkflowOperationException(format("The %s of the theme has no video stream", name));
      }
      return track;
    }

    /** Load an image of the theme */
    private Attachment loadAttachment(String fileId, String name) throws WorkflowOperationException {
      final URI uri = loadFile(fileId, name);
      final Attachment attachment = (Attachment) ELEMENT_BUILDER_FACTORY.newElementBuilder()
          .newElement(MediaPackageElement.Type.Attachment, BRANDING_FLAVOR);
      attachment.generateIdentifier();
      attachment.setURI(uri);
      try {
        attachment.setMimeType(MimeTypes.fromURI(uri));
      } catch (UnknownFileTypeException e) {
        logger.debug("Unable to detect the mime type of {}", uri);
      }
      return attachment;
    }

    /** Create the title slide video */
    private Track createTitleSlide(List<Track> videoTracks) throws WorkflowOperationException {
      final Attachment background = StringUtils.isNotBlank(theme.getTitleSlideBackground())
          ? loadAttachment(theme.getTitleSlideBackground(), "title slide background")
          : extractTitleSlideBackground(videoTracks);

      final String xsl = loadStylesheet();
      final String metadata = loadMetadata();
      final int width = getIntConfig(TITLE_SLIDE_WIDTH, DEFAULT_TITLE_SLIDE_WIDTH);
      final int height = getIntConfig(TITLE_SLIDE_HEIGHT, DEFAULT_TITLE_SLIDE_HEIGHT);

      final Attachment slide;
      try {
        final String backgroundPath = workspace.get(background.getURI()).getAbsolutePath();
        final Job job = coverImageService.generateCoverImage(metadata, xsl, String.valueOf(width),
            String.valueOf(height), backgroundPath, BRANDING_FLAVOR.toString());
        waitFor(List.of(job));
        slide = (Attachment) temporary(elementFrom(job));
      } catch (CoverImageException | NotFoundException | IOException e) {
        throw new WorkflowOperationException("Unable to create the title slide image", e);
      }

      final double duration = getDoubleConfig(TITLE_SLIDE_DURATION, DEFAULT_TITLE_SLIDE_DURATION);
      final String profile = getConfig(TITLE_SLIDE_VIDEO_ENCODING_PROFILE, DEFAULT_TITLE_SLIDE_VIDEO_ENCODING_PROFILE);
      try {
        final Job job = composerService.imageToVideo(slide, profile, duration);
        waitFor(List.of(job));
        return temporary(trackFrom(job));
      } catch (EncoderException | MediaPackageException e) {
        throw new WorkflowOperationException("Unable to create the title slide video", e);
      }
    }

    /** Extract the title slide background from a video, preferring the presentation */
    private Attachment extractTitleSlideBackground(List<Track> videoTracks) throws WorkflowOperationException {
      final Track source = videoTracks.stream()
          .filter(track -> "presentation".equals(track.getFlavor().getType()))
          .findFirst()
          .orElse(videoTracks.get(0));
      final String profile = getConfig(TITLE_SLIDE_IMAGE_ENCODING_PROFILE,
          DEFAULT_TITLE_SLIDE_IMAGE_ENCODING_PROFILE);
      try {
        final Job job = composerService.image(source, profile, TITLE_SLIDE_BACKGROUND_TIME);
        waitFor(List.of(job));
        final List<? extends MediaPackageElement> images = MediaPackageElementParser.getArrayFromXml(
            job.getPayload());
        if (images.isEmpty()) {
          throw new WorkflowOperationException(format("No title slide background extracted from %s", source));
        }
        return (Attachment) temporary(images.get(0));
      } catch (EncoderException | MediaPackageException e) {
        throw new WorkflowOperationException("Unable to extract the title slide background", e);
      }
    }

    private String loadStylesheet() throws WorkflowOperationException {
      String location = getConfig(TITLE_SLIDE_STYLESHEET, DEFAULT_TITLE_SLIDE_STYLESHEET);
      if (karafEtc != null) {
        location = location.replace("${karaf.etc}", karafEtc);
      }
      try {
        return Files.readString(Path.of(URI.create(location)), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException | IOException e) {
        throw new WorkflowOperationException(format("Unable to read the title slide stylesheet %s", location), e);
      }
    }

    private String loadMetadata() throws WorkflowOperationException {
      final Catalog[] episodes = mediaPackage.getCatalogs(MediaPackageElements.EPISODE);
      if (episodes.length == 0) {
        throw new WorkflowOperationException("The title slide needs episode metadata, but there is none");
      }
      final DublinCoreCatalog episode = DublinCoreUtil.loadDublinCore(workspace, episodes[0]);
      final Catalog[] series = mediaPackage.getCatalogs(MediaPackageElements.SERIES);
      return CoverImageMetadata.toXml(episode,
          series.length == 0 ? null : DublinCoreUtil.loadDublinCore(workspace, series[0]));
    }

    /** Start rendering the watermark into a video track */
    private Job renderWatermark(Track track, Attachment watermark) throws WorkflowOperationException {
      final Dimension videoDimension = dimension(track);
      final AbsolutePositionLayoutSpec watermarkLayout = watermarkLayout(theme.getWatermarkPosition());

      final BufferedImage image;
      try {
        final File file = workspace.get(watermark.getURI());
        image = ImageIO.read(file);
      } catch (NotFoundException | IOException e) {
        throw new WorkflowOperationException("Unable to read the watermark image", e);
      }
      if (image == null) {
        throw new WorkflowOperationException(
            "Unable to read the watermark image. It must be a GIF, PNG, JPEG or BMP file.");
      }
      final Dimension imageDimension = Dimension.dimension(image.getWidth(), image.getHeight());

      final HorizontalCoverageLayoutSpec videoLayout = new HorizontalCoverageLayoutSpec(
          new AnchorOffset(Anchors.TOP_LEFT, Anchors.TOP_LEFT, offset(0, 0)), 1.0);
      final LaidOutElement<Track> video = new LaidOutElement<>(track, LayoutManager
          .multiShapeLayout(videoDimension, List.of(Tuple.tuple(videoDimension, videoLayout)))
          .getShapes().get(0));
      final LaidOutElement<Attachment> watermarkElement = new LaidOutElement<>(watermark, LayoutManager
          .absoluteMultiShapeLayout(videoDimension, List.of(Tuple.tuple(imageDimension, watermarkLayout)))
          .getShapes().get(0));

      final String profile = getConfig(WATERMARK_ENCODING_PROFILE, DEFAULT_WATERMARK_ENCODING_PROFILE);
      try {
        return composerService.composite(videoDimension, Optional.empty(), video, Optional.of(watermarkElement),
            profile, "black", ComposerService.BOTH);
      } catch (EncoderException | MediaPackageException e) {
        throw new WorkflowOperationException(format("Unable to render the watermark into %s", track), e);
      }
    }

    /** Start concatenating the parts of a themed video track */
    private Job concat(Track source, List<Track> parts) throws WorkflowOperationException {
      final String profile = getConfig(CONCAT_ENCODING_PROFILE, DEFAULT_CONCAT_ENCODING_PROFILE);
      final Float frameRate = videoStream(source).getFrameRate();
      try {
        final Track[] tracks = parts.toArray(new Track[0]);
        if (frameRate != null && frameRate > 0) {
          return composerService.concat(profile, dimension(source), frameRate, false, tracks);
        }
        return composerService.concat(profile, dimension(source), false, tracks);
      } catch (EncoderException | MediaPackageException e) {
        throw new WorkflowOperationException(format("Unable to add the theme videos to %s", source), e);
      }
    }

    private <T extends MediaPackageElement> T temporary(T element) {
      temporary(element.getURI());
      return element;
    }

    private URI temporary(URI uri) {
      temporaryFiles.add(uri);
      return uri;
    }

    /** Remove all temporary files */
    private void cleanUp() {
      for (URI uri : temporaryFiles) {
        try {
          workspace.delete(uri);
        } catch (NotFoundException | IOException e) {
          logger.warn("Unable to delete temporary file {}", uri, e);
        }
      }
    }

    private void waitFor(Collection<Job> jobs) throws WorkflowOperationException {
      if (jobs.isEmpty()) {
        return;
      }
      if (!waitForStatus(jobs.toArray(new Job[0])).isSuccess()) {
        throw new WorkflowOperationException("A job for applying the theme did not complete successfully");
      }
      for (Job job : jobs) {
        queueTime += job.getQueueTime() == null ? 0 : job.getQueueTime();
      }
    }

    private MediaPackageElement elementFrom(Job job) throws WorkflowOperationException {
      try {
        final Job finished = serviceRegistry.getJob(job.getId());
        if (StringUtils.isBlank(finished.getPayload())) {
          throw new WorkflowOperationException(format("Job %d did not return a result", job.getId()));
        }
        return MediaPackageElementParser.getFromXml(finished.getPayload());
      } catch (WorkflowOperationException e) {
        throw e;
      } catch (Exception e) {
        throw new WorkflowOperationException(format("Unable to read the result of job %d", job.getId()), e);
      }
    }

    private Track trackFrom(Job job) throws WorkflowOperationException {
      return (Track) elementFrom(job);
    }

    private String getConfig(String key, String defaultValue) {
      return Optional.ofNullable(StringUtils.trimToNull(operation.getConfiguration(key))).orElse(defaultValue);
    }

    private int getIntConfig(String key, int defaultValue) throws WorkflowOperationException {
      final String value = getConfig(key, Integer.toString(defaultValue));
      try {
        return Integer.parseInt(value);
      } catch (NumberFormatException e) {
        throw new WorkflowOperationException(format("Configuration key '%s' must be an integer", key), e);
      }
    }

    private double getDoubleConfig(String key, double defaultValue) throws WorkflowOperationException {
      final String value = getConfig(key, Double.toString(defaultValue));
      try {
        return Double.parseDouble(value);
      } catch (NumberFormatException e) {
        throw new WorkflowOperationException(format("Configuration key '%s' must be a number", key), e);
      }
    }
  }

  private static VideoStream videoStream(Track track) throws WorkflowOperationException {
    return Arrays.stream(track.getStreams())
        .filter(VideoStream.class::isInstance)
        .map(VideoStream.class::cast)
        .findFirst()
        .orElseThrow(() -> new WorkflowOperationException(format("Track %s has no video stream", track)));
  }

  private static Dimension dimension(Track track) throws WorkflowOperationException {
    final VideoStream stream = videoStream(track);
    if (stream.getFrameWidth() == null || stream.getFrameHeight() == null) {
      throw new WorkflowOperationException(format("Unable to determine the resolution of %s", track));
    }
    return Dimension.dimension(stream.getFrameWidth(), stream.getFrameHeight());
  }

  /** Layout of the watermark for the position configured in the theme */
  static AbsolutePositionLayoutSpec watermarkLayout(String position) throws WorkflowOperationException {
    if (position == null) {
      throw new WorkflowOperationException("The watermark of the theme has no position");
    }
    return switch (position) {
      case "topLeft" -> new AbsolutePositionLayoutSpec(
          new AnchorOffset(Anchors.TOP_LEFT, Anchors.TOP_LEFT, offset(WATERMARK_MARGIN, WATERMARK_MARGIN)));
      case "topRight" -> new AbsolutePositionLayoutSpec(
          new AnchorOffset(Anchors.TOP_RIGHT, Anchors.TOP_RIGHT, offset(-WATERMARK_MARGIN, WATERMARK_MARGIN)));
      case "bottomLeft" -> new AbsolutePositionLayoutSpec(
          new AnchorOffset(Anchors.BOTTOM_LEFT, Anchors.BOTTOM_LEFT, offset(WATERMARK_MARGIN, -WATERMARK_MARGIN)));
      case "bottomRight" -> new AbsolutePositionLayoutSpec(
          new AnchorOffset(Anchors.BOTTOM_RIGHT, Anchors.BOTTOM_RIGHT, offset(-WATERMARK_MARGIN, -WATERMARK_MARGIN)));
      default -> throw new WorkflowOperationException(format("Unknown watermark position: %s", position));
    };
  }
}
