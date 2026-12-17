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

package org.opencastproject.publication.api;

import org.opencastproject.job.api.Job;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.Track;

import java.util.List;

/**
 * Publishes elements from MediaPackages to youtube.
 */
public interface YouTubePublicationService {

  /**
   * Identifier for service registration and location
   */
  String JOB_TYPE = "org.opencastproject.publication.youtube";

  /**
   * Publishes a media package element with an optional thumbnail.
   *
   * @param mediaPackage
   *          the media package
   * @param track
   *          the track of the media package to publish
   * @param thumbnail
   *          the thumbnail of the media package to publish
   * @param captions
   *          the list of captions to publish
   * @return The job
   * @throws PublicationException
   *           if there was a problem publishing the media
   */
  Job publish(MediaPackage mediaPackage, Track track, Attachment thumbnail, List<Track> captions)
          throws PublicationException;

  /**
   * Retract a media package element from the distribution channel.
   *
   * @param mediaPackage
   *          the media package
   * @throws PublicationException
   *           if there was a problem retracting the mediapackage
   */
  Job retract(MediaPackage mediaPackage) throws PublicationException;

  /**
   * Creates a new YouTube playlist.
   *
   * @param title
   *          the playlist title
   * @param description
   *          the playlist description, may be {@code null}
   * @param privacyStatus
   *          one of "public", "unlisted" or "private"
   * @return The job
   * @throws PublicationException
   *           if there was a problem creating the playlist
   */
  Job createPlaylist(String title, String description, String privacyStatus) throws PublicationException;

  /**
   * Updates the title and/or description of an existing YouTube playlist.
   *
   * @param playlistId
   *          the YouTube playlist id
   * @param title
   *          the new title, or {@code null} to leave unchanged
   * @param description
   *          the new description, or {@code null} to leave unchanged
   * @return The job
   * @throws PublicationException
   *           if there was a problem updating the playlist
   */
  Job updatePlaylist(String playlistId, String title, String description) throws PublicationException;

  /**
   * Deletes a YouTube playlist.
   *
   * @param playlistId
   *          the YouTube playlist id
   * @return The job
   * @throws PublicationException
   *           if there was a problem deleting the playlist
   */
  Job deletePlaylist(String playlistId) throws PublicationException;

  /**
   * Adds a video to a YouTube playlist.
   *
   * @param playlistId
   *          the YouTube playlist id
   * @param videoId
   *          the YouTube video id
   * @return The job
   * @throws PublicationException
   *           if there was a problem adding the video to the playlist
   */
  Job addPlaylistItem(String playlistId, String videoId) throws PublicationException;

  /**
   * Removes a video from a YouTube playlist.
   *
   * @param playlistId
   *          the YouTube playlist id
   * @param videoId
   *          the YouTube video id
   * @return The job
   * @throws PublicationException
   *           if there was a problem removing the video from the playlist
   */
  Job removePlaylistItem(String playlistId, String videoId) throws PublicationException;

}
