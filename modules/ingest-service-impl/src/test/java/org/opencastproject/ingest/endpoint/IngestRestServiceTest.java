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

import org.opencastproject.ingest.api.IngestService;
import org.opencastproject.ingest.api.MediaFetchException;
import org.opencastproject.ingest.impl.IngestServiceImpl;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.MediaPackageParser;
import org.opencastproject.mediapackage.identifier.IdImpl;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.workflow.api.WorkflowInstance;

import org.apache.commons.fileupload.MockHttpServletRequest;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.ComponentContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.core.MultivaluedHashMap;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

public class IngestRestServiceTest {

  private static final Logger logger = LoggerFactory.getLogger(IngestRestServiceTest.class);
  protected IngestRestService restService;
  private File testDir = null;
  private LimitVerifier limitVerifier;

  @BeforeEach
  public void setUp() throws Exception {
    testDir = new File("./target", "ingest-rest-service-test");
    if (testDir.exists()) {
      FileUtils.deleteQuietly(testDir);
      logger.info("Removing  " + testDir.getAbsolutePath());
    } else {
      logger.info("Didn't Delete " + testDir.getAbsolutePath());
    }
    testDir.mkdir();

    restService = new IngestRestService();

    // Create a mock ingest service
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.createMediaPackage("1a6f70ab-4262-4523-9f8e-babce22a1ea8"))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder()
                    .createNew(new IdImpl("1a6f70ab-4262-4523-9f8e-babce22a1ea8")));
    EasyMock.expect(ingestService.addAttachment((URI) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject())).andReturn(MediaPackageBuilderFactory.newInstance()
        .newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addCatalog((URI) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject())).andReturn(MediaPackageBuilderFactory.newInstance()
        .newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addTrack((URI) EasyMock.anyObject(), (MediaPackageElementFlavor) EasyMock.anyObject(),
                    (String[]) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addTrack((URI) EasyMock.anyObject(), (MediaPackageElementFlavor) EasyMock.anyObject(),
            (String[]) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addAttachment((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addAttachment((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (String[]) EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addCatalog((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addCatalog((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (String[]) EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addTrack((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addTrack((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (String[]) EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.addPartialTrack((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), EasyMock.anyLong(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.replay(ingestService);

    // Set the service, and activate the rest endpoint
    restService.setIngestService(ingestService);
    restService.activate(null);
  }

  @Test
  public void testNoIngestLimit() {
    setupAndTestLimit(null, -1, false);
  }

  @Test
  public void testIngestLimitOfNegativeOne() {
    setupAndTestLimit("-1", -1, false);
  }

  @Test
  public void testIngestLimitOfZero() {
    setupAndTestLimit("0", -1, false);
  }

  @Test
  public void testIngestLimitOfOne() {
    setupAndTestLimit("1", 1, true);
  }

  @Test
  public void testIngestLimitOfTen() {
    setupAndTestLimit("10", 10, true);
  }

  @Test
  public void testIngestLimitOfThousand() {
    setupAndTestLimit("1000", 1000, true);
  }

  @Test
  public void testInvalidLimitAddZippedMediaPackage() {
    setupAndTestLimit("This is not a number", -1, false);
  }

  public void setupAndTestLimit(String limit, int expectedLimit, boolean expectedEnabled) {
    restService = new IngestRestService();

    // Create a mock ingest service
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    ComponentContext cc = EasyMock.createNiceMock(ComponentContext.class);
    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(cc.getBundleContext()).andReturn(bc).anyTimes();
    EasyMock.replay(cc);
    EasyMock.expect(bc.getProperty(IngestRestService.DEFAULT_WORKFLOW_DEFINITION)).andReturn("full").anyTimes();
    if (StringUtils.trimToNull(limit) != null) {
      EasyMock.expect(bc.getProperty(IngestRestService.MAX_INGESTS_KEY)).andReturn(limit).anyTimes();
    }
    EasyMock.replay(bc);
    restService.setIngestService(ingestService);
    restService.activate(cc);
    Assertions.assertEquals(expectedLimit, restService.getIngestLimit());
    Assertions.assertEquals(expectedEnabled, restService.isIngestLimitEnabled());
  }

  @Test
  public void testLimitOfOneToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("1", 1, 1, 0);
  }

  @Test
  public void testLimitOfOneWithTwoIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("1", 2, 1, 1);
  }

  @Test
  public void testLimitOfOneWithTenIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("1", 10, 1, 9);
  }

  @Test
  public void testLimitOfTwoWithTenIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("2", 10, 2, 8);
  }

  @Test
  public void testLimitOfFiveWithTenIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("5", 10, 5, 5);
  }

  @Test
  public void testLimitOfTenWithOneHundredIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("10", 100, 10, 90);
  }

  @Test
  public void testLimitOfZeroWithTenIngestsToAddZippedMediaPackage() {
    setupAndTestIngestingLimit("0", 10, 10, 0);
  }

  @Test
  public void testZipIngestDisabled() throws Exception {
    // Strict mock: any call to addZippedMediaPackage fails the test
    IngestService ingestService = EasyMock.createMock(IngestService.class);
    EasyMock.expect(ingestService.isZipIngestEnabled()).andReturn(false).anyTimes();
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.replay(request);
    Assertions.assertEquals(Status.FORBIDDEN.getStatusCode(), restService.addZippedMediaPackage(request).getStatus());
    Assertions.assertEquals(Status.FORBIDDEN.getStatusCode(),
        restService.addZippedMediaPackage(request, "test", null).getStatus());
    EasyMock.verify(ingestService);
  }

  @Test
  public void testLegacyMediaPackageIdPropertyUsingZippedIngest() throws Exception {
    // Create a mock ingest service
    Capture<Map<String, String>> workflowConfigCapture = EasyMock.newCapture();

    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.isZipIngestEnabled()).andReturn(true).anyTimes();
    EasyMock.expect(ingestService.addZippedMediaPackage(EasyMock.anyObject(InputStream.class), EasyMock.anyString(),
            EasyMock.capture(workflowConfigCapture))).andReturn(new WorkflowInstance());
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    String mpId = "6f7a7850-3232-4719-9064-24c9bad2832f";
    Response response = restService.addZippedMediaPackage(setupAddZippedMediaPackageHttpServletRequest(), "test", mpId);
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
    Map<String, String> config = workflowConfigCapture.getValue();
    Assertions.assertFalse(config.isEmpty());
    Assertions.assertEquals(mpId, config.get(IngestServiceImpl.LEGACY_MEDIAPACKAGE_ID_KEY));
  }

  @Test
  public void testLegacyMediaPackageIdPropertyUsingIngest() throws Exception {
    // Create a mock ingest service
    Capture<Map<String, String>> workflowConfigCapture = EasyMock.newCapture();

    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.ingest(EasyMock.anyObject(MediaPackage.class), EasyMock.anyString(),
            EasyMock.capture(workflowConfigCapture))).andReturn(new WorkflowInstance());
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    String mpId = "6f7a7850-3232-4719-9064-24c9bad2832f";

    Response createMediaPackage = restService.createMediaPackage();
    MediaPackage mp = (MediaPackage) createMediaPackage.getEntity();
    Map<String, String[]> metadataMap = new HashMap<>();
    metadataMap.put("mediaPackage", new String[] {MediaPackageParser.getAsXml(mp)});
    metadataMap.put(IngestRestService.WORKFLOW_INSTANCE_ID_PARAM, new String[] {mpId});
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getParameterMap()).andReturn(metadataMap).anyTimes();
    EasyMock.replay(request);
    Response response = restService.ingest(request);
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
    Map<String, String> config = workflowConfigCapture.getValue();
    Assertions.assertFalse(config.isEmpty());
    Assertions.assertEquals(mpId, config.get(IngestServiceImpl.LEGACY_MEDIAPACKAGE_ID_KEY));
  }

  public void setupAndTestIngestingLimit(String limit, int numberOfIngests, int expectedOK, int expectedBusy) {
    restService = new IngestRestService();
    restService.setIngestService(setupAddZippedMediaPackageIngestService());
    restService.activate(setupAddZippedMediaPackageComponentContext(limit));

    limitVerifier = new LimitVerifier(numberOfIngests);
    limitVerifier.start();

    Assertions.assertEquals(0, limitVerifier.getError(), "There should be no errors when making requests.");
    Assertions.assertEquals(expectedOK,
            limitVerifier.getOk(),
            "There should have been the same number of successful ingests finished as expected.");
    Assertions.assertEquals(expectedBusy,
            limitVerifier.getUnavailable(),
            "The extra ingests beyond the limit should have received a server unavailable error. ");
  }

  private class LimitVerifier {
    private int numberOfIngests;
    private int current;

    private int unavailable = 0;
    private int ok = 0;
    private int error = 0;

    LimitVerifier(int numberOfIngests) {
      this.numberOfIngests = numberOfIngests;
    }

    public void start() {
      getResponse();
    }

    private void getResponse() {
      current++;
      if (current > numberOfIngests) {
        return;
      } else {
        Response response = restService.addZippedMediaPackage(setupAddZippedMediaPackageHttpServletRequest());
        if (response.getStatus() == Status.SERVICE_UNAVAILABLE.getStatusCode()) {
          unavailable++;
          // Because there is no mock that gets called if the service is unavailable we will have to do the next request
          // here.
          getResponse();
        } else if (response.getStatus() == Status.OK.getStatusCode()) {
          ok++;
        } else {
          error++;
        }
      }
    }

    public void callback() {
      getResponse();
    }

    private synchronized int getUnavailable() {
      return unavailable;
    }

    private synchronized int getOk() {
      return ok;
    }

    private synchronized int getError() {
      return error;
    }
  }

  private ServletInputStream setupAddZippedMediaPackageServletInputStream() {
    ServletInputStream servletInputStream = new ServletInputStream() {
      @Override
      public int read() throws IOException {
        return 0;
      }

      @Override
      public boolean isFinished() {
        return false;
      }

      @Override
      public boolean isReady() {
        return false;
      }

      @Override
      public void setReadListener(ReadListener readListener) {
      }
    };
    return servletInputStream;
  }

  private HttpServletRequest setupAddZippedMediaPackageHttpServletRequest() {
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getMethod()).andReturn("post");
    try {
      EasyMock.expect(request.getInputStream()).andReturn(setupAddZippedMediaPackageServletInputStream());
    } catch (IOException e) {
      Assertions.fail("Failed due to exception " + e.getMessage());
    }
    EasyMock.replay(request);
    return request;
  }

  private BundleContext setupAddZippedMediaPackageBundleContext(String limit) {
    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bc.getProperty(IngestRestService.DEFAULT_WORKFLOW_DEFINITION)).andReturn("full").anyTimes();
    if (StringUtils.trimToNull(limit) != null) {
      EasyMock.expect(bc.getProperty(IngestRestService.MAX_INGESTS_KEY)).andReturn(limit).anyTimes();
    }
    EasyMock.replay(bc);
    return bc;
  }

  private ComponentContext setupAddZippedMediaPackageComponentContext(String limit) {
    ComponentContext cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getBundleContext()).andReturn(setupAddZippedMediaPackageBundleContext(limit)).anyTimes();
    EasyMock.replay(cc);
    return cc;
  }

  @SuppressWarnings({ "unchecked", "deprecation" })
  private IngestService setupAddZippedMediaPackageIngestService() {
    // Create a mock ingest service
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.isZipIngestEnabled()).andReturn(true).anyTimes();
    try {
      EasyMock.expect(ingestService.addZippedMediaPackage(EasyMock.anyObject(InputStream.class), EasyMock.anyString(),
              EasyMock.anyObject(Map.class), EasyMock.anyLong()))
              .andAnswer(() -> {
                limitVerifier.callback();
                return new WorkflowInstance();
              }).anyTimes();
      EasyMock.expect(ingestService.addZippedMediaPackage(EasyMock.anyObject(InputStream.class), EasyMock.anyString(),
              EasyMock.anyObject(Map.class)))
              .andAnswer(() -> {
                limitVerifier.callback();
                return new WorkflowInstance();
              }).anyTimes();
    } catch (Exception e) {
      Assertions.fail("Threw exception " + e.getMessage());
    }
    EasyMock.replay(ingestService);
    return ingestService;
  }

  @Test
  public void testCreateMediaPackage() throws Exception {
    Response response = restService.createMediaPackage();
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
    MediaPackage mp = (MediaPackage) response.getEntity();
    Assertions.assertNotNull(mp);

    response = restService.createMediaPackage("1a6f70ab-4262-4523-9f8e-babce22a1ea8");
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
    mp = (MediaPackage) response.getEntity();
    Assertions.assertNotNull(mp);

  }

  @Test
  public void testAddMediaPackageTrack() throws Exception {
    Response response = restService.addMediaPackageTrack("http://foo/av.mov", "presenter/source", "testtag",
            MediaPackageParser.getAsXml(((MediaPackage) restService.createMediaPackage().getEntity())));
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageCatalog() throws Exception {
    Response response = restService.addMediaPackageCatalog("http://foo/dc.xml", "dublincore/episode", null,
            MediaPackageParser.getAsXml(((MediaPackage) restService.createMediaPackage().getEntity())));
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageAttachment() throws Exception {
    Response response = restService.addMediaPackageAttachment("http://foo/cover.png", "image/cover", null,
            MediaPackageParser.getAsXml(((MediaPackage) restService.createMediaPackage().getEntity())));
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageAttachmentFromRequest() throws Exception {
    // Upload the mediapackage with its new element
    Response postResponse = restService.addMediaPackageAttachment(newMockRequest());
    Assertions.assertEquals(Status.OK.getStatusCode(), postResponse.getStatus());
  }

  @Test
  public void testAddMediaPackageCatalogFromRequest() throws Exception {
    // Upload the mediapackage with its new element
    Response postResponse = restService.addMediaPackageCatalog(newMockRequest());
    Assertions.assertEquals(Status.OK.getStatusCode(), postResponse.getStatus());
  }

  @Test
  public void testAddMediaPackageTrackFromRequest() throws Exception {
    // Upload the mediapackage with its new element
    Response postResponse = restService.addMediaPackageTrack(newMockRequest());
    Assertions.assertEquals(Status.OK.getStatusCode(), postResponse.getStatus());
  }

  @Test
  public void testAddMediaPackagePartialTrack() throws Exception {
    String mediaPackage = MediaPackageParser.getAsXml(((MediaPackage) restService.createMediaPackage().getEntity()));

    Response response = restService.addMediaPackagePartialTrack("http://foo/av.mov", "presenter/source+partial", 1000L,
            mediaPackage);
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());

    response = restService.addMediaPackagePartialTrack(newPartialMockRequest());
    Assertions.assertEquals(Status.OK.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageTrackWithStartTime() throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.addPartialTrack((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), EasyMock.anyLong(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew()).once();
    EasyMock.expect(ingestService.addTrack((InputStream) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (MediaPackageElementFlavor) EasyMock.anyObject(), (String[]) EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew()).once();
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    MockHttpServletRequest request = newPartialMockRequest();
    request.setPathInfo("/ingest/addTrack");
    Response response = restService.addMediaPackageTrack(request);
    assertEquals(Status.OK.getStatusCode(), response.getStatus());

    request = newPartialMockRequest();
    request.setPathInfo("/ingest/addPartialTrack");
    response = restService.addMediaPackageTrack(request);
    assertEquals(Status.OK.getStatusCode(), response.getStatus());
    EasyMock.verify(ingestService);
  }

  @Test
  public void testAddDCCatalogAsMultipartPreservesPlusCharacters() throws Exception {
    // '+' in a multipart/form-data field value must not be turned into a space: unlike
    // application/x-www-form-urlencoded, multipart/form-data has no such convention (see #2777).
    Capture<MediaPackageElementFlavor> flavorCapture = EasyMock.newCapture();
    Capture<InputStream> catalogCapture = EasyMock.newCapture();
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.addCatalog(EasyMock.capture(catalogCapture), (String) EasyMock.anyObject(),
            EasyMock.capture(flavorCapture), (MediaPackage) EasyMock.anyObject()))
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    String dublinCore = "<dublincore xmlns=\"http://purl.org/dc/terms/\"><title>A+B Lecture</title></dublincore>";
    Response response = restService.addDCCatalogAsMultipart(
            newDCCatalogMultipartRequest("metadata/episode+extra", dublinCore));

    assertEquals(Status.OK.getStatusCode(), response.getStatus());
    assertEquals("metadata/episode+extra", flavorCapture.getValue().toString());
    assertEquals(dublinCore, IOUtils.toString(catalogCapture.getValue(), "UTF-8"));
  }

  @Test
  public void testAddDCCatalogRejectsInvalidCatalog() throws Exception {
    // A strict mock without expectations makes sure nothing is stored
    IngestService ingestService = EasyMock.createMock(IngestService.class);
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    String mediaPackage = MediaPackageParser.getAsXml(
            MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    Response response = restService.addDCCatalog(mediaPackage, "not xml", "dublincore/episode");

    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals("Content is not allowed in prolog.", response.getEntity());
    EasyMock.verify(ingestService);
  }

  @Test
  public void testDiscardMediaPackageAsMultipartPreservesPlusCharacters() throws Exception {
    Capture<MediaPackage> mediaPackageCapture = EasyMock.newCapture();
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    ingestService.discardMediaPackage(EasyMock.capture(mediaPackageCapture));
    EasyMock.expectLastCall().once();
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    mp.setTitle("A+B Lecture");
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"mediaPackage\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(MediaPackageParser.getAsXml(mp));
    requestBody.append("\r\n");
    requestBody.append("-----1234");
    MockHttpServletRequest request = new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");

    Response response = restService.discardMediaPackageAsMultipart(request);

    assertEquals(Status.OK.getStatusCode(), response.getStatus());
    assertEquals("A+B Lecture", mediaPackageCapture.getValue().getTitle());
  }

  private MockHttpServletRequest newDCCatalogMultipartRequest(String flavor, String dublinCore) throws Exception {
    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"mediaPackage\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(MediaPackageParser.getAsXml(mp));
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"dublinCore\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(dublinCore);
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(flavor);
    requestBody.append("\r\n");
    requestBody.append("-----1234");
    return new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");
  }

  @Test
  public void testAddMediaPackageRejectsUnparsableDate() throws Exception {
    // An unparsable date used to be accepted here and only blow up much later during indexing, surfacing as a 500.
    // The validation has to reject it up front, before the catalog is built.
    Response response = restService.addMediaPackage(newMockRequestWithDate("created", "banana"), null);
    Assertions.assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageDoesNotValidateTemporalAsDate() throws Exception {
    // "temporal" carries a DCMI period rather than a plain date, so it must not be rejected as an unparsable date.
    // This request does not reach a 200 because the shared mock has no DublinCoreCatalogService, but it must not
    // fail with 400 either - that would mean legitimate scheduled recordings were being turned away.
    String period = "start=2024-01-01T00:00:00Z; end=2024-01-01T01:00:00Z; scheme=W3C-DTF;";
    Response response = restService.addMediaPackage(newMockRequestWithDate("temporal", period), null);
    Assertions.assertNotEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAddMediaPackageTrackFromUnfetchableUrlIsBadRequest() throws Exception {
    restService.setIngestService(unfetchableIngestService());
    String mpx = MediaPackageParser.getAsXml(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder()
            .createNew());
    Response response = restService.addMediaPackageTrack("https://example.org/av.mov", "presenter/source", null, mpx);
    Assertions.assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    Assertions.assertTrue(((String) response.getEntity()).contains("https://example.org/av.mov"));
  }

  @Test
  public void testAddMediaPackageWithUnfetchableMediaUriIsBadRequest() throws Exception {
    restService.setIngestService(unfetchableIngestService());
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\npresenter/source\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"mediaUri\"\r\n");
    requestBody.append("\r\nhttps://example.org/av.mov\r\n");
    requestBody.append("-----1234");
    HttpServletRequest request = new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");

    Response response = restService.addMediaPackage(request, null);
    Assertions.assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    Assertions.assertTrue(((String) response.getEntity()).contains("https://example.org/av.mov"));
  }

  /** An ingest service which is unable to fetch any track from a URL */
  private IngestService unfetchableIngestService() throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
            .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew()).anyTimes();
    EasyMock.expect(ingestService.addTrack(EasyMock.anyObject(URI.class),
            EasyMock.anyObject(MediaPackageElementFlavor.class), EasyMock.anyObject(), EasyMock.anyObject()))
            .andThrow(new MediaFetchException(URI.create("https://example.org/av.mov"), "No route to host", null))
            .anyTimes();
    EasyMock.replay(ingestService);
    return ingestService;
  }

  private HttpServletRequest newMockRequestWithDate(String field, String value) throws Exception {
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\ntest/flavor\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"" + field + "\"\r\n");
    requestBody.append("\r\n" + value + "\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"BODY\"; filename=\"video.mp4\"\r\n");
    requestBody.append("Content-Type: video/mp4\r\n");
    requestBody.append("\r\n");
    requestBody.append("This is the content of the file\n");
    requestBody.append("\r\n");
    requestBody.append("-----1234");
    return new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");
  }

  /**
   * The elements of a media package are stored under the identifier it has been created with. An identifier the
   * request asks for must hence not be given to the media package before the ingest service has checked the
   * locations of its elements.
   */
  @Test
  public void testAddMediaPackageKeepsIdentifierUntilIngest() throws Exception {
    final String catalog = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        + "<dublincore xmlns=\"http://www.opencastproject.org/xsd/1.0/dublincore/\""
        + " xmlns:dcterms=\"http://purl.org/dc/terms/\">"
        + "<dcterms:title>Test</dcterms:title>"
        + "<dcterms:identifier>requested</dcterms:identifier>"
        + "</dublincore>";
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\npresenter/source\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"BODY\"; filename=\"track.mp4\"\r\n");
    requestBody.append("Content-Type: video/mp4\r\n");
    requestBody.append("\r\n");
    requestBody.append("This is the content of the file\n");
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"episodeDCCatalog\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(catalog);
    requestBody.append("\r\n");
    requestBody.append("-----1234--\r\n");
    final HttpServletRequest request = new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
        "multipart/form-data; boundary=---1234");

    final Capture<MediaPackage> ingested = EasyMock.newCapture();
    final Capture<String> identifier = EasyMock.newCapture();
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
        .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew(new IdImpl("stored")));
    EasyMock.expect(ingestService.ingestWithIdentifier(EasyMock.capture(ingested), EasyMock.capture(identifier),
        EasyMock.anyObject(), EasyMock.anyObject())).andReturn(new WorkflowInstance());
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    Response response = restService.addMediaPackage(request);
    assertEquals(Status.OK.getStatusCode(), response.getStatus());
    assertEquals("stored", ingested.getValue().getIdentifier().toString());
    assertEquals("requested", identifier.getValue());
  }

  /** A media package which is refused, or an event the user may not modify, is not a failure of the server. */
  @Test
  public void testIngestReportsRefusals() throws Exception {
    assertEquals(Status.BAD_REQUEST.getStatusCode(),
        ingestFailingWith(new IllegalArgumentException("Element is located elsewhere")).getStatus());
    // The method called here does not declare the exception, so it is handed on as a cause
    final Response forbidden = ingestFailingWith(new IllegalStateException(new UnauthorizedException("Not allowed")));
    assertEquals(Status.FORBIDDEN.getStatusCode(), forbidden.getStatus());
    assertEquals("Not allowed", forbidden.getEntity());
    // Anything else still is a failure
    assertEquals(Status.INTERNAL_SERVER_ERROR.getStatusCode(),
        ingestFailingWith(new IllegalStateException("Something broke")).getStatus());
  }

  private Response ingestFailingWith(RuntimeException failure) throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.ingest(EasyMock.anyObject(MediaPackage.class), EasyMock.anyObject(),
        EasyMock.anyObject())).andThrow(failure);
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    Map<String, String[]> parameters = new HashMap<>();
    parameters.put("mediaPackage", new String[] {MediaPackageParser.getAsXml(mp)});
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getParameterMap()).andReturn(parameters).anyTimes();
    EasyMock.replay(request);
    return restService.ingest(request);
  }

  @Test
  public void testAddZippedMediaPackageReportsRefusals() throws Exception {
    assertEquals(Status.BAD_REQUEST.getStatusCode(),
        zippedIngestFailingWith(new IllegalArgumentException("Element is located elsewhere")).getStatus());
    assertEquals(Status.FORBIDDEN.getStatusCode(),
        zippedIngestFailingWith(new IllegalStateException(new UnauthorizedException("Not allowed"))).getStatus());
    assertEquals(Status.INTERNAL_SERVER_ERROR.getStatusCode(),
        zippedIngestFailingWith(new IllegalStateException("Something broke")).getStatus());
  }

  private Response zippedIngestFailingWith(RuntimeException failure) throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.isZipIngestEnabled()).andReturn(true).anyTimes();
    EasyMock.expect(ingestService.addZippedMediaPackage(EasyMock.anyObject(InputStream.class), EasyMock.anyObject(),
        EasyMock.anyObject())).andThrow(failure);
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);
    return restService.addZippedMediaPackage(setupAddZippedMediaPackageHttpServletRequest(), "test", null);
  }

  @Test
  public void testAddMediaPackageReportsMissingWriteAccess() throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    EasyMock.expect(ingestService.createMediaPackage())
        .andReturn(MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew());
    EasyMock.expect(ingestService.ingestWithIdentifier(EasyMock.anyObject(), EasyMock.anyObject(),
        EasyMock.anyObject(), EasyMock.anyObject())).andThrow(new UnauthorizedException("Not allowed"));
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\npresenter/source\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"BODY\"; filename=\"track.mp4\"\r\n");
    requestBody.append("Content-Type: video/mp4\r\n");
    requestBody.append("\r\n");
    requestBody.append("This is the content of the file\n");
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"episodeDCCatalog\"\r\n");
    requestBody.append("\r\n");
    requestBody.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        + "<dublincore xmlns=\"http://www.opencastproject.org/xsd/1.0/dublincore/\""
        + " xmlns:dcterms=\"http://purl.org/dc/terms/\">"
        + "<dcterms:title>Test</dcterms:title>"
        + "<dcterms:identifier>existing</dcterms:identifier>"
        + "</dublincore>");
    requestBody.append("\r\n");
    requestBody.append("-----1234--\r\n");
    final HttpServletRequest request = new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
        "multipart/form-data; boundary=---1234");

    Response response = restService.addMediaPackage(request);
    assertEquals(Status.FORBIDDEN.getStatusCode(), response.getStatus());
    assertEquals("Not allowed", response.getEntity());
  }

  @Test
  public void testScheduleReportsRefusedMediaPackage() throws Exception {
    IngestService ingestService = EasyMock.createNiceMock(IngestService.class);
    ingestService.schedule(EasyMock.anyObject(MediaPackage.class), EasyMock.anyObject(), EasyMock.anyObject());
    EasyMock.expectLastCall().andThrow(new IllegalArgumentException("Element is located elsewhere"));
    EasyMock.replay(ingestService);
    restService.setIngestService(ingestService);

    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    mp.add(new URI("http://localhost/dublincore.xml"), MediaPackageElement.Type.Catalog,
        MediaPackageElements.EPISODE);
    MultivaluedMap<String, String> formData = new MultivaluedHashMap<>();
    formData.add("mediaPackage", MediaPackageParser.getAsXml(mp));

    Response response = restService.schedule("workflow", formData);
    assertEquals(Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    assertEquals("Element is located elsewhere", response.getEntity());
  }

  private HttpServletRequest newMockRequest() throws Exception {
    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\ntest/flavor\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"mediaPackage\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(MediaPackageParser.getAsXml(mp));
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"file\"; filename=\"catalog.txt\"\r\n");
    requestBody.append("Content-Type: text/whatever\r\n");
    requestBody.append("\r\n");
    requestBody.append("This is the content of the file\n");
    requestBody.append("\r\n");
    requestBody.append("-----1234");
    return new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");
  }

  private MockHttpServletRequest newPartialMockRequest() throws Exception {
    MediaPackage mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
    StringBuilder requestBody = new StringBuilder();
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"flavor\"\r\n");
    requestBody.append("\r\ntest/flavor\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"mediaPackage\"\r\n");
    requestBody.append("\r\n");
    requestBody.append(MediaPackageParser.getAsXml(mp));
    requestBody.append("\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"startTime\"\r\n");
    requestBody.append("\r\n2000\r\n");
    requestBody.append("-----1234\r\n");
    requestBody.append("Content-Disposition: form-data; name=\"file\"; filename=\"catalog.txt\"\r\n");
    requestBody.append("Content-Type: text/whatever\r\n");
    requestBody.append("\r\n");
    requestBody.append("This is the content of the file\n");
    requestBody.append("\r\n");
    requestBody.append("-----1234");
    return new MockHttpServletRequest(requestBody.toString().getBytes("UTF-8"),
            "multipart/form-data; boundary=---1234");
  }

}
