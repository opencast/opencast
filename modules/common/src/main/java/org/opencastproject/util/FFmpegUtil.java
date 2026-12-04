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

import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.BundleContext;

/**
 * Central place to look up the FFmpeg and FFprobe binaries configured for Opencast.
 *
 * All services running FFmpeg or FFprobe should use this so that a binary configured in
 * {@code custom.properties} is used consistently.
 */
public final class FFmpegUtil {

  /** Configuration key for the FFmpeg binary */
  public static final String FFMPEG_BINARY_CONFIG = "org.opencastproject.composer.ffmpeg.path";

  /** Default FFmpeg binary, looked up in the system path */
  public static final String FFMPEG_BINARY_DEFAULT = "ffmpeg";

  /** Configuration key for the FFprobe binary */
  public static final String FFPROBE_BINARY_CONFIG = "org.opencastproject.inspection.ffprobe.path";

  /** Default FFprobe binary, looked up in the system path */
  public static final String FFPROBE_BINARY_DEFAULT = "ffprobe";

  private FFmpegUtil() {
  }

  /**
   * Get the configured FFmpeg binary.
   *
   * @param bundleContext
   *          the bundle context to read the configuration from, may be {@code null}
   * @return the configured binary or {@value #FFMPEG_BINARY_DEFAULT} if none is configured
   */
  public static String ffmpegBinary(BundleContext bundleContext) {
    return getBinary(bundleContext, FFMPEG_BINARY_CONFIG, FFMPEG_BINARY_DEFAULT);
  }

  /**
   * Get the configured FFprobe binary.
   *
   * @param bundleContext
   *          the bundle context to read the configuration from, may be {@code null}
   * @return the configured binary or {@value #FFPROBE_BINARY_DEFAULT} if none is configured
   */
  public static String ffprobeBinary(BundleContext bundleContext) {
    return getBinary(bundleContext, FFPROBE_BINARY_CONFIG, FFPROBE_BINARY_DEFAULT);
  }

  private static String getBinary(BundleContext bundleContext, String key, String defaultBinary) {
    if (bundleContext == null) {
      return defaultBinary;
    }
    return StringUtils.defaultIfBlank(StringUtils.trim(bundleContext.getProperty(key)), defaultBinary);
  }
}
