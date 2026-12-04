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

package org.opencastproject.publication.youtube.remote;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobParser;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageParser;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.publication.api.PublicationException;
import org.opencastproject.publication.api.YouTubePublicationService;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.serviceregistry.api.RemoteBase;
import org.opencastproject.serviceregistry.api.ServiceRegistry;

import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpResponse;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.methods.HttpDelete;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.message.BasicNameValuePair;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * A remote youtube service invoker.
 */
@Component(
    immediate = true,
    service = YouTubePublicationService.class,
    property = {
        "service.description=Publication (youTube) Remote Service Proxy"
    }
)
public class YouTubePublicationServiceRemoteImpl extends RemoteBase implements YouTubePublicationService {

  /** The logger */
  private static final Logger logger = LoggerFactory.getLogger(YouTubePublicationServiceRemoteImpl.class);

  public YouTubePublicationServiceRemoteImpl() {
    super(JOB_TYPE);
  }

  @Override
  public Job publish(MediaPackage mediaPackage, Track track, Attachment thumbnail, List<Track> captions)
          throws PublicationException {
    final String trackId = track.getIdentifier();
    List<BasicNameValuePair> params = new ArrayList<BasicNameValuePair>();
    params.add(new BasicNameValuePair("mediapackage", MediaPackageParser.getAsXml(mediaPackage)));
    params.add(new BasicNameValuePair("elementId", trackId));
    if (thumbnail != null) {
      params.add(new BasicNameValuePair("thumbnailId", thumbnail.getIdentifier()));
    }
    if (captions != null && !captions.isEmpty()) {
      List<String> captionIds = new ArrayList<>();
      for (Track caption : captions) {
        captionIds.add(caption.getIdentifier());
      }
      params.add(new BasicNameValuePair("captionIds", StringUtils.join(captionIds, ",")));
    }
    HttpPost post = new HttpPost();
    HttpResponse response = null;
    try {
      post.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));
      response = getResponse(post);
      if (response != null) {
        logger.info("Publishing {} to youtube", trackId);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to publish track " + trackId + " from mediapackage "
              + mediaPackage + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to publish track " + trackId + " from mediapackage "
            + mediaPackage + " using a remote youtube publication service");
  }

  @Override
  public Job retract(MediaPackage mediaPackage) throws PublicationException {
    List<BasicNameValuePair> params = new ArrayList<BasicNameValuePair>();
    params.add(new BasicNameValuePair("mediapackage", MediaPackageParser.getAsXml(mediaPackage)));
    HttpPost post = new HttpPost("/retract");
    HttpResponse response = null;
    try {
      post.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));
      response = getResponse(post);
      if (response != null) {
        logger.info("Retracting {} from youtube", mediaPackage);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to retract mediapackage " + mediaPackage
              + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to retract mediapackage " + mediaPackage
            + " using a remote youtube publication service");
  }

  @Override
  public Job createPlaylist(final String title, final String description, final String privacyStatus)
          throws PublicationException {
    List<BasicNameValuePair> params = new ArrayList<>();
    params.add(new BasicNameValuePair("title", title));
    if (description != null) {
      params.add(new BasicNameValuePair("description", description));
    }
    if (privacyStatus != null) {
      params.add(new BasicNameValuePair("privacyStatus", privacyStatus));
    }
    HttpPost post = new HttpPost("/playlists");
    HttpResponse response = null;
    try {
      post.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));
      response = getResponse(post);
      if (response != null) {
        logger.info("Creating YouTube playlist '{}'", title);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to create YouTube playlist '" + title
              + "' using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to create YouTube playlist '" + title
            + "' using a remote youtube publication service");
  }

  @Override
  public Job addPlaylistItem(final String playlistId, final String videoId) throws PublicationException {
    List<BasicNameValuePair> params = new ArrayList<>();
    params.add(new BasicNameValuePair("videoId", videoId));
    HttpPost post = new HttpPost("/playlists/" + playlistId + "/items");
    HttpResponse response = null;
    try {
      post.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));
      response = getResponse(post);
      if (response != null) {
        logger.info("Adding video {} to YouTube playlist {}", videoId, playlistId);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to add video " + videoId + " to YouTube playlist " + playlistId
              + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to add video " + videoId + " to YouTube playlist " + playlistId
            + " using a remote youtube publication service");
  }

  @Override
  public Job updatePlaylist(final String playlistId, final String title, final String description)
          throws PublicationException {
    List<BasicNameValuePair> params = new ArrayList<>();
    if (title != null) {
      params.add(new BasicNameValuePair("title", title));
    }
    if (description != null) {
      params.add(new BasicNameValuePair("description", description));
    }
    HttpPut put = new HttpPut("/playlists/" + playlistId);
    HttpResponse response = null;
    try {
      put.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));
      response = getResponse(put);
      if (response != null) {
        logger.info("Updating YouTube playlist {}", playlistId);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to update YouTube playlist " + playlistId
              + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to update YouTube playlist " + playlistId
            + " using a remote youtube publication service");
  }

  @Override
  public Job removePlaylistItem(final String playlistId, final String videoId) throws PublicationException {
    HttpDelete del = new HttpDelete("/playlists/" + playlistId + "/items/" + videoId);
    HttpResponse response = null;
    try {
      response = getResponse(del);
      if (response != null) {
        logger.info("Removing video {} from YouTube playlist {}", videoId, playlistId);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to remove video " + videoId + " from YouTube playlist " + playlistId
              + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to remove video " + videoId + " from YouTube playlist " + playlistId
            + " using a remote youtube publication service");
  }

  @Override
  public Job deletePlaylist(final String playlistId) throws PublicationException {
    HttpDelete del = new HttpDelete("/playlists/" + playlistId);
    HttpResponse response = null;
    try {
      response = getResponse(del);
      if (response != null) {
        logger.info("Deleting YouTube playlist {}", playlistId);
        return JobParser.parseJob(response.getEntity().getContent());
      }
    } catch (Exception e) {
      throw new PublicationException("Unable to delete YouTube playlist " + playlistId
              + " using a remote youtube publication service", e);
    } finally {
      closeConnection(response);
    }
    throw new PublicationException("Unable to delete YouTube playlist " + playlistId
            + " using a remote youtube publication service");
  }

  @Reference
  @Override
  public void setTrustedHttpClient(TrustedHttpClient trustedHttpClient) {
    super.setTrustedHttpClient(trustedHttpClient);
  }

  @Reference
  @Override
  public void setRemoteServiceManager(ServiceRegistry serviceRegistry) {
    super.setRemoteServiceManager(serviceRegistry);
  }

}
