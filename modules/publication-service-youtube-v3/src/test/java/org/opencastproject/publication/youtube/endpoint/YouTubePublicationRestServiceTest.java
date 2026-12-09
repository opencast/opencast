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

import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.publication.api.PublicationException;
import org.opencastproject.publication.api.YouTubePublicationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.ws.rs.core.Response;

/**
 * Tests for the YouTube playlist REST endpoints. These endpoints are pure dispatch: they forward to
 * {@link YouTubePublicationService} and turn the resulting {@link Job} (or a thrown {@link PublicationException})
 * into an HTTP response, so the underlying service is mocked here.
 */
public class YouTubePublicationRestServiceTest {

  private YouTubePublicationRestService restService;
  private YouTubePublicationService service;

  @BeforeEach
  public void before() {
    service = createMock(YouTubePublicationService.class);
    restService = new YouTubePublicationRestService();
    restService.setService(service);
  }

  @Test
  public void testCreatePlaylistReturnsJob() throws Exception {
    final Job job = new JobImpl(1L);
    expect(service.createPlaylist("title", "description", "public")).andReturn(job);
    replay(service);

    final Response response = restService.createPlaylist("title", "description", "public");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testCreatePlaylistMapsFailureToServerError() throws Exception {
    expect(service.createPlaylist("title", null, null)).andThrow(new PublicationException("boom"));
    replay(service);

    final Response response = restService.createPlaylist("title", null, null);

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddPlaylistItemReturnsJob() throws Exception {
    final Job job = new JobImpl(2L);
    expect(service.addPlaylistItem("PL1", "V1")).andReturn(job);
    replay(service);

    final Response response = restService.addPlaylistItem("PL1", "V1");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddPlaylistItemMapsFailureToServerError() throws Exception {
    expect(service.addPlaylistItem("PL1", "V1")).andThrow(new PublicationException("boom"));
    replay(service);

    final Response response = restService.addPlaylistItem("PL1", "V1");

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void testUpdatePlaylistReturnsJob() throws Exception {
    final Job job = new JobImpl(3L);
    expect(service.updatePlaylist("PL1", "title", "description")).andReturn(job);
    replay(service);

    final Response response = restService.updatePlaylist("PL1", "title", "description");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testUpdatePlaylistMapsFailureToServerError() throws Exception {
    expect(service.updatePlaylist("PL1", null, null)).andThrow(new PublicationException("boom"));
    replay(service);

    final Response response = restService.updatePlaylist("PL1", null, null);

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void testRemovePlaylistItemReturnsJob() throws Exception {
    final Job job = new JobImpl(4L);
    expect(service.removePlaylistItem("PL1", "V1")).andReturn(job);
    replay(service);

    final Response response = restService.removePlaylistItem("PL1", "V1");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testRemovePlaylistItemMapsFailureToServerError() throws Exception {
    expect(service.removePlaylistItem("PL1", "V1")).andThrow(new PublicationException("boom"));
    replay(service);

    final Response response = restService.removePlaylistItem("PL1", "V1");

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void testDeletePlaylistReturnsJob() throws Exception {
    final Job job = new JobImpl(5L);
    expect(service.deletePlaylist("PL1")).andReturn(job);
    replay(service);

    final Response response = restService.deletePlaylist("PL1");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testDeletePlaylistMapsFailureToServerError() throws Exception {
    expect(service.deletePlaylist("PL1")).andThrow(new PublicationException("boom"));
    replay(service);

    final Response response = restService.deletePlaylist("PL1");

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

}
