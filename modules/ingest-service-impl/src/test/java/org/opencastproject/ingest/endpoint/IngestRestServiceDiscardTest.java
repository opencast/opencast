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

package org.opencastproject.ingest.endpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.ingest.api.IngestException;
import org.opencastproject.ingest.api.IngestService;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.metadata.dublincore.DublinCoreCatalogService;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.workflow.api.WorkflowInstance;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

/**
 * Tests that the multipart ingest endpoint discards everything it stored if it rejects the request.
 */
public class IngestRestServiceDiscardTest {

  private static final String BOUNDARY = "discard-test-boundary";

  private IngestRestService restService;

  /** Elements stored by the mocked ingest service, as "media package id/element id" */
  private List<String> stored;

  /** Elements discarded by the mocked ingest service, as "media package id/element id" */
  private List<String> discarded;

  /** Number of calls to discard a media package */
  private int discardCalls;

  private boolean failIngest;

  @BeforeEach
  public void setUp() throws Exception {
    stored = new ArrayList<>();
    discarded = new ArrayList<>();
    discardCalls = 0;
    failIngest = false;

    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
        .andAnswer(() -> MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew()).anyTimes();
    // Store tracks like the working file repository does: below the current media package identifier
    EasyMock.expect(ingestService.addTrack(EasyMock.anyObject(URI.class),
        EasyMock.anyObject(MediaPackageElementFlavor.class), EasyMock.anyObject(String[].class),
        EasyMock.anyObject(MediaPackage.class))).andAnswer(() -> {
          MediaPackage mp = EasyMock.getCurrentArgument(3);
          String elementId = UUID.randomUUID().toString();
          URI uri = URI.create(
              "http://localhost/files/mediapackage/" + mp.getIdentifier() + "/" + elementId + "/a.mp4");
          MediaPackageElement track = MediaPackageElementBuilderFactory.newInstance().newElementBuilder()
              .elementFromURI(uri, MediaPackageElement.Type.Track, EasyMock.getCurrentArgument(1));
          track.setIdentifier(elementId);
          mp.add(track);
          stored.add(mp.getIdentifier() + "/" + elementId);
          return mp;
        }).anyTimes();
    ingestService.discardMediaPackage(EasyMock.anyObject(MediaPackage.class));
    EasyMock.expectLastCall().andAnswer(() -> {
      MediaPackage mp = EasyMock.getCurrentArgument(0);
      discardCalls++;
      discarded.addAll(Arrays.stream(mp.getElements())
          .map(element -> mp.getIdentifier() + "/" + element.getIdentifier())
          .collect(Collectors.toList()));
      return null;
    }).anyTimes();
    EasyMock.expect(ingestService.ingest(EasyMock.anyObject(MediaPackage.class), EasyMock.anyString(),
        EasyMock.<Map<String, String>> anyObject())).andAnswer(() -> {
          if (failIngest) {
            throw new IngestException("Ingest failed");
          }
          return new WorkflowInstance();
        }).anyTimes();
    EasyMock.replay(ingestService);

    DublinCoreCatalogService dublinCoreService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dublinCoreService.newInstance())
        .andAnswer(() -> DublinCores.mkOpencastEpisode().getCatalog()).anyTimes();
    EasyMock.replay(dublinCoreService);

    restService = new IngestRestService();
    restService.setIngestService(ingestService);
    restService.setDublinCoreService(dublinCoreService);
    restService.activate(null);
  }

  @Test
  public void testSuccessfulIngestDiscardsNothing() throws Exception {
    Response response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4", "title", "Test");
    assertEquals(Status.OK.getStatusCode(), response.getStatus());
    assertEquals(1, stored.size());
    assertTrue(discarded.isEmpty());
  }

  @Test
  public void testRejectedRequestDiscardsStoredElements() throws Exception {
    // Rejected within the loop over the form fields
    Response response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4",
        "created", "not a date");
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals(1, stored.size());
    assertEquals(sorted(stored), sorted(discarded));

    // Rejected after the loop
    setUp();
    response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4",
        "flavor", "presentation/source", "mediaUri", "http://example.com/b.mp4");
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals(2, stored.size());
    assertEquals(sorted(stored), sorted(discarded));
  }

  @Test
  public void testChangedIdentifierDiscardsUnderOriginalIdentifier() throws Exception {
    // The first track is stored below the generated identifier, the second one below the new one
    Response response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4",
        "identifier", "discard-test", "flavor", "presentation/source", "mediaUri", "http://example.com/b.mp4",
        "created", "not a date");
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals(2, stored.size());
    assertTrue(stored.get(1).startsWith("discard-test/"));
    assertEquals(sorted(stored), sorted(discarded));
  }

  @Test
  public void testIdentifierChangedTwiceDiscardsUnderEachIdentifier() throws Exception {
    // Tracks end up below the generated identifier and below B. Nothing is stored below the final identifier C.
    Response response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4",
        "identifier", "discard-test-b", "flavor", "presentation/source", "mediaUri", "http://example.com/b.mp4",
        "identifier", "discard-test-c", "created", "not a date");
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals(2, stored.size());
    assertTrue(stored.get(1).startsWith("discard-test-b/"));
    assertEquals(sorted(stored), sorted(discarded));
    assertEquals(2, discardCalls);
  }

  @Test
  public void testNothingStoredDiscardsNothing() throws Exception {
    Response response = ingest("title", "Test");
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertTrue(stored.isEmpty());
    assertEquals(0, discardCalls);
  }

  @Test
  public void testFailedIngestDiscardsNothing() throws Exception {
    // Once the media package is handed over, the files belong to the ingest
    failIngest = true;
    Response response = ingest("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4", "title", "Test");
    assertEquals(Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
    assertTrue(discarded.isEmpty());
  }

  private static List<String> sorted(List<String> list) {
    return list.stream().sorted().collect(Collectors.toList());
  }

  /**
   * Sends a multipart ingest request with the given form fields (name, value, name, ...).
   */
  private Response ingest(String... fields) throws Exception {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    for (int i = 0; i < fields.length; i += 2) {
      body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + fields[i] + "\"\r\n\r\n"
          + fields[i + 1] + "\r\n").getBytes(StandardCharsets.UTF_8));
    }
    body.write(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
    byte[] bytes = body.toByteArray();
    ByteArrayInputStream in = new ByteArrayInputStream(bytes);

    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getMethod()).andReturn("POST").anyTimes();
    EasyMock.expect(request.getContentType()).andReturn("multipart/form-data; boundary=" + BOUNDARY).anyTimes();
    EasyMock.expect(request.getCharacterEncoding()).andReturn("UTF-8").anyTimes();
    EasyMock.expect(request.getContentLength()).andReturn(bytes.length).anyTimes();
    EasyMock.expect(request.getHeader("Content-Length")).andReturn(Integer.toString(bytes.length)).anyTimes();
    EasyMock.expect(request.getInputStream()).andReturn(new ServletInputStream() {
      @Override
      public int read() {
        return in.read();
      }

      @Override
      public int read(byte[] b, int off, int len) {
        return in.read(b, off, len);
      }

      @Override
      public boolean isFinished() {
        return in.available() == 0;
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void setReadListener(ReadListener readListener) {
      }
    }).anyTimes();
    EasyMock.replay(request);
    return restService.addMediaPackage(request, "fast");
  }
}
