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

package org.opencastproject.videogrid.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Describes a single section of a video grid: the area to render, the background color, the duration of the section
 * and the videos to show in it.
 *
 * This is pure data. The video grid service builds the actual encoding command from it. Callers can never pass
 * command line arguments or filter definitions to the service.
 */
public final class VideoGridSection {

  /** Upper limit for any width or height (8K) */
  public static final int MAX_DIMENSION = 8192;

  /** Upper limit for the number of videos shown in one section */
  public static final int MAX_TILES = 256;

  private static final Pattern COLOR_PATTERN = Pattern.compile("0x[A-Fa-f0-9]{6}");

  private int x = 0;
  private int y = 0;
  private int width;
  private int height;
  private String bgColor;
  private long duration;
  private List<Tile> tiles = new ArrayList<>();

  /** No-arg constructor for deserialization */
  public VideoGridSection() {
  }

  /**
   * Create a new section description.
   *
   * @param x
   *          Horizontal position of the video area
   * @param y
   *          Vertical position of the video area
   * @param width
   *          Width of the resulting video
   * @param height
   *          Height of the resulting video
   * @param bgColor
   *          Background color in the form <code>0xRRGGBB</code>
   * @param duration
   *          Duration of the section in milliseconds
   * @param tiles
   *          The videos to show in the section
   */
  public VideoGridSection(int x, int y, int width, int height, String bgColor, long duration, List<Tile> tiles) {
    this.x = x;
    this.y = y;
    this.width = width;
    this.height = height;
    this.bgColor = bgColor;
    this.duration = duration;
    this.tiles = new ArrayList<>(tiles);
  }

  public int getX() {
    return x;
  }

  public int getY() {
    return y;
  }

  public int getWidth() {
    return width;
  }

  public int getHeight() {
    return height;
  }

  public String getBgColor() {
    return bgColor;
  }

  public long getDuration() {
    return duration;
  }

  public List<Tile> getTiles() {
    return tiles == null ? Collections.emptyList() : Collections.unmodifiableList(tiles);
  }

  /**
   * Check that all values are within their allowed ranges.
   *
   * @throws IllegalArgumentException
   *          if any value is invalid
   */
  public void validate() throws IllegalArgumentException {
    checkRange("x", x, 0, MAX_DIMENSION);
    checkRange("y", y, 0, MAX_DIMENSION);
    checkRange("width", width, 1, MAX_DIMENSION);
    checkRange("height", height, 1, MAX_DIMENSION);
    if (bgColor == null || !COLOR_PATTERN.matcher(bgColor).matches()) {
      throw new IllegalArgumentException("Background color must be of the form 0xRRGGBB");
    }
    if (duration <= 0) {
      throw new IllegalArgumentException("Duration must be positive");
    }
    if (tiles == null) {
      throw new IllegalArgumentException("List of tiles must not be null");
    }
    if (tiles.size() > MAX_TILES) {
      throw new IllegalArgumentException("Too many tiles");
    }
    for (Tile tile : tiles) {
      if (tile == null) {
        throw new IllegalArgumentException("Tile must not be null");
      }
      tile.validate();
    }
  }

  private static void checkRange(String name, long value, long min, long max) {
    if (value < min || value > max) {
      throw new IllegalArgumentException(String.format("%s must be between %d and %d", name, min, max));
    }
  }

  /**
   * A single video shown in a section of the video grid.
   */
  public static final class Tile {
    private String trackId;
    private int width;
    private int height;
    private long startTime;

    /** No-arg constructor for deserialization */
    public Tile() {
    }

    /**
     * Create a new tile.
     *
     * @param trackId
     *          Identifier of the source track. The track must be passed to the service along with the section.
     * @param width
     *          Width of the source video, used to keep the aspect ratio
     * @param height
     *          Height of the source video, used to keep the aspect ratio
     * @param startTime
     *          Position in the source video in milliseconds at which this section starts
     */
    public Tile(String trackId, int width, int height, long startTime) {
      this.trackId = trackId;
      this.width = width;
      this.height = height;
      this.startTime = startTime;
    }

    public String getTrackId() {
      return trackId;
    }

    public int getWidth() {
      return width;
    }

    public int getHeight() {
      return height;
    }

    public long getStartTime() {
      return startTime;
    }

    void validate() throws IllegalArgumentException {
      if (trackId == null || trackId.isEmpty()) {
        throw new IllegalArgumentException("Track identifier must be set");
      }
      checkRange("tile width", width, 1, MAX_DIMENSION);
      checkRange("tile height", height, 1, MAX_DIMENSION);
      if (startTime < 0) {
        throw new IllegalArgumentException("Start time must not be negative");
      }
    }
  }
}
