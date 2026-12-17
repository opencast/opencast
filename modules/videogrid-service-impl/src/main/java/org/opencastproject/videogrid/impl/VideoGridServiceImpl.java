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

import org.opencastproject.job.api.AbstractJobProducer;
import org.opencastproject.job.api.Job;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.util.ConfigurationException;
import org.opencastproject.util.FFmpegUtil;
import org.opencastproject.util.IoSupport;
import org.opencastproject.util.LoadUtil;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.videogrid.api.VideoGridSection;
import org.opencastproject.videogrid.api.VideoGridService;
import org.opencastproject.videogrid.api.VideoGridServiceException;
import org.opencastproject.workspace.api.Workspace;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Create video grids */
@Component(
    immediate = true,
    service = { VideoGridService.class },
    property = {
        "service.description=Video Grid Service"
    }
)
public class VideoGridServiceImpl extends AbstractJobProducer implements VideoGridService {

  /** Configuration key for this operation's job load */
  private static final String JOB_LOAD_CONFIG = "job.load.videogrid";

  /** The load introduced on the system by creating a job */
  private static final float JOB_LOAD_DEFAULT = 1.5f;

  /** The load introduced on the system by creating a job */
  private float jobLoad = JOB_LOAD_DEFAULT;

  private static final Logger logger = LoggerFactory.getLogger(VideoGridServiceImpl.class);

  /** List of available operations on jobs */
  private static final String OPERATION = "createPartialTrack";

  /** Services */
  private Workspace workspace;
  private ServiceRegistry serviceRegistry;
  private SecurityService securityService;
  private UserDirectoryService userDirectoryService;
  private OrganizationDirectoryService organizationDirectoryService;

  /** For JSON serialization */
  private static final Gson gson = new Gson();

  /** Path to the FFmpeg binary */
  private String ffmpegBinary = FFmpegUtil.FFMPEG_BINARY_DEFAULT;

  /** Name used for the labels in the ffmpeg filter graph */
  private static final String LAYOUT_NAME = "webcam";

  /** Static parts of the ffmpeg command */
  private static final String[] FFMPEG_ARGS = {"-y", "-v", "warning", "-nostats", "-max_error_rate", "1.0"};
  private static final String FFMPEG_WF_CODEC = "h264";
  private static final int FFMPEG_WF_FRAMERATE = 24;
  private static final String[] FFMPEG_WF_ARGS = {
      "-an", "-codec", FFMPEG_WF_CODEC,
      "-q:v", "2",
      "-g", Integer.toString(FFMPEG_WF_FRAMERATE * 10),
      "-pix_fmt", "yuv420p",
      "-r", Integer.toString(FFMPEG_WF_FRAMERATE)
  };

  /** Creates a new videogrid service instance. */
  public VideoGridServiceImpl() {
    super(JOB_TYPE);
  }

  @Activate
  public void activate(ComponentContext cc, Map<String, Object> properties) throws ConfigurationException {
    super.activate(cc);
    ffmpegBinary = FFmpegUtil.ffmpegBinary(cc.getBundleContext());
    logger.debug("ffmpeg binary set to {}", ffmpegBinary);
    updated(properties);
    logger.debug("Activated videogrid service");
  }

  @Modified
  public void updated(Map<String, Object> properties) throws ConfigurationException {
    logger.debug("Start updating videogrid service");

    jobLoad = LoadUtil.getConfiguredLoadValue(properties, JOB_LOAD_CONFIG, JOB_LOAD_DEFAULT, serviceRegistry);
    logger.debug("Set videogrid job load to {}", jobLoad);

    logger.debug("Finished updating videogrid service");
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.job.api.AbstractJobProducer#process(org.opencastproject.job.api.Job)
   */
  @Override
  protected String process(Job job) throws Exception {
    logger.debug("Started processing job {}", job.getId());
    if (!OPERATION.equals(job.getOperation())) {
      throw new ServiceRegistryException(String.format("This service can't handle operations of type '%s'",
              job.getOperation()));
    }

    // Parse arguments. The first argument describes the section to render, all others are the source tracks.
    List<String> arguments = job.getArguments();
    VideoGridSection section = parseSection(arguments.get(0));
    List<Track> tracks = new ArrayList<>();
    for (int i = 1; i < arguments.size(); i++) {
      tracks.add((Track) MediaPackageElementParser.getFromXml(arguments.get(i)));
    }
    checkTracks(section, tracks);

    String outputDirPath = String.format("%s/videogrid/%d/", workspace.rootDirectory(), job.getId());
    FileUtils.forceMkdir(new File(outputDirPath));

    // Get the local paths of all source videos
    Map<String, String> trackPaths = new HashMap<>();
    for (VideoGridSection.Tile tile : section.getTiles()) {
      if (!trackPaths.containsKey(tile.getTrackId())) {
        Track track = tracks.stream()
                .filter(t -> tile.getTrackId().equals(t.getIdentifier()))
                .findFirst()
                .get();
        trackPaths.put(tile.getTrackId(), getTrackPath(track));
      }
    }

    // Build the command. Nothing from the job arguments is passed to the process verbatim.
    String outputFile = outputDirPath + "videogrid_for_Job_" + job.getId() + ".mp4";
    List<String> command = buildCommand(ffmpegBinary, section, trackPaths, outputFile);

    logger.info("Running command: {}", command);

    // Run ffmpeg
    ProcessBuilder pb = new ProcessBuilder(command);
    pb.redirectErrorStream(true);
    Process ffmpegProcess = null;
    int exitCode = 1;
    BufferedReader errStream = null;
    try {
      ffmpegProcess = pb.start();

      errStream = new BufferedReader(new InputStreamReader(ffmpegProcess.getInputStream()));
      String line = errStream.readLine();
      while (line != null) {
        logger.info(line);
        line = errStream.readLine();
      }

      exitCode = ffmpegProcess.waitFor();
    } catch (IOException ex) {
      throw new VideoGridServiceException("Start ffmpeg process failed", ex);
    } catch (InterruptedException ex) {
      throw new VideoGridServiceException("Waiting for encoder process exited was interrupted unexpectedly", ex);
    } finally {
      IoSupport.closeQuietly(ffmpegProcess);
      IoSupport.closeQuietly(errStream);
      if (exitCode != 0) {
        try {
          logger.warn("FFMPEG process exited with errorcode: " + exitCode);
          FileUtils.forceDelete(new File(outputDirPath));
        } catch (IOException e) {
          // it is ok, no output file was generated by ffmpeg
        }
      }
    }

    if (exitCode != 0) {
      throw new Exception(String.format("The encoder process exited abnormally with exit code %s "
              + "using command\n%s", exitCode, String.join(" ", command)));
    }

    // Put generated video into workspace
    FileInputStream outputFileInputStream = null;
    URI videoFileUri;
    try {
      outputFileInputStream = new FileInputStream(outputFile);
      videoFileUri = workspace.putInCollection("videogrid",
              FilenameUtils.getName(outputFile), outputFileInputStream);
      logger.info("Copied the created video to the workspace {}", videoFileUri);
    } catch (FileNotFoundException ex) {
      throw new VideoGridServiceException(String.format("Video file '%s' not found", outputFile), ex);
    } catch (IOException ex) {
      throw new VideoGridServiceException(String.format(
              "Can't write video file '%s' to workspace", outputFile), ex);
    } catch (IllegalArgumentException ex) {
      throw new VideoGridServiceException(ex);
    } finally {
      IoSupport.closeQuietly(outputFileInputStream);
    }

    FileUtils.deleteQuietly(new File(workspace.rootDirectory(), String.format("videogrid/%d", job.getId())));

    // Return URIs to the videos;
    return gson.toJson(videoFileUri);
  }

  @Override
  public Job createPartialTrack(VideoGridSection section, Track... tracks)
          throws VideoGridServiceException, MediaPackageException {
    if (section == null) {
      throw new IllegalArgumentException("Section must not be null");
    }
    section.validate();
    checkTracks(section, Arrays.asList(tracks));
    List<String> jobArguments = new ArrayList<>();
    jobArguments.add(gson.toJson(section));
    for (Track track : tracks) {
      jobArguments.add(MediaPackageElementParser.getAsXml(track));
    }
    try {
      logger.debug("Create videogrid service job");
      return serviceRegistry.createJob(JOB_TYPE, OPERATION, jobArguments, jobLoad);
    } catch (ServiceRegistryException e) {
      throw new VideoGridServiceException(e);
    }
  }

  /**
   * Parse and validate a serialized section.
   *
   * @param json
   *          The section as JSON
   * @return The validated section
   * @throws IllegalArgumentException
   *          If the section cannot be parsed or is invalid
   */
  static VideoGridSection parseSection(String json) throws IllegalArgumentException {
    VideoGridSection section;
    try {
      section = gson.fromJson(json, VideoGridSection.class);
    } catch (JsonParseException e) {
      throw new IllegalArgumentException("Invalid video grid section", e);
    }
    if (section == null) {
      throw new IllegalArgumentException("Video grid section must not be empty");
    }
    section.validate();
    return section;
  }

  /**
   * Ensure that every tile of the section references one of the given tracks.
   *
   * @throws IllegalArgumentException
   *          If a tile references an unknown track
   */
  private static void checkTracks(VideoGridSection section, List<Track> tracks) throws IllegalArgumentException {
    for (VideoGridSection.Tile tile : section.getTiles()) {
      boolean found = tracks.stream()
              .anyMatch(track -> track != null && tile.getTrackId().equals(track.getIdentifier()));
      if (!found) {
        throw new IllegalArgumentException(String.format("Track with id %s could not be found", tile.getTrackId()));
      }
    }
  }

  /**
   * Create the ffmpeg command that generates a video for the given section.
   *
   * The videos of the section are arranged in a grid layout. The grid layout is calculated in a way that maximizes
   * area usage (i.e. minimizes the areas where the background color has to be shown) by checking the area usage for
   * each combination of vertical and horizontal rows, based on the resolution of the layout area. The number of tiles
   * per row/column is then used to generate a complex ffmpeg filter.
   *
   * All values used to build the command are either numbers, a validated color or file paths of the local
   * workspace, which are escaped for use in the filter graph.
   *
   * @param binary
   *          The FFmpeg binary to run
   * @param section
   *          The validated section to render
   * @param trackPaths
   *          Local file paths of the source videos by track identifier
   * @param outputFile
   *          Path of the file to write
   * @return A command line ready ffmpeg command
   */
  static List<String> buildCommand(String binary, VideoGridSection section, Map<String, String> trackPaths,
      String outputFile) {
    // Duration for this cut
    long duration = section.getDuration();
    String bgColor = section.getBgColor();
    int width = section.getWidth();
    int height = section.getHeight();

    String ffmpegFilter = String.format("color=c=%s:s=%dx%d:r=24", bgColor, width, height);

    List<VideoGridSection.Tile> videos = section.getTiles();
    int videoCount = videos.size();

    logger.debug("Laying out {} videos", videoCount);

    if (videoCount > 0) {
      int tilesH = 0;
      int tilesV = 0;
      int tileWidth = 0;
      int tileHeight = 0;
      long totalArea = 0;

      // Do and exhaustive search to maximize video areas
      for (int tmpTilesV = 1; tmpTilesV < videoCount + 1; tmpTilesV++) {
        int tmpTilesH = (int) Math.ceil((videoCount / (float) tmpTilesV));
        int tmpTileWidth = (int) (2 * Math.floor((float) width / tmpTilesH / 2));
        int tmpTileHeight = (int) (2 * Math.floor((float) height / tmpTilesV / 2));

        if (tmpTileWidth <= 0 || tmpTileHeight <= 0) {
          continue;
        }

        long tmpTotalArea = 0;
        for (VideoGridSection.Tile video : videos) {
          int[] videoScaled = aspectScale(video.getWidth(), video.getHeight(), tmpTileWidth, tmpTileHeight);
          tmpTotalArea += (long) videoScaled[0] * videoScaled[1];
        }

        if (tmpTotalArea > totalArea) {
          tilesH = tmpTilesH;
          tilesV = tmpTilesV;
          tileWidth = tmpTileWidth;
          tileHeight = tmpTileHeight;
          totalArea = tmpTotalArea;
        }
      }

      if (tilesH == 0 || tilesV == 0) {
        throw new IllegalArgumentException("Section is too small to fit all videos");
      }

      int tileX = 0;
      int tileY = 0;

      logger.debug("Tiling in a {}x{} grid", tilesH, tilesV);

      ffmpegFilter += String.format("[%s_in];", LAYOUT_NAME);

      for (VideoGridSection.Tile video : videos) {
        int[] videoScaled = aspectScale(video.getWidth(), video.getHeight(), tileWidth, tileHeight);
        int[] offset = padOffset(videoScaled[0], videoScaled[1], tileWidth, tileHeight);

        // TODO: Get a proper value instead of the badly hardcoded 0
        // Offset in case the pts is greater than 0
        long seekOffset = 0;

        // Webcam videos are variable, low fps; it might be that there's
        // no frame until some time after the seek point. Start decoding
        // 10s before the desired point to avoid this issue.
        long seek = video.getStartTime() - 10000;
        if (seek < 0) {
          seek = 0;
        }

        String padName = String.format("%s_x%d_y%d", LAYOUT_NAME, tileX, tileY);

        // Apply the video start time offset to seek to the correct point.
        // Only actually apply the offset if we're already seeking so we
        // don't start seeking in a file where we've overridden the seek
        // behaviour.
        if (seek > 0) {
          seek = seek + seekOffset;
        }
        ffmpegFilter += String.format("movie=filename=%s:sp=%s",
                escapeFilterValue(trackPaths.get(video.getTrackId())), msToS(seek));
        // Subtract away the offset from the timestamps, so the trimming
        // in the fps filter is accurate
        ffmpegFilter += String.format(",setpts=PTS-%s/TB", msToS(seekOffset));
        // fps filter fills in frames up to the desired start point, and
        // cuts the video there
        ffmpegFilter += String.format(",fps=%d:start_time=%s", FFMPEG_WF_FRAMERATE, msToS(video.getStartTime()));
        // Reset the timestamps to start at 0 so that everything is synced
        // for the video tiling, and scale to the desired size.
        ffmpegFilter += String.format(",setpts=PTS-STARTPTS,scale=%d:%d,setsar=1", videoScaled[0], videoScaled[1]);
        // And finally, pad the video to the desired aspect ratio
        ffmpegFilter += String.format(",pad=w=%d:h=%d:x=%d:y=%d:color=%s", tileWidth, tileHeight,
            offset[0], offset[1], bgColor);
        ffmpegFilter += String.format("[%s_movie];", padName);

        // In case the video was shorter than expected, we might have to pad
        // it to length. do that by concatenating a video generated by the
        // color filter. (It would be nice to repeat the last frame instead,
        // but there's no easy way to do that.)
        ffmpegFilter += String.format("color=c=%s:s=%dx%d:r=%d", bgColor, tileWidth, tileHeight,
            FFMPEG_WF_FRAMERATE);
        ffmpegFilter += String.format("[%s_pad];", padName);
        ffmpegFilter += String.format("[%s_movie][%s_pad]concat=n=2:v=1:a=0[%s];", padName, padName, padName);

        tileX += 1;
        if (tileX >= tilesH) {
          tileX = 0;
          tileY += 1;
        }
      }

      // Create the video rows
      int remaining = videoCount;
      for (tileY = 0; tileY < tilesV; tileY++) {
        int thisTilesH = Math.min(tilesH, remaining);
        remaining -= thisTilesH;

        for (tileX = 0; tileX < thisTilesH; tileX++) {
          ffmpegFilter += String.format("[%s_x%d_y%d]", LAYOUT_NAME, tileX, tileY);
        }
        if (thisTilesH > 1) {
          ffmpegFilter += String.format("hstack=inputs=%d,", thisTilesH);
        }
        ffmpegFilter += String.format("pad=w=%d:h=%d:color=%s", width, tileHeight, bgColor);
        ffmpegFilter += String.format("[%s_y%d];", LAYOUT_NAME, tileY);
      }

      // Stack the video rows
      for (tileY = 0; tileY < tilesV; tileY++) {
        ffmpegFilter += String.format("[%s_y%d]", LAYOUT_NAME, tileY);
      }
      if (tilesV > 1) {
        ffmpegFilter += String.format("vstack=inputs=%d,", tilesV);
      }
      ffmpegFilter += String.format("pad=w=%d:h=%d:color=%s", width, height, bgColor);
      ffmpegFilter += String.format("[%s];", LAYOUT_NAME);
      ffmpegFilter += String.format("[%s_in][%s]overlay=x=%d:y=%d", LAYOUT_NAME, LAYOUT_NAME,
          section.getX(), section.getY());
    }

    ffmpegFilter += String.format(",trim=end=%s", msToS(duration));

    List<String> ffmpegCmd = new ArrayList<>();
    ffmpegCmd.add(binary);
    ffmpegCmd.addAll(Arrays.asList(FFMPEG_ARGS));
    ffmpegCmd.add("-filter_complex");
    ffmpegCmd.add(ffmpegFilter);
    ffmpegCmd.addAll(Arrays.asList(FFMPEG_WF_ARGS));
    ffmpegCmd.add(outputFile);
    return ffmpegCmd;
  }

  /**
   * Escape a value so that it can be used as option value of a filter in an ffmpeg filter graph.
   *
   * This applies both escaping levels described in the ffmpeg filter documentation: The first level escapes the
   * value within the filter's option list; the second level escapes the result within the filter graph description.
   *
   * @param value
   *          The value to escape
   * @return The escaped value
   */
  static String escapeFilterValue(String value) {
    StringBuilder optionEscaped = new StringBuilder();
    // Iterate over code points, not chars, to never separate the two halves of a surrogate pair
    value.codePoints().forEach(c -> {
      if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || "/._-".indexOf(c) >= 0)) {
        optionEscaped.append('\\');
      }
      optionEscaped.appendCodePoint(c);
    });
    // Only ASCII characters are escaped here, so iterating over chars is safe
    StringBuilder graphEscaped = new StringBuilder();
    for (char c : optionEscaped.toString().toCharArray()) {
      if ("\\'[],;".indexOf(c) >= 0) {
        graphEscaped.append('\\');
      }
      graphEscaped.append(c);
    }
    return graphEscaped.toString();
  }

  /**
   * Scale the video resolution to fit the new resolution while maintaining aspect ratio
   *
   * @return Actual new width and height of the video, guaranteed to be the same or smaller as the intended values
   */
  private static int[] aspectScale(int oldWidth, int oldHeight, int newWidth, int newHeight) {
    if ((float) oldWidth / oldHeight > (float) newWidth / newHeight) {
      newHeight = (int) (2 * Math.round((float) oldHeight * newWidth / oldWidth / 2));
    } else {
      newWidth = (int) (2 * Math.round((float) oldWidth * newHeight / oldHeight / 2));
    }
    return new int[] { newWidth, newHeight };
  }

  /**
   * Calculate video offset from borders for ffmpeg pad operation
   *
   * @return The position (x, y) of the video within the padded area
   */
  private static int[] padOffset(int videoWidth, int videoHeight, int areaWidth, int areaHeight) {
    int padX = (int) (2 * Math.round((float) (areaWidth - videoWidth) / 4));
    int padY = (int) (2 * Math.round((float) (areaHeight - videoHeight) / 4));
    return new int[] { padX, padY };
  }

  /**
   * Converts milliseconds to seconds and to string
   *
   * @param timestamp
   *          Time in milliseconds, e.g. 12567
   * @return Time in seconds, e.g. "12.567"
   */
  private static String msToS(long timestamp) {
    double s = (double) timestamp / 1000;
    return String.format(Locale.US, "%.3f", s);   // Locale.US to get a . instead of a ,
  }

  /**
   * Returns the absolute path of the track
   *
   * @param track
   *          Track whose path you want
   * @return {@String} containing the absolute path of the given track
   * @throws VideoGridServiceException
   */
  private String getTrackPath(Track track) throws VideoGridServiceException {
    File mediaFile;
    try {
      mediaFile = workspace.get(track.getURI());
    } catch (NotFoundException e) {
      throw new VideoGridServiceException(
              "Error finding the media file in the workspace", e);
    } catch (IOException e) {
      throw new VideoGridServiceException(
              "Error reading the media file in the workspace", e);
    }
    return mediaFile.getAbsolutePath();
  }

  @Override
  protected ServiceRegistry getServiceRegistry() {
    return serviceRegistry;
  }

  @Override
  protected SecurityService getSecurityService() {
    return securityService;
  }

  @Override
  protected UserDirectoryService getUserDirectoryService() {
    return userDirectoryService;
  }

  @Override
  protected OrganizationDirectoryService getOrganizationDirectoryService() {
    return organizationDirectoryService;
  }

  @Reference
  public void setWorkspace(Workspace workspace) {
    this.workspace = workspace;
  }

  @Reference
  public void setServiceRegistry(ServiceRegistry jobManager) {
    this.serviceRegistry = jobManager;
  }

  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  @Reference
  public void setUserDirectoryService(UserDirectoryService userDirectoryService) {
    this.userDirectoryService = userDirectoryService;
  }

  @Reference
  public void setOrganizationDirectoryService(OrganizationDirectoryService organizationDirectoryService) {
    this.organizationDirectoryService = organizationDirectoryService;
  }
}
