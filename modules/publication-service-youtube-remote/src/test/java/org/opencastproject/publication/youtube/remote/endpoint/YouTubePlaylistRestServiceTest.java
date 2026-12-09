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

import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.publication.api.PublicationException;
import org.opencastproject.publication.api.YouTubePublicationService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.NotFoundException;

import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.ws.rs.core.Response;

/**
 * Tests for the YouTube playlist REST endpoint exposed by the remote service. {@link YouTubePublicationService} and
 * {@link ServiceRegistry} are mocked, with the job barrier polling interval set to zero so tests run instantly.
 */
public class YouTubePlaylistRestServiceTest {

  private YouTubePlaylistRestService restService;
  private YouTubePublicationService service;
  private ServiceRegistry serviceRegistry;

  @BeforeEach
  public void before() {
    service = createMock(YouTubePublicationService.class);
    serviceRegistry = createMock(ServiceRegistry.class);
    restService = new YouTubePlaylistRestService();
    restService.setService(service);
    restService.setServiceRegistry(serviceRegistry);
    restService.setJobBarrierPollingInterval(0);
  }

  private static Job finishedJob(final long id, final String payload) {
    final JobImpl job = new JobImpl(id);
    job.setStatus(Job.Status.FINISHED);
    job.setPayload(payload);
    return job;
  }

  private static Job failedJob(final long id) {
    final JobImpl job = new JobImpl(id);
    job.setStatus(Job.Status.FAILED);
    return job;
  }

  @Test
  public void testCreatePlaylistSucceeds() throws Exception {
    final Job job = finishedJob(1L, "PL123");
    expect(service.createPlaylist("title", "description", "public")).andReturn(job);
    expect(serviceRegistry.getJob(1L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.createPlaylist("title", "description", "public");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("PL123", jsonEntity(response).get("playlistId"));
  }

  @Test
  public void testCreatePlaylistReportsFailedJob() throws Exception {
    final Job job = failedJob(2L);
    expect(service.createPlaylist("title", null, null)).andReturn(job);
    expect(serviceRegistry.getJob(2L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.createPlaylist("title", null, null);

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
    assertEquals(2L, ((Number) jsonEntity(response).get("jobId")).longValue());
  }

  @Test
  public void testCreatePlaylistMapsPublicationExceptionToServerError() throws Exception {
    expect(service.createPlaylist("title", null, null)).andThrow(new PublicationException("boom"));
    replay(service, serviceRegistry);

    final Response response = restService.createPlaylist("title", null, null);

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddPlaylistItemReturnsExistingItem() throws Exception {
    final Job job = finishedJob(3L, "true|PI1");
    expect(service.addPlaylistItem("PL1", "V1")).andReturn(job);
    expect(serviceRegistry.getJob(3L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.addPlaylistItem("PL1", "V1");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    final JSONObject json = jsonEntity(response);
    assertTrue((Boolean) json.get("alreadyPresent"));
    assertEquals("PI1", json.get("playlistItemId"));
  }

  @Test
  public void testAddPlaylistItemMapsNotFound() throws Exception {
    final Job job = finishedJob(4L, null);
    expect(service.addPlaylistItem("PL1", "V2")).andReturn(job);
    expect(serviceRegistry.getJob(4L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.addPlaylistItem("PL1", "V2");

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  @Test
  public void testUpdatePlaylistSucceeds() throws Exception {
    final Job job = finishedJob(5L, "true");
    expect(service.updatePlaylist("PL1", "title", null)).andReturn(job);
    expect(serviceRegistry.getJob(5L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.updatePlaylist("PL1", "title", null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertTrue((Boolean) jsonEntity(response).get("ok"));
  }

  @Test
  public void testUpdatePlaylistMapsNotFound() throws Exception {
    final Job job = finishedJob(6L, null);
    expect(service.updatePlaylist("PL1", null, null)).andReturn(job);
    expect(serviceRegistry.getJob(6L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.updatePlaylist("PL1", null, null);

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  @Test
  public void testRemovePlaylistItemReportsNotRemoved() throws Exception {
    final Job job = finishedJob(7L, "false");
    expect(service.removePlaylistItem("PL1", "V3")).andReturn(job);
    expect(serviceRegistry.getJob(7L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.removePlaylistItem("PL1", "V3");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertFalse((Boolean) jsonEntity(response).get("removed"));
  }

  @Test
  public void testRemovePlaylistItemMapsNotFound() throws Exception {
    final Job job = finishedJob(12L, null);
    expect(service.removePlaylistItem("PL1", "V4")).andReturn(job);
    expect(serviceRegistry.getJob(12L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.removePlaylistItem("PL1", "V4");

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  @Test
  public void testDeletePlaylistSucceeds() throws Exception {
    final Job job = finishedJob(8L, "true");
    expect(service.deletePlaylist("PL1")).andReturn(job);
    expect(serviceRegistry.getJob(8L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.deletePlaylist("PL1");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertTrue((Boolean) jsonEntity(response).get("ok"));
  }

  @Test
  public void testDeletePlaylistMapsNotFound() throws Exception {
    final Job job = finishedJob(9L, null);
    expect(service.deletePlaylist("PL1")).andReturn(job);
    expect(serviceRegistry.getJob(9L)).andReturn(job).anyTimes();
    replay(service, serviceRegistry);

    final Response response = restService.deletePlaylist("PL1");

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  @Test
  public void testGetPlaylistJobReturnsStatus() throws Exception {
    final Job job = finishedJob(10L, "PL123");
    expect(serviceRegistry.getJob(10L)).andReturn(job);
    replay(service, serviceRegistry);

    final Response response = restService.getPlaylistJob(10L);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("FINISHED", jsonEntity(response).get("status"));
  }

  @Test
  public void testGetPlaylistJobReturnsNotFound() throws Exception {
    expect(serviceRegistry.getJob(11L)).andThrow(new NotFoundException("no such job"));
    replay(service, serviceRegistry);

    final Response response = restService.getPlaylistJob(11L);

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  private static JSONObject jsonEntity(final Response response) throws Exception {
    return (JSONObject) new JSONParser().parse((String) response.getEntity());
  }

}
