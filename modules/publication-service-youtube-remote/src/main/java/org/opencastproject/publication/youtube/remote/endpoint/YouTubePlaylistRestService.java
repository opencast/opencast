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

package org.opencastproject.publication.youtube.remote.endpoint;

import static javax.servlet.http.HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
import static javax.servlet.http.HttpServletResponse.SC_NOT_FOUND;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static org.opencastproject.util.Jsons.obj;
import static org.opencastproject.util.Jsons.p;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobBarrier;
import org.opencastproject.publication.api.PublicationException;
import org.opencastproject.publication.api.YouTubePublicationService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.Jsons;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestParameter.Type;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;
import org.opencastproject.util.doc.rest.RestService;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.propertytypes.JaxrsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.ws.rs.DELETE;
import javax.ws.rs.FormParam;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

/**
 * REST endpoint for managing YouTube playlists, backed by {@link YouTubePublicationService}. The actual work may
 * run on a different node (via the job created by the injected service implementation); this endpoint waits for
 * that job to finish with a {@link JobBarrier} so that callers keep seeing a synchronous HTTP contract.
 */
@Path("/youtube/playlists")
@Component(
    immediate = true,
    service = YouTubePlaylistRestService.class,
    property = {
        "service.description=YouTube Playlist Management REST Endpoint",
        "opencast.service.type=org.opencastproject.publication.youtube.playlists",
        "opencast.service.path=/youtube/playlists",
        "opencast.service.jobproducer=false"
    }
)
@RestService(name = "youtubeplaylistservice",
    title = "YouTube Playlist Management Service",
    abstractText = "",
    notes = {
        "All paths above are relative to the REST endpoint base (something like http://your.server/youtube/playlists)",
        "A status code 500 means a general failure has occurred which is not recoverable and was "
            + "not anticipated. In other words, there is a bug! You should file an error report "
            + "with your server logs from the time when the error occurred: "
            + "<a href=\"https://github.com/opencast/opencast/issues\">Opencast Issue Tracker</a>"
    }
)
@JaxrsResource
public class YouTubePlaylistRestService {

  private static final Logger logger = LoggerFactory.getLogger(YouTubePlaylistRestService.class);

  /** How long to wait for a playlist job to complete before reporting failure and surfacing the job id. */
  private static final long JOB_WAIT_TIMEOUT_MILLIS = 30_000L;

  protected YouTubePublicationService service;

  protected ServiceRegistry serviceRegistry;

  /** The interval at which {@link #awaitJob(Job)} polls for job completion; settable so tests can make it instant. */
  private long jobBarrierPollingInterval = JobBarrier.DEFAULT_POLLING_INTERVAL;

  @POST
  @Path("/")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "createPlaylist",
      description = "Create a new YouTube playlist",
      returnDescription = "A JSON object with the id of the newly created playlist",
      restParameters = {
          @RestParameter(name = "title", isRequired = true, description = "The playlist title", type = Type.STRING),
          @RestParameter(name = "description", isRequired = false,
              description = "The playlist description", type = Type.STRING),
          @RestParameter(name = "privacyStatus", isRequired = false,
              description = "One of public, unlisted or private (defaults to unlisted)", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "A JSON object with the playlist id"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "The playlist could not be created")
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
    } catch (PublicationException e) {
      logger.warn("Error creating YouTube playlist '{}'", title, e);
      return jobCreationFailedResponse();
    }
    final JobOutcome outcome = awaitJob(job);
    if (outcome.failed) {
      return jobFailedResponse(outcome.jobId);
    }
    return jsonResponse(Status.OK, obj(p("playlistId", outcome.payload)));
  }

  @POST
  @Path("/{playlistId}/items")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "addPlaylistItem",
      description = "Add a video to a YouTube playlist. Idempotent: adding an already-present video is a no-op",
      returnDescription = "A JSON object describing the resulting playlist item",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING)
      },
      restParameters = {
          @RestParameter(name = "videoId", isRequired = true,
              description = "The YouTube video id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The video is present in the playlist"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The playlist or video does not exist"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "The video could not be added")
      }
  )
  public Response addPlaylistItem(
      @PathParam("playlistId") final String playlistId,
      @FormParam("videoId") final String videoId
  ) {
    final Job job;
    try {
      job = service.addPlaylistItem(playlistId, videoId);
    } catch (PublicationException e) {
      logger.warn("Error adding video '{}' to YouTube playlist '{}'", videoId, playlistId, e);
      return jobCreationFailedResponse();
    }
    final JobOutcome outcome = awaitJob(job);
    if (outcome.failed) {
      return jobFailedResponse(outcome.jobId);
    }
    if (outcome.payload == null) {
      return jsonResponse(Status.NOT_FOUND, obj(p("error", "playlist or video not found")));
    }
    final String[] parts = outcome.payload.split("\\|", 2);
    return jsonResponse(Status.OK,
        obj(p("ok", true), p("alreadyPresent", Boolean.parseBoolean(parts[0])), p("playlistItemId", parts[1])));
  }

  @PUT
  @Path("/{playlistId}")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "updatePlaylist",
      description = "Update the title and/or description of a YouTube playlist",
      returnDescription = "A JSON object confirming the update",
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
          @RestResponse(responseCode = SC_OK, description = "The playlist was updated"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The playlist does not exist"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "The playlist could not be updated")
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
    } catch (PublicationException e) {
      logger.warn("Error updating YouTube playlist '{}'", playlistId, e);
      return jobCreationFailedResponse();
    }
    final JobOutcome outcome = awaitJob(job);
    if (outcome.failed) {
      return jobFailedResponse(outcome.jobId);
    }
    if (outcome.payload == null) {
      return jsonResponse(Status.NOT_FOUND, obj(p("error", "playlist not found")));
    }
    return jsonResponse(Status.OK, obj(p("ok", true)));
  }

  @DELETE
  @Path("/{playlistId}/items/{videoId}")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "removePlaylistItem",
      description = "Remove a video from a YouTube playlist",
      returnDescription = "A JSON object indicating whether the video was removed",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING),
          @RestParameter(name = "videoId", isRequired = true,
              description = "The YouTube video id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "A JSON object indicating whether the video was present"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The playlist does not exist"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "The video could not be removed")
      }
  )
  public Response removePlaylistItem(
      @PathParam("playlistId") final String playlistId,
      @PathParam("videoId") final String videoId
  ) {
    final Job job;
    try {
      job = service.removePlaylistItem(playlistId, videoId);
    } catch (PublicationException e) {
      logger.warn("Error removing video '{}' from YouTube playlist '{}'", videoId, playlistId, e);
      return jobCreationFailedResponse();
    }
    final JobOutcome outcome = awaitJob(job);
    if (outcome.failed) {
      return jobFailedResponse(outcome.jobId);
    }
    if (outcome.payload == null) {
      return jsonResponse(Status.NOT_FOUND, obj(p("error", "playlist not found")));
    }
    return jsonResponse(Status.OK, obj(p("ok", true), p("removed", Boolean.parseBoolean(outcome.payload))));
  }

  @DELETE
  @Path("/{playlistId}")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "deletePlaylist",
      description = "Delete a YouTube playlist",
      returnDescription = "A JSON object confirming the deletion",
      pathParameters = {
          @RestParameter(name = "playlistId", isRequired = true,
              description = "The YouTube playlist id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The playlist was deleted"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The playlist does not exist"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "The playlist could not be deleted")
      }
  )
  public Response deletePlaylist(@PathParam("playlistId") final String playlistId) {
    final Job job;
    try {
      job = service.deletePlaylist(playlistId);
    } catch (PublicationException e) {
      logger.warn("Error deleting YouTube playlist '{}'", playlistId, e);
      return jobCreationFailedResponse();
    }
    final JobOutcome outcome = awaitJob(job);
    if (outcome.failed) {
      return jobFailedResponse(outcome.jobId);
    }
    if (outcome.payload == null) {
      return jsonResponse(Status.NOT_FOUND, obj(p("error", "playlist not found")));
    }
    return jsonResponse(Status.OK, obj(p("ok", true)));
  }

  @GET
  @Path("/jobs/{id}")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(name = "getPlaylistJob",
      description = "Check the status of a YouTube playlist management job",
      returnDescription = "A JSON object with the job id and its current status",
      pathParameters = {
          @RestParameter(name = "id", isRequired = true, description = "The job id", type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "A JSON object with the job id and status"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "No such job exists")
      }
  )
  public Response getPlaylistJob(@PathParam("id") final long id) {
    try {
      final Job job = serviceRegistry.getJob(id);
      return jsonResponse(Status.OK, obj(p("jobId", job.getId()), p("status", job.getStatus().toString())));
    } catch (NotFoundException e) {
      return jsonResponse(Status.NOT_FOUND, obj(p("error", "job not found")));
    } catch (Exception e) {
      logger.warn("Error retrieving status for YouTube playlist job {}", id, e);
      return jsonResponse(Status.INTERNAL_SERVER_ERROR, obj(p("error", "unable to retrieve job status")));
    }
  }

  /**
   * Waits for the given job to finish, mapping any timeout, cancellation or polling error onto a failed outcome
   * so the caller can report back the job id for later polling via {@link #getPlaylistJob(long)}.
   */
  private JobOutcome awaitJob(final Job job) {
    try {
      final JobBarrier.Result result =
          new JobBarrier(null, serviceRegistry, jobBarrierPollingInterval, job).waitForJobs(JOB_WAIT_TIMEOUT_MILLIS);
      if (!result.isSuccess()) {
        return JobOutcome.failed(job.getId());
      }
      return JobOutcome.succeeded(job.getPayload());
    } catch (Exception e) {
      logger.warn("Error waiting for YouTube playlist job {} to complete", job.getId(), e);
      return JobOutcome.failed(job.getId());
    }
  }

  private static Response jobCreationFailedResponse() {
    return jsonResponse(Status.INTERNAL_SERVER_ERROR, obj(p("error", "operation failed")));
  }

  private static Response jobFailedResponse(final long jobId) {
    return jsonResponse(Status.INTERNAL_SERVER_ERROR, obj(p("error", "operation failed"), p("jobId", jobId)));
  }

  private static Response jsonResponse(final Status status, final Jsons.Obj json) {
    return Response.status(status).entity(json.toJson()).type(MediaType.APPLICATION_JSON_TYPE).build();
  }

  @Reference
  protected void setService(final YouTubePublicationService service) {
    this.service = service;
  }

  @Reference
  protected void setServiceRegistry(final ServiceRegistry serviceRegistry) {
    this.serviceRegistry = serviceRegistry;
  }

  protected void setJobBarrierPollingInterval(final long interval) {
    this.jobBarrierPollingInterval = interval;
  }

  /** The outcome of waiting for a playlist job: either its payload, or that it failed/timed out. */
  private static final class JobOutcome {

    private final boolean failed;
    private final long jobId;
    private final String payload;

    private JobOutcome(final boolean failed, final long jobId, final String payload) {
      this.failed = failed;
      this.jobId = jobId;
      this.payload = payload;
    }

    private static JobOutcome succeeded(final String payload) {
      return new JobOutcome(false, -1, payload);
    }

    private static JobOutcome failed(final long jobId) {
      return new JobOutcome(true, jobId, null);
    }
  }

}
