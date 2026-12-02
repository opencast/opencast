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

package org.opencastproject.publication.youtube.endpoint;

import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static org.opencastproject.util.RestUtil.R.badRequest;
import static org.opencastproject.util.RestUtil.R.serverError;

import org.opencastproject.job.api.JaxbJob;
import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobProducer;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageParser;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.publication.api.YouTubePublicationService;
import org.opencastproject.rest.AbstractJobProducerEndpoint;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestParameter.Type;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;
import org.opencastproject.util.doc.rest.RestService;

import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.propertytypes.JaxrsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import javax.ws.rs.DELETE;
import javax.ws.rs.FormParam;
import javax.ws.rs.POST;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

/**
 * Rest endpoint for publishing media to youtube.
 */
@Path("/youtube")
@RestService(name = "youtubepublicationservice",
    title = "YouTube Publication Service",
    abstractText = "",
    notes = {
        "All paths above are relative to the REST endpoint base (something like http://your.server/files)",
        "If the service is down or not working it will return a status 503, this means the the underlying service is "
            + "not working and is either restarting or has failed",
        "A status code 500 means a general failure has occurred which is not recoverable and was "
            + "not anticipated. In other words, there is a bug! You should file an error report "
            + "with your server logs from the time when the error occurred: "
            + "<a href=\"https://github.com/opencast/opencast/issues\">Opencast Issue Tracker</a>"
    }
)
@Component(
    immediate = true,
    service = YouTubePublicationRestService.class,
    property = {
        "service.description=YouTube Publication REST Endpoint",
        "opencast.service.type=org.opencastproject.publication.youtube",
        "opencast.service.path=/youtube",
        "opencast.service.jobproducer=true"
    }
)
@JaxrsResource
public class YouTubePublicationRestService extends AbstractJobProducerEndpoint {

  private final Logger logger = LoggerFactory.getLogger(YouTubePublicationRestService.class);

  protected YouTubePublicationService service;

  protected ServiceRegistry serviceRegistry = null;

  @POST
  @Path("/")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "publish",
      description = "Publish a media package element to youtube publication channel",
      returnDescription = "The job that can be used to track the publication",
      restParameters = {
          @RestParameter(
              name = "mediapackage",
              isRequired = true,
              description = "The mediapackage",
              type = Type.TEXT
          ),
          @RestParameter(
              name = "elementId",
              isRequired = true,
              description = "The element to publish",
              type = Type.STRING
          ),
          @RestParameter(
              name = "thumbnailId",
              isRequired = false,
              description = "The optional thumbnail to publish",
              type = Type.STRING
          ),
          @RestParameter(
              name = "captionIds",
              isRequired = false,
              description = "The captions to publish",
              type = Type.STRING
          )
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the publication job"),
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "elementId does not reference a track")
      }
  )
  public Response publish(
      @FormParam("mediapackage") final String mediaPackageXml,
      @FormParam("elementId") final String elementId,
      @FormParam("thumbnailId") final String thumbnailId,
      @FormParam("captionIds") final String captionIds
  ) {
    final Job job;
    try {
      final MediaPackage mediapackage = MediaPackageParser.getFromXml(mediaPackageXml);
      final Track track = mediapackage.getTrack(elementId);
      final Attachment thumbnail = (Attachment) mediapackage.getElementById(thumbnailId);
      if (track != null) {
        final List<Track> captions = new ArrayList<>();
        if (StringUtils.isNotBlank(captionIds)) {
          for (String captionId : StringUtils.split(captionIds, ",")) {
            final Track caption = mediapackage.getTrack(captionId.trim());
            if (caption != null) {
              captions.add(caption);
            }
          }
        }
        job = service.publish(mediapackage, track, thumbnail, captions);
      } else {
        return badRequest();
      }
    } catch (Exception e) {
      logger.warn("Error publishing element '{}' to YouTube", elementId, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  @POST
  @Path("/retract")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(
      name = "retract",
      description = "Retract a media package from the youtube publication channel",
      returnDescription = "The job that can be used to track the retraction",
      restParameters = {
          @RestParameter(name = "mediapackage", isRequired = true, description = "The mediapackage", type = Type.TEXT)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the retraction job")
      }
  )
  public Response retract(@FormParam("mediapackage") final String mediaPackageXml) {
    final Job job;
    try {
      final MediaPackage mediapackage = MediaPackageParser.getFromXml(mediaPackageXml);
      job = service.retract(mediapackage);
    } catch (Exception e) {
      logger.warn("Unable to retract mediapackage '{}' from YouTube", mediaPackageXml, e);
      return Response.serverError().status(Status.INTERNAL_SERVER_ERROR).build();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.rest.AbstractJobProducerEndpoint#getService()
   */
  @Override
  public JobProducer getService() {
    return (service instanceof JobProducer) ? (JobProducer) service : null;
  }

  /**
   * Callback from the OSGi declarative services to set the service registry
   *
   * @param serviceRegistry
   *          the service registry
   */
  @Reference
  protected void setServiceRegistry(final ServiceRegistry serviceRegistry) {
    this.serviceRegistry = serviceRegistry;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.rest.AbstractJobProducerEndpoint#getServiceRegistry()
   */
  @Override
  public ServiceRegistry getServiceRegistry() {
    return serviceRegistry;
  }

  /**
   * Callback from OSGi to set a reference to the youtube publication service.
   *
   * @param service
   *          the service to set
   */
  @Reference
  protected void setService(final YouTubePublicationService service) {
    this.service = service;
  }

  @POST
  @Path("/playlists")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "createPlaylist",
      description = "Create a new YouTube playlist",
      returnDescription = "The job that can be used to track the playlist creation",
      restParameters = {
          @RestParameter(name = "title", isRequired = true, description = "The playlist title", type = Type.STRING),
          @RestParameter(name = "description", isRequired = false,
              description = "The playlist description", type = Type.STRING),
          @RestParameter(name = "privacyStatus", isRequired = false,
              description = "One of public, unlisted or private", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the playlist creation job")
      }
  )
  public Response createPlaylist(
      @FormParam("title") final String title,
      @FormParam("description") final String description,
      @FormParam("privacyStatus") final String privacyStatus
  ) {
    final Job job;
    try {
      job = service.createPlaylist(title, description, privacyStatus);
    } catch (Exception e) {
      logger.warn("Error creating YouTube playlist '{}'", title, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  @POST
  @Path("/playlists/{playlistId}/items")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "addPlaylistItem",
      description = "Add a video to a YouTube playlist",
      returnDescription = "The job that can be used to track adding the video to the playlist",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING)
      },
      restParameters = {
          @RestParameter(name = "videoId", isRequired = true,
              description = "The YouTube video id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the job")
      }
  )
  public Response addPlaylistItem(
      @PathParam("playlistId") final String playlistId,
      @FormParam("videoId") final String videoId
  ) {
    final Job job;
    try {
      job = service.addPlaylistItem(playlistId, videoId);
    } catch (Exception e) {
      logger.warn("Error adding video '{}' to YouTube playlist '{}'", videoId, playlistId, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  @PUT
  @Path("/playlists/{playlistId}")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "updatePlaylist",
      description = "Update the title and/or description of a YouTube playlist",
      returnDescription = "The job that can be used to track the playlist update",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING)
      },
      restParameters = {
          @RestParameter(name = "title", isRequired = false, description = "The new title", type = Type.STRING),
          @RestParameter(name = "description", isRequired = false,
              description = "The new description", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the job")
      }
  )
  public Response updatePlaylist(
      @PathParam("playlistId") final String playlistId,
      @FormParam("title") final String title,
      @FormParam("description") final String description
  ) {
    final Job job;
    try {
      job = service.updatePlaylist(playlistId, title, description);
    } catch (Exception e) {
      logger.warn("Error updating YouTube playlist '{}'", playlistId, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  @DELETE
  @Path("/playlists/{playlistId}/items/{videoId}")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "removePlaylistItem",
      description = "Remove a video from a YouTube playlist",
      returnDescription = "The job that can be used to track removing the video from the playlist",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING),
          @RestParameter(name = "videoId", isRequired = true,
              description = "The YouTube video id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the job")
      }
  )
  public Response removePlaylistItem(
      @PathParam("playlistId") final String playlistId,
      @PathParam("videoId") final String videoId
  ) {
    final Job job;
    try {
      job = service.removePlaylistItem(playlistId, videoId);
    } catch (Exception e) {
      logger.warn("Error removing video '{}' from YouTube playlist '{}'", videoId, playlistId, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

  @DELETE
  @Path("/playlists/{playlistId}")
  @Produces(MediaType.TEXT_XML)
  @RestQuery(name = "deletePlaylist",
      description = "Delete a YouTube playlist",
      returnDescription = "The job that can be used to track the playlist deletion",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "An XML representation of the job")
      }
  )
  public Response deletePlaylist(@PathParam("playlistId") final String playlistId) {
    final Job job;
    try {
      job = service.deletePlaylist(playlistId);
    } catch (Exception e) {
      logger.warn("Error deleting YouTube playlist '{}'", playlistId, e);
      return serverError();
    }
    return Response.ok(new JaxbJob(job)).build();
  }

}
