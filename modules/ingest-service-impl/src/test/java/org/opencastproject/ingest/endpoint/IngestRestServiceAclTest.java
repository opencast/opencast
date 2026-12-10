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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.authorization.xacml.XACMLUtils;
import org.opencastproject.ingest.api.IngestService;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.identifier.IdImpl;
import org.opencastproject.metadata.dublincore.DublinCoreCatalogService;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.security.api.AccessControlEntry;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AccessControlParser;
import org.opencastproject.workflow.api.WorkflowInstance;

import org.apache.commons.io.IOUtils;
import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

/**
 * Tests the handling of the acl field of the multipart ingest endpoint.
 */
public class IngestRestServiceAclTest {

  private static final String BOUNDARY = "acl-test-boundary";

  private static final AccessControlList READ_ACL = new AccessControlList(
      new AccessControlEntry("ROLE_X", "read", true));

  private IngestRestService restService;

  /** Content of all attachments added with the episode XACML flavor */
  private List<String> episodeXacmls;

  private boolean ingested;

  @BeforeEach
  public void setUp() throws Exception {
    episodeXacmls = new ArrayList<>();
    ingested = false;

    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
        .andAnswer(() -> MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew()).anyTimes();
    EasyMock.expect(ingestService.addAttachment(EasyMock.anyObject(InputStream.class), EasyMock.anyString(),
        EasyMock.anyObject(MediaPackageElementFlavor.class), EasyMock.anyObject(MediaPackage.class)))
        .andAnswer(() -> {
          if (MediaPackageElements.XACML_POLICY_EPISODE.equals(EasyMock.getCurrentArgument(2))) {
            InputStream in = EasyMock.getCurrentArgument(0);
            episodeXacmls.add(IOUtils.toString(in, StandardCharsets.UTF_8));
          }
          return EasyMock.getCurrentArgument(3);
        }).anyTimes();
    EasyMock.expect(ingestService.addTrack(EasyMock.anyObject(URI.class),
        EasyMock.anyObject(MediaPackageElementFlavor.class), EasyMock.anyObject(String[].class),
        EasyMock.anyObject(MediaPackage.class))).andAnswer(() -> EasyMock.getCurrentArgument(3)).anyTimes();
    EasyMock.expect(ingestService.ingestWithIdentifier(EasyMock.anyObject(MediaPackage.class), EasyMock.anyObject(),
        EasyMock.anyObject(), EasyMock.<Map<String, String>> anyObject())).andAnswer(() -> {
          ingested = true;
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
  public void testValidAclIsStoredAsXacml() throws Exception {
    String[] acls = {
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read\",\"allow\":true}]}}",
        AccessControlParser.toXml(READ_ACL),
    };
    for (String acl : acls) {
      setUp();
      Response response = ingest("acl", acl);
      assertEquals(Status.OK.getStatusCode(), response.getStatus(), acl + ": " + response.getEntity());
      assertTrue(ingested);
      assertEquals(1, episodeXacmls.size());
      AccessControlList stored = XACMLUtils.parseXacml(
          new ByteArrayInputStream(episodeXacmls.get(0).getBytes(StandardCharsets.UTF_8)));
      assertEquals(READ_ACL, stored, acl);
    }
  }

  @Test
  public void testXacmlRefersToFinalMediaPackageIdentifier() throws Exception {
    // The identifier is set after the ACL, the policy must still refer to it
    Response response = ingest("acl", AccessControlParser.toJson(READ_ACL), "identifier", "acl-test-id");
    assertEquals(Status.OK.getStatusCode(), response.getStatus(), String.valueOf(response.getEntity()));
    assertEquals(1, episodeXacmls.size());
    assertEquals(xacml("acl-test-id", READ_ACL), episodeXacmls.get(0));
  }

  @Test
  public void testExplicitlyEmptyAclIsStored() throws Exception {
    Response response = ingest("acl", "{\"acl\":{\"ace\":[]}}");
    assertEquals(Status.OK.getStatusCode(), response.getStatus(), String.valueOf(response.getEntity()));
    assertEquals(1, episodeXacmls.size());
    assertTrue(XACMLUtils.parseXacml(new ByteArrayInputStream(episodeXacmls.get(0).getBytes(StandardCharsets.UTF_8)))
        .getEntries().isEmpty());
  }

  @Test
  public void testInvalidAclIsRejected() throws Exception {
    String[] acls = {
        "[{\"allow\":true,\"action\":\"read\",\"role\":\"ROLE_X\"}]",
        "hello",
        "{}",
        "{\"acl\":\"x\"}",
        "{\"acl\":{\"ace\":[]},\"other\":\"foo\"}",
        "<foo/>",
        "{\"acl\":{\"ace\":[{\"role\":\" ROLE_X \",\"action\":\"read\"}]}}",
        "   ",
        // XACML is not accepted, not even in the form Opencast creates it
        "<Policy xmlns=\"urn:oasis:names:tc:xacml:2.0:policy:schema:os\"><Rule/></Policy>",
        xacml("some-id", READ_ACL),
    };
    for (String acl : acls) {
      setUp();
      Response response = ingest("acl", acl);
      assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus(), acl);
      assertEquals(MediaType.TEXT_PLAIN_TYPE, response.getMediaType());
      assertTrue(response.getEntity().toString().startsWith("Could not parse ACL"), response.getEntity().toString());
      assertTrue(episodeXacmls.isEmpty());
      assertFalse(ingested);
    }
  }

  @Test
  public void testMultipleAclsAreRejected() throws Exception {
    String acl = AccessControlParser.toJson(READ_ACL);
    Response response = ingest("acl", acl, "acl", acl);
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertTrue(episodeXacmls.isEmpty());
    assertFalse(ingested);
  }

  @Test
  public void testEmptyAclFieldIsIgnored() throws Exception {
    Response response = ingest("acl", "");
    assertEquals(Status.OK.getStatusCode(), response.getStatus(), String.valueOf(response.getEntity()));
    assertTrue(ingested);
    assertTrue(episodeXacmls.isEmpty());
  }

  private static String xacml(String mediaPackageId, AccessControlList acl) throws Exception {
    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder()
        .createNew(new IdImpl(mediaPackageId));
    return XACMLUtils.getXacml(mp, acl);
  }

  /**
   * Sends a multipart ingest request with media, a title and the given additional fields (name, value, name, ...).
   */
  private Response ingest(String... fields) throws Exception {
    List<String> all = new ArrayList<>(List.of("flavor", "presenter/source", "mediaUri", "http://example.com/a.mp4",
        "title", "Test"));
    all.addAll(List.of(fields));
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    for (int i = 0; i < all.size(); i += 2) {
      body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + all.get(i) + "\"\r\n\r\n"
          + all.get(i + 1) + "\r\n").getBytes(StandardCharsets.UTF_8));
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
