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

package org.opencastproject.videogrid.remote;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobParser;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.serviceregistry.api.RemoteBase;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.videogrid.api.VideoGridSection;
import org.opencastproject.videogrid.api.VideoGridService;
import org.opencastproject.videogrid.api.VideoGridServiceException;

import com.google.gson.Gson;

import org.apache.commons.codec.EncoderException;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicNameValuePair;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Component(
    immediate = true,
    service = VideoGridService.class,
    property = {
        "service.description=Remote Video Grid Service"
    }
)
public class VideoGridServiceRemoteImpl extends RemoteBase implements VideoGridService {

  private static final Logger logger = LoggerFactory.getLogger(VideoGridServiceRemoteImpl.class);

  private static final Gson gson = new Gson();

  /** Creates a new videogrid service instance. */
  public VideoGridServiceRemoteImpl() {
    super(JOB_TYPE);
  }

  @Override
  public Job createPartialTrack(VideoGridSection section, Track... tracks)
          throws VideoGridServiceException, EncoderException {

    // fail early on invalid input
    section.validate();

    // serialize arguments and metadata
    String sectionJson = gson.toJson(section);

    // Build form parameters
    List<NameValuePair> params = new ArrayList<>();
    try {
      params.add(new BasicNameValuePair("section", sectionJson));
      params.add(
              new BasicNameValuePair("sourceTracks", MediaPackageElementParser.getArrayAsXml(Arrays.asList(tracks))));
    } catch (Exception e) {
      throw new EncoderException(e);
    }

    logger.info("Video-gridding {}", sectionJson);
    ClassicHttpResponse response = null;
    try {
      HttpPost post = new HttpPost("/videogrid");
      post.setEntity(new UrlEncodedFormEntity(params, StandardCharsets.UTF_8));
      response = getResponse(post);
      if (response == null) {
        throw new VideoGridServiceException("No response from service");
      }
      Job receipt = JobParser.parseJob(response.getEntity().getContent());
      logger.info("Completed video-gridding {}", sectionJson);
      return receipt;
    } catch (IOException e) {
      throw new VideoGridServiceException("Failed building service request", e);
    } finally {
      closeConnection(response);
    }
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
