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

package org.opencastproject.ingest.impl;

import org.opencastproject.capture.CaptureParameters;
import org.opencastproject.ingest.api.IngestException;
import org.opencastproject.ingest.api.MediaFetchException;
import org.opencastproject.inspection.api.MediaInspectionService;
import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.Job.Status;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.CatalogImpl;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.mediapackage.MediaPackageParser;
import org.opencastproject.mediapackage.Publication;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.mediapackage.identifier.IdImpl;
import org.opencastproject.mediapackage.track.AudioStreamImpl;
import org.opencastproject.mediapackage.track.TrackImpl;
import org.opencastproject.mediapackage.track.VideoStreamImpl;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCoreCatalogService;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.scheduler.api.SchedulerService;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.security.api.TrustedHttpClientException;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.serviceregistry.api.IncidentService;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.serviceregistry.api.ServiceRegistryInMemoryImpl;
import org.opencastproject.util.MimeTypes;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.UrlFetchPolicy;
import org.opencastproject.util.XmlUtil;
import org.opencastproject.util.data.Arrays;
import org.opencastproject.util.data.Either;
import org.opencastproject.workflow.api.WorkflowDefinition;
import org.opencastproject.workflow.api.WorkflowDefinitionImpl;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowInstance.WorkflowState;
import org.opencastproject.workflow.api.WorkflowService;
import org.opencastproject.workingfilerepository.api.WorkingFileRepository;
import org.opencastproject.workingfilerepository.impl.WorkingFileRepositoryImpl;

import com.google.common.net.InetAddresses;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.DnsResolver;
import org.apache.http.impl.client.CloseableHttpClient;
import org.easymock.Capture;
import org.easymock.CaptureType;
import org.easymock.EasyMock;
import org.easymock.IAnswer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Dictionary;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class IngestServiceImplTest {
  private IngestServiceImpl service = null;
  private SeriesService seriesService = null;
  private WorkflowService workflowService = null;
  private WorkflowInstance workflowInstance = null;
  private WorkingFileRepository wfr = null;
  private CloseableHttpResponse httpResponse = null;
  private CloseableHttpClient customClient = null;
  private TrustedHttpClient httpClient;
  private static URI baseDir;
  /** An address outside of every network the ingest fetch policy blocks by default */
  private static final String PUBLIC_ADDRESS = "93.184.216.34";

  private static URI urlTrack;
  private static URI urlTrack1;
  private static URI urlTrack2;
  private static URI urlCatalog;
  private static URI urlCatalog1;
  private static URI urlCatalog2;
  private static URI urlAttachment;
  private static URI urlPackage;
  private static URI urlPackageOld;
  private static URI urlTrackNoFilename;

  private static File ingestTempDir;
  private static File packageFile;

  private static long workflowInstanceID = 1L;
  private ServiceRegistryInMemoryImpl serviceRegistry;
  /** The failure reasons of all jobs that were updated to the status failed */
  private final List<Job.FailureReason> failedJobReasons = new ArrayList<>();

  private MediaPackage ingestMediaPackage;
  private MediaPackage schedulerMediaPackage;

  @BeforeAll
  public static void beforeClass() throws URISyntaxException {
    baseDir = IngestServiceImplTest.class.getResource("/").toURI();
    urlTrack = IngestServiceImplTest.class.getResource("/av.mov").toURI();
    urlTrack1 = IngestServiceImplTest.class.getResource("/vonly.mov").toURI();
    urlTrack2 = IngestServiceImplTest.class.getResource("/aonly.mov").toURI();
    urlCatalog = IngestServiceImplTest.class.getResource("/mpeg-7.xml").toURI();
    urlCatalog1 = IngestServiceImplTest.class.getResource("/dublincore.xml").toURI();
    urlCatalog2 = IngestServiceImplTest.class.getResource("/series-dublincore.xml").toURI();
    urlAttachment = IngestServiceImplTest.class.getResource("/cover.png").toURI();
    urlPackage = IngestServiceImplTest.class.getResource("/data.zip").toURI();
    urlPackageOld = IngestServiceImplTest.class.getResource("/data.old.zip").toURI();
    urlTrackNoFilename = IngestServiceImplTest.class.getResource("/av").toURI();

    ingestTempDir = new File(new File(baseDir), "ingest-temp");
    packageFile = new File(ingestTempDir, baseDir.relativize(urlPackage).toString());

  }

  @BeforeEach
  public void setUp() throws Exception {
    //This looks dumb, but is required so we can override things in testAuthWhitelist
    setupService();
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private void setupService() throws Exception {
    schedulerMediaPackage = MediaPackageParser
            .getFromXml(IOUtils.toString(getClass().getResourceAsStream("/source-manifest.xml"), "UTF-8"));

    ingestMediaPackage = MediaPackageParser
            .getFromXml(IOUtils.toString(getClass().getResourceAsStream("/target-manifest.xml"), "UTF-8"));

    FileUtils.forceMkdir(ingestTempDir);

    // set up service and mock workspace
    wfr = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlTrack);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlAttachment);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlTrack1);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlTrack2);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog1);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog2);
    EasyMock.expect(wfr.put((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog);

    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlTrack1);
    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlTrack2);
    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog1);
    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog2);
    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlCatalog);

    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlPackage);

    EasyMock.expect(wfr.putInCollection((String) EasyMock.anyObject(), (String) EasyMock.anyObject(),
            (InputStream) EasyMock.anyObject())).andReturn(urlPackageOld);

    workflowInstance = EasyMock.createNiceMock(WorkflowInstance.class);
    EasyMock.expect(workflowInstance.getId()).andReturn(workflowInstanceID);
    EasyMock.expect(workflowInstance.getState()).andReturn(WorkflowState.STOPPED);

    final Capture<MediaPackage> mp = EasyMock.newCapture();
    workflowService = EasyMock.createNiceMock(WorkflowService.class);
    EasyMock.expect(workflowService.start((WorkflowDefinition) EasyMock.anyObject(), EasyMock.capture(mp),
            (Map) EasyMock.anyObject())).andReturn(workflowInstance);
    EasyMock.expect(workflowInstance.getMediaPackage()).andAnswer(mp::getValue).anyTimes();
    EasyMock.expect(workflowService.start((WorkflowDefinition) EasyMock.anyObject(),
            (MediaPackage) EasyMock.anyObject(), (Map) EasyMock.anyObject())).andReturn(workflowInstance).anyTimes();
    EasyMock.expect(
            workflowService.start((WorkflowDefinition) EasyMock.anyObject(), (MediaPackage) EasyMock.anyObject()))
            .andReturn(workflowInstance).anyTimes();
    EasyMock.expect(workflowService.getWorkflowDefinitionById((String) EasyMock.anyObject()))
            .andReturn(new WorkflowDefinitionImpl()).anyTimes();
    EasyMock.expect(workflowService.getWorkflowById(EasyMock.anyLong())).andReturn(workflowInstance).anyTimes();

    SchedulerService schedulerService = EasyMock.createNiceMock(SchedulerService.class);

    Map<String, String> properties = new HashMap<>();
    properties.put(CaptureParameters.INGEST_WORKFLOW_DEFINITION, "sample");
    properties.put("agent-name", "matterhorn-agent");
    EasyMock.expect(schedulerService.getCaptureAgentConfiguration(EasyMock.anyString())).andReturn(properties)
            .anyTimes();
    EasyMock.expect(schedulerService.getDublinCore(EasyMock.anyString()))
            .andReturn(DublinCores.read(urlCatalog1.toURL().openStream())).anyTimes();
    EasyMock.expect(schedulerService.getMediaPackage(EasyMock.anyString())).andReturn(schedulerMediaPackage).anyTimes();

    EasyMock.replay(wfr, workflowInstance, workflowService, schedulerService);

    User anonymous = new JaxbUser("anonymous", "test", new DefaultOrganization(),
            new JaxbRole(DefaultOrganization.DEFAULT_ORGANIZATION_ANONYMOUS, new DefaultOrganization(), "test"));
    UserDirectoryService userDirectoryService = EasyMock.createMock(UserDirectoryService.class);
    EasyMock.expect(userDirectoryService.loadUser((String) EasyMock.anyObject())).andReturn(anonymous).anyTimes();
    EasyMock.replay(userDirectoryService);

    Organization organization = new DefaultOrganization();
    OrganizationDirectoryService organizationDirectoryService = EasyMock.createMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizationDirectoryService.getOrganization((String) EasyMock.anyObject())).andReturn(organization)
            .anyTimes();
    EasyMock.expect(organizationDirectoryService.getOrganization((URL) EasyMock.anyObject())).andReturn(organization)
            .anyTimes();
    EasyMock.expect(organizationDirectoryService.getOrganizations())
            .andReturn(Collections.singletonList(organization)).anyTimes();
    EasyMock.replay(organizationDirectoryService);

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getUser()).andReturn(anonymous).anyTimes();
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    EasyMock.replay(securityService);

    HttpEntity entity = EasyMock.createMock(HttpEntity.class);
    InputStream is = getClass().getResourceAsStream("/av.mov");
    byte[] movie = IOUtils.toByteArray(is);
    IOUtils.closeQuietly(is);
    EasyMock.expect(entity.getContent()).andReturn(new ByteArrayInputStream(movie)).anyTimes();
    EasyMock.replay(entity);

    StatusLine statusLine = EasyMock.createMock(StatusLine.class);
    EasyMock.expect(statusLine.getStatusCode()).andReturn(200).anyTimes();
    EasyMock.replay(statusLine);

    Header contentDispositionHeader = EasyMock.createMock(Header.class);
    EasyMock.expect(contentDispositionHeader.getValue()).andReturn("attachment; filename=fname.mp4").anyTimes();
    EasyMock.replay(contentDispositionHeader);

    httpResponse = EasyMock.createMock(CloseableHttpResponse.class);
    EasyMock.expect(httpResponse.getStatusLine()).andReturn(statusLine).anyTimes();
    EasyMock.expect(httpResponse.getFirstHeader("Content-Disposition")).andReturn(contentDispositionHeader).anyTimes();
    EasyMock.expect(httpResponse.getEntity()).andReturn(entity).anyTimes();
    EasyMock.replay(httpResponse);

    httpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    EasyMock.expect(httpClient.execute((HttpGet) EasyMock.anyObject())).andReturn(httpResponse).anyTimes();
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(httpResponse).anyTimes();
    EasyMock.replay(httpClient);

    MediaInspectionService mediaInspectionService = EasyMock.createNiceMock(MediaInspectionService.class);
    EasyMock.expect(mediaInspectionService.enrich(EasyMock.anyObject(MediaPackageElement.class), EasyMock.anyBoolean()))
            .andAnswer(new IAnswer<Job>() {
              private int i = 0;

              @Override
              public Job answer() throws Throwable {
                TrackImpl element = (TrackImpl) EasyMock.getCurrentArguments()[0];
                element.setDuration(20000L);
                if (i % 2 == 0) {
                  element.addStream(new VideoStreamImpl());
                } else {
                  element.addStream(new AudioStreamImpl());
                }
                i++;
                JobImpl succeededJob = new JobImpl();
                succeededJob.setStatus(Status.FINISHED);
                succeededJob.setPayload(MediaPackageElementParser.getAsXml(element));
                return succeededJob;
              }
            }).anyTimes();
    EasyMock.replay(mediaInspectionService);

    if (null == service) {
      service = new IngestServiceImpl() {

        //These are overriden so that we get mock requests, not *actual* requests
        @Override
        protected CloseableHttpClient getAuthedHttpClient(DnsResolver dnsResolver) {
          CloseableHttpClient client = EasyMock.createMock(CloseableHttpClient.class);
          try {
            EasyMock.expect(client.execute((HttpGet) EasyMock.anyObject())).andReturn(httpResponse).anyTimes();
            client.close();
            EasyMock.expectLastCall().once();
          } catch (Exception e) { }
          EasyMock.replay(client);
          return client;
        }
      };
    }
    service.setHttpClient(httpClient);
    service.setOrganizationDirectoryService(organizationDirectoryService);
    service.setWorkingFileRepository(wfr);
    service.setWorkflowService(workflowService);
    service.setSecurityService(securityService);
    service.setSchedulerService(schedulerService);
    service.setMediaInspectionService(mediaInspectionService);
    serviceRegistry = new ServiceRegistryInMemoryImpl(service, securityService, userDirectoryService,
            organizationDirectoryService, EasyMock.createNiceMock(IncidentService.class)) {
      @Override
      public Job updateJob(Job job) throws NotFoundException, ServiceRegistryException {
        if (Status.FAILED.equals(job.getStatus())) {
          failedJobReasons.add(job.getFailureReason());
        }
        return super.updateJob(job);
      }
    };
    serviceRegistry.registerService(service);
    service.setServiceRegistry(serviceRegistry);
    service.defaultWorkflowDefinionId = "sample";
    serviceRegistry.registerService(service);
    Dictionary<String, String> p = new Hashtable<>();
    p.put(IngestServiceImpl.DOWNLOAD_SOURCE, "http://localhost.*|http://www.test.com/.*");
    service.updated(p);
    service.testMode = true;
    // Do not depend on name resolution in tests. Unless a test says otherwise, every host resolves to a public
    // address and hence passes the fetch policy.
    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString(PUBLIC_ADDRESS) };
  }

  @AfterEach
  public void tearDown() {
    FileUtils.deleteQuietly(ingestTempDir);
  }

  @Test
  public void testThinClient() throws Exception {
    MediaPackage mediaPackage = null;

    // Use default properties
    Dictionary<String, String> properties = new Hashtable<>();
    service.updated(properties);

    mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(urlTrack, MediaPackageElements.PRESENTATION_SOURCE, null, mediaPackage);
    mediaPackage = service.addCatalog(urlCatalog1, MediaPackageElements.EPISODE, null, mediaPackage);
    mediaPackage = service.addAttachment(urlAttachment, MediaPackageElements.MEDIAPACKAGE_COVER_FLAVOR, null,
        mediaPackage);
    WorkflowInstance instance = service.ingest(mediaPackage);
    Assertions.assertEquals(1, mediaPackage.getTracks().length);
    Assertions.assertEquals(1, mediaPackage.getCatalogs().length);
    Assertions.assertEquals(1, mediaPackage.getAttachments().length);
    Assertions.assertEquals(workflowInstanceID, instance.getId());
  }

  @Test
  public void testThickClient() throws Exception {

    FileUtils.copyURLToFile(urlPackage.toURL(), packageFile);

    InputStream packageStream = null;
    try {
      packageStream = urlPackage.toURL().openStream();
      WorkflowInstance instance = service.addZippedMediaPackage(packageStream);

      // Assert.assertEquals(2, mediaPackage.getTracks().length);
      // Assert.assertEquals(3, mediaPackage.getCatalogs().length);
      Assertions.assertEquals(workflowInstanceID, instance.getId());
    } catch (IOException e) {
      Assertions.fail(e.getMessage());
    } finally {
      IOUtils.closeQuietly(packageStream);
    }

  }

  @Test
  public void testThickClientOldMP() throws Exception {

    FileUtils.copyURLToFile(urlPackageOld.toURL(), packageFile);

    InputStream packageStream = null;
    try {
      packageStream = urlPackageOld.toURL().openStream();
      WorkflowInstance instance = service.addZippedMediaPackage(packageStream);

      // Assert.assertEquals(2, mediaPackage.getTracks().length);
      // Assert.assertEquals(3, mediaPackage.getCatalogs().length);
      Assertions.assertEquals(workflowInstanceID, instance.getId());
    } catch (IOException e) {
      Assertions.fail(e.getMessage());
    } finally {
      IOUtils.closeQuietly(packageStream);
    }

  }

  /**
   * Only http(s) URIs may be fetched. Regression test for GHSA-59g4-hpg3-3gcp, whose original fix compared
   * `uri.toString().startsWith("file")` and could hence be bypassed by varying the case of the scheme, or by
   * using any other scheme java.net.URL knows how to resolve.
   */
  @Test
  public void testSchemeRestriction() throws Exception {
    service.testMode = false;

    final File localFile = new File(getClass().getResource("/av.mov").toURI());
    final String localPath = localFile.getAbsolutePath();

    final String[] rejected = new String[] {
        "file://" + localPath,
        "FILE://" + localPath,
        "File://" + localPath,
        "fIlE://" + localPath,
        "ftp://www.test.com/testfile.mov",
        "jar:file://" + localPath + "!/testfile.mov",
        "jar:http://www.test.com/test.jar!/testfile.mov",
        "http:www.test.com/testfile.mov",
    };

    for (String uri : rejected) {
      MediaPackage mediaPackage = service.createMediaPackage();
      try {
        service.addTrack(URI.create(uri), null, null, mediaPackage);
        Assertions.fail("Accepted URI which should have been rejected: " + uri);
      } catch (IOException e) {
        Assertions.assertTrue(e.getMessage().contains("Refusing to fetch"),
            "Unexpected failure for " + uri + ": " + e.getMessage());
      }
      Assertions.assertEquals(0, mediaPackage.getTracks().length, "Content was added for rejected URI " + uri);
    }
  }

  /**
   * A URL which resolves to an address in a blocked network must not be fetched. This is the server side request
   * forgery the fetch policy exists to prevent.
   */
  @Test
  public void testBlockedAddressIsNotFetched() throws Exception {
    final String[] blocked = new String[] {
        "127.0.0.1",          // loopback, eg the search index or another service on the Opencast host itself
        "169.254.169.254",    // the cloud metadata service
        "10.1.2.3",
        "192.168.1.1",
        "::1",
    };

    for (String address : blocked) {
      service.hostResolver = host -> new InetAddress[] { InetAddresses.forString(address) };
      MediaPackage mediaPackage = service.createMediaPackage();
      try {
        service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);
        Assertions.fail("Fetched a URL resolving to the blocked address " + address);
      } catch (IOException e) {
        Assertions.assertTrue(e.getMessage().contains("blocked address"),
            "Unexpected failure for " + address + ": " + e.getMessage());
      }
      Assertions.assertEquals(0, mediaPackage.getTracks().length, "Content was added for blocked address " + address);
    }
  }

  /**
   * Control for {@link #testBlockedAddressIsNotFetched()}: with an empty block list the very same request succeeds,
   * so it is the fetch policy which rejects it and an administrator can turn the check off.
   */
  @Test
  public void testEmptyBlockListFetchesAnything() throws Exception {
    service.fetchPolicy = UrlFetchPolicy.create("", "");

    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") };

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);

    Assertions.assertEquals(1, mediaPackage.getTracks().length);
  }

  /** A host resolving to both an allowed and a blocked address must not be fetched either. */
  @Test
  public void testHostWithOneBlockedAddressIsNotFetched() throws Exception {
    service.hostResolver = host -> new InetAddress[] {
        InetAddresses.forString(PUBLIC_ADDRESS),
        InetAddresses.forString("127.0.0.1"),
    };

    MediaPackage mediaPackage = service.createMediaPackage();
    try {
      service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);
      Assertions.fail("Fetched a URL which also resolves to a blocked address");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("blocked address"), e.getMessage());
    }
  }

  /** An administrator can exempt a network, eg the one their media server is on. */
  @Test
  public void testExemptNetworkIsFetched() throws Exception {
    service.fetchPolicy = UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS, "10.1.2.0/24");

    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("10.1.2.3") };

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);

    Assertions.assertEquals(1, mediaPackage.getTracks().length);
  }

  /** Opencast's own hosts stay reachable even though they are commonly located on a blocked network. */
  @Test
  public void testOpencastHostIsFetched() throws Exception {
    // The in memory service registry registers "localhost" as this node
    Assertions.assertEquals("localhost", serviceRegistry.getHostRegistrations().get(0).getBaseUrl());

    // Clear the authenticated download source so that the request goes through the default trusted client
    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, "");
    service.updated(properties);

    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") };

    // The URL has been supplied by a user, so it must not be requested with the credentials of the system account
    final Capture<Boolean> authenticate = Capture.newInstance(CaptureType.ALL);
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(EasyMock.anyObject(), EasyMock.anyObject(),
        EasyMock.captureBoolean(authenticate))).andReturn(httpResponse).anyTimes();
    EasyMock.replay(httpClient);

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(URI.create("http://localhost/files/testfile.mov"), null, null, mediaPackage);

    Assertions.assertEquals(1, mediaPackage.getTracks().length);
    Assertions.assertEquals(List.of(false), authenticate.getValues());
  }

  /** A blocked network can be reached through a redirect unless every hop is checked. */
  @Test
  public void testRedirectToBlockedAddressIsNotFollowed() throws Exception {
    // The first hop resolves to a public address, the redirect target to the loopback address
    service.hostResolver = host -> new InetAddress[] {
        InetAddresses.forString("www.example.org".equals(host) ? PUBLIC_ADDRESS : "127.0.0.1") };

    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(redirectResponse("http://internal.example.org:9200/index/_doc/secret.json")).once();
    httpClient.close(EasyMock.anyObject(HttpResponse.class));
    EasyMock.expectLastCall().anyTimes();
    EasyMock.replay(httpClient);

    MediaPackage mediaPackage = service.createMediaPackage();
    try {
      service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);
      Assertions.fail("Followed a redirect to a blocked address");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("blocked address"), e.getMessage());
    }
    Assertions.assertEquals(0, mediaPackage.getTracks().length);
    EasyMock.verify(httpClient);
  }

  /** Redirects to anything but http(s) are refused rather than handed to java.net.URL. */
  @Test
  public void testRedirectToOtherSchemeIsNotFollowed() throws Exception {
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(redirectResponse("file:///etc/opencast/custom.properties")).once();
    httpClient.close(EasyMock.anyObject(HttpResponse.class));
    EasyMock.expectLastCall().anyTimes();
    EasyMock.replay(httpClient);

    MediaPackage mediaPackage = service.createMediaPackage();
    try {
      service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);
      Assertions.fail("Followed a redirect to a file URI");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("Refusing to follow redirect"), e.getMessage());
    }
    EasyMock.verify(httpClient);
  }

  /**
   * The HTTP client must connect to the addresses which have been checked and must not resolve the host again, or
   * a host name could pass the check and point at a blocked address by the time the connection is made.
   */
  @Test
  public void testClientIsBoundToCheckedAddresses() throws Exception {
    final Capture<DnsResolver> resolver = EasyMock.newCapture();
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.capture(resolver), EasyMock.anyBoolean()))
        .andReturn(httpResponse).once();
    EasyMock.replay(httpClient);

    // Clear the authenticated download source so that the request goes through the default trusted client
    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, "");
    service.updated(properties);

    MediaPackage mediaPackage = service.createMediaPackage();
    service.addTrack(URI.create("http://www.example.org/testfile.mov"), null, null, mediaPackage);

    // From now on the name resolves to the loopback address, which the client must not get to see
    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") };
    Assertions.assertArrayEquals(new InetAddress[] { InetAddresses.forString(PUBLIC_ADDRESS) },
        resolver.getValue().resolve("www.example.org"));
    try {
      resolver.getValue().resolve("internal.example.org");
      Assertions.fail("Resolved a host which has not been checked");
    } catch (UnknownHostException e) {
      // expected
    }
    EasyMock.verify(httpClient);
  }

  /** Host names java.net.URI does not accept are checked like any other, since the HTTP client fetches them. */
  @Test
  public void testHostNameWithUnderscore() throws Exception {
    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, "");
    service.updated(properties);

    final URI uri = URI.create("http://media_server:8080/testfile.mov");
    Assertions.assertNull(uri.getHost());

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(uri, null, null, mediaPackage);
    Assertions.assertEquals(1, mediaPackage.getTracks().length);

    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("10.1.2.3") };
    try {
      service.addTrack(uri, null, null, service.createMediaPackage());
      Assertions.fail("Fetched a URL resolving to a blocked address");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("blocked address"), e.getMessage());
    }
  }

  /** The servers of an organization are Opencast hosts, just like the nodes in the service registry. */
  @Test
  public void testOrganizationServerIsFetched() throws Exception {
    final Organization tenant = EasyMock.createNiceMock(Organization.class);
    EasyMock.expect(tenant.getServers()).andReturn(Collections.singletonMap("tenant.example.org", 8443)).anyTimes();
    final OrganizationDirectoryService organizations = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizations.getOrganizations()).andReturn(Collections.singletonList(tenant)).anyTimes();
    EasyMock.replay(tenant, organizations);
    service.setOrganizationDirectoryService(organizations);

    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, "");
    service.updated(properties);

    service.hostResolver = host -> new InetAddress[] { InetAddresses.forString("10.1.2.3") };

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(URI.create("https://tenant.example.org:8443/files/testfile.mov"), null, null,
        mediaPackage);
    Assertions.assertEquals(1, mediaPackage.getTracks().length);

    // Another port of the same host is not exempt
    try {
      service.addTrack(URI.create("http://tenant.example.org:9200/index/_doc/secret.json"), null, null,
          service.createMediaPackage());
      Assertions.fail("Fetched from another port of an organization server");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("blocked address"), e.getMessage());
    }
  }

  /** A response which does not name a file is refused with a proper error. */
  @Test
  public void testMissingContentDisposition() throws Exception {
    final StatusLine statusLine = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(statusLine.getStatusCode()).andReturn(200).anyTimes();
    final CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    EasyMock.expect(response.getStatusLine()).andReturn(statusLine).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpResponse.getEntity()).anyTimes();
    EasyMock.replay(statusLine, response);

    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(response).once();
    EasyMock.replay(httpClient);

    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, "");
    service.updated(properties);

    try {
      service.addTrack(URI.create("http://www.example.org/download"), null, null, service.createMediaPackage());
      Assertions.fail("Added content without a file name");
    } catch (IOException e) {
      Assertions.assertTrue(e.getMessage().contains("No filename extension found"), e.getMessage());
    }
  }

  /**
   * The locations of the series elements come from the media package, which a user can hand in as XML. They must
   * not be fetched if they point at a blocked address.
   */
  @Test
  public void testSeriesElementsAtBlockedAddressAreNotFetched() throws Exception {
    final URI internal = URI.create("http://internal.example.org:9200/index/_doc/secret");
    service.hostResolver = host -> new InetAddress[] {
        InetAddresses.forString("internal.example.org".equals(host) ? "127.0.0.1" : PUBLIC_ADDRESS) };

    final Catalog seriesCatalog = EasyMock.createNiceMock(Catalog.class);
    final Catalog extendedCatalog = EasyMock.createNiceMock(Catalog.class);
    EasyMock.expect(extendedCatalog.getURI()).andReturn(internal).anyTimes();
    EasyMock.expect(extendedCatalog.getElementType()).andReturn(MediaPackageElement.Type.Catalog).anyTimes();
    EasyMock.expect(extendedCatalog.getFlavor())
        .andReturn(MediaPackageElementFlavor.parseFlavor("extended/series")).anyTimes();
    final MediaPackage mp = EasyMock.createNiceMock(MediaPackage.class);
    EasyMock.expect(mp.getCatalogs((MediaPackageElementFlavor) EasyMock.anyObject()))
        .andReturn(new Catalog[] { seriesCatalog }).anyTimes();
    EasyMock.expect(mp.getElementsByFlavor(EasyMock.anyObject()))
        .andReturn(new MediaPackageElement[] { extendedCatalog }).anyTimes();
    EasyMock.replay(extendedCatalog, mp);

    final DublinCoreCatalog series = DublinCores.read(new FileInputStream(new File(urlCatalog2)));
    final DublinCoreCatalogService dublinCoreService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dublinCoreService.load(EasyMock.anyObject())).andReturn(series).anyTimes();
    EasyMock.replay(dublinCoreService);
    service.setDublinCoreService(dublinCoreService);

    // The series catalog itself points at a blocked address: nothing is fetched and no series is created
    EasyMock.expect(seriesCatalog.getURI()).andReturn(internal).once();
    EasyMock.replay(seriesCatalog);
    EasyMock.reset(httpClient);
    EasyMock.replay(httpClient);
    seriesService = EasyMock.createStrictMock(SeriesService.class);
    EasyMock.replay(seriesService);
    service.setSeriesService(seriesService);

    Assertions.assertFalse(service.updateSeries(mp));
    EasyMock.verify(httpClient, seriesService);

    // The series catalog is fine and the series is created, but a further series catalog points at a blocked address
    EasyMock.reset(seriesCatalog);
    EasyMock.expect(seriesCatalog.getURI()).andReturn(URI.create("http://www.example.org/series.xml")).anyTimes();
    EasyMock.replay(seriesCatalog);
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(httpResponse).once();
    EasyMock.replay(httpClient);
    seriesService = EasyMock.createStrictMock(SeriesService.class);
    EasyMock.expect(seriesService.getSeries((String) EasyMock.anyObject())).andThrow(new NotFoundException()).once();
    EasyMock.expect(seriesService.updateSeries(series)).andReturn(series).once();
    EasyMock.replay(seriesService);
    service.setSeriesService(seriesService);

    try {
      service.updateSeries(mp);
      Assertions.fail("Fetched a series catalog from a blocked address");
    } catch (IngestException e) {
      Assertions.assertTrue(e.getCause().getMessage().contains("blocked address"), String.valueOf(e.getCause()));
    }
    // Only the series catalog has been requested, and nothing was stored for the series
    EasyMock.verify(httpClient, seriesService);
  }

  /**
   * Series elements which the ingest service has stored are read from the working file repository directly, since
   * fetching them over HTTP would require the credentials of the system account. A location which merely looks like
   * one of the working file repository, eg that of another media package, is fetched like any other URL a user
   * supplies.
   */
  @Test
  public void testSeriesElementsAreReadFromWorkingFileRepository() throws Exception {
    final URI stored = URI.create("http://localhost:8080/files/mediapackage/mp/series-catalog/series.xml");
    final URI otherMediaPackage
        = URI.create("http://localhost:8080/files/mediapackage/other/series-catalog/series.xml");

    final Catalog seriesCatalog = EasyMock.createNiceMock(Catalog.class);
    EasyMock.expect(seriesCatalog.getIdentifier()).andReturn("series-catalog").anyTimes();
    final MediaPackage mp = EasyMock.createNiceMock(MediaPackage.class);
    EasyMock.expect(mp.getIdentifier()).andReturn(new IdImpl("mp")).anyTimes();
    EasyMock.expect(mp.getCatalogs((MediaPackageElementFlavor) EasyMock.anyObject()))
        .andReturn(new Catalog[] { seriesCatalog }).anyTimes();
    EasyMock.expect(mp.getElementsByFlavor(EasyMock.anyObject())).andReturn(new MediaPackageElement[0]).anyTimes();
    EasyMock.expect(mp.getAttachments((MediaPackageElementFlavor) EasyMock.anyObject()))
        .andReturn(new Attachment[0]).anyTimes();
    EasyMock.replay(mp);

    final DublinCoreCatalog series = DublinCores.read(new FileInputStream(new File(urlCatalog2)));
    final DublinCoreCatalogService dublinCoreService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dublinCoreService.load(EasyMock.anyObject())).andReturn(series).anyTimes();
    EasyMock.replay(dublinCoreService);
    service.setDublinCoreService(dublinCoreService);

    final WorkingFileRepository repository = EasyMock.createMock(WorkingFileRepository.class);
    EasyMock.expect(repository.getBaseUri()).andReturn(URI.create("http://localhost:8080/files")).anyTimes();
    EasyMock.expect(repository.getURI("mp", "series-catalog", "series.xml")).andReturn(stored).anyTimes();
    EasyMock.expect(repository.get("mp", "series-catalog"))
        .andReturn(new FileInputStream(new File(urlCatalog2))).once();
    EasyMock.replay(repository);
    service.setWorkingFileRepository(repository);

    // Stored by the ingest service: read from the working file repository, nothing is requested over HTTP
    EasyMock.expect(seriesCatalog.getURI()).andReturn(stored).anyTimes();
    EasyMock.replay(seriesCatalog);
    EasyMock.reset(httpClient);
    EasyMock.replay(httpClient);
    seriesService = EasyMock.createStrictMock(SeriesService.class);
    EasyMock.expect(seriesService.getSeries((String) EasyMock.anyObject())).andThrow(new NotFoundException()).once();
    EasyMock.expect(seriesService.updateSeries(series)).andReturn(series).once();
    EasyMock.replay(seriesService);
    service.setSeriesService(seriesService);

    Assertions.assertTrue(service.updateSeries(mp));
    EasyMock.verify(repository, httpClient, seriesService);

    // The location of another media package is not read from the working file repository but fetched
    EasyMock.reset(seriesCatalog);
    EasyMock.expect(seriesCatalog.getIdentifier()).andReturn("series-catalog").anyTimes();
    EasyMock.expect(seriesCatalog.getURI()).andReturn(otherMediaPackage).anyTimes();
    EasyMock.replay(seriesCatalog);
    EasyMock.reset(repository);
    EasyMock.expect(repository.getBaseUri()).andReturn(URI.create("http://localhost:8080/files")).anyTimes();
    EasyMock.expect(repository.getURI("mp", "series-catalog", "series.xml")).andReturn(stored).anyTimes();
    EasyMock.replay(repository);
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(
            EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
        .andReturn(httpResponse).once();
    EasyMock.replay(httpClient);
    seriesService = EasyMock.createStrictMock(SeriesService.class);
    EasyMock.expect(seriesService.getSeries((String) EasyMock.anyObject())).andThrow(new NotFoundException()).once();
    EasyMock.expect(seriesService.updateSeries(series)).andReturn(series).once();
    EasyMock.replay(seriesService);
    service.setSeriesService(seriesService);

    Assertions.assertTrue(service.updateSeries(mp));
    EasyMock.verify(repository, httpClient, seriesService);
  }

  /** A media package with a single catalog at the given location. */
  private MediaPackage mediaPackageWithCatalogAt(String location) throws Exception {
    final MediaPackage mediaPackage = service.createMediaPackage("mp");
    final Catalog catalog = CatalogImpl.fromURI(URI.create(location));
    catalog.setIdentifier("element");
    catalog.setFlavor(MediaPackageElements.EPISODE);
    mediaPackage.add(catalog);
    return mediaPackage;
  }

  /**
   * The workspace reads Opencast's own files directly if the location of an element points there, and the cleanup of
   * a workflow deletes them. A media package handed in by a user must hence not name the location of any of Opencast's
   * own files other than its own.
   */
  @Test
  public void testElementLocationsOfOtherMediaPackagesAreRefused() throws Exception {
    final WorkingFileRepository repository = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repository.getBaseUri()).andReturn(URI.create("http://files.example.org/files")).anyTimes();
    EasyMock.expect(repository.getURI("mp", "element", "file.xml"))
        .andReturn(URI.create("http://files.example.org/files/mediapackage/mp/element/file.xml")).anyTimes();
    EasyMock.replay(repository);
    service.setWorkingFileRepository(repository);

    // Its own location in the working file repository, and locations elsewhere
    for (String location : new String[] {
        "http://files.example.org/files/mediapackage/mp/element/file.xml",
        "http://www.example.org/files/mediapackage/other/element/file.xml",
        "https://www.example.org/catalog.xml",
    }) {
      service.checkElementLocations(mediaPackageWithCatalogAt(location));
    }

    for (String location : new String[] {
        // Files of another media package or element
        "http://files.example.org/files/mediapackage/other/element/file.xml",
        "http://files.example.org/files/mediapackage/mp/other/file.xml",
        "http://files.example.org/files/mediapackage/mp/element/../../other/element/file.xml",
        "http://files.example.org/files/collection/inbox/file.xml",
        // Any other endpoint of one of Opencast's own hosts, the node registered in the service registry included
        "http://files.example.org/admin-ng/users/users.json",
        "http://localhost/admin-ng/users/users.json",
        "http://LOCALHOST:80/files/mediapackage/other/element/file.xml",
        // The workspace maps these to the files of the asset manager whatever the host
        "http://www.example.org/assets/assets/other/element/0/file.xml",
        "http://www.example.org/assets%2Fassets/other/element/0/file.xml",
    }) {
      try {
        service.checkElementLocations(mediaPackageWithCatalogAt(location));
        Assertions.fail("Accepted an element located at " + location);
      } catch (IllegalArgumentException e) {
        Assertions.assertTrue(e.getMessage().contains("element"), e.getMessage());
      }
    }

    // Refused before anything is done with the media package
    try {
      service.ingest(mediaPackageWithCatalogAt("http://files.example.org/files/mediapackage/other/element/file.xml"));
      Assertions.fail("Ingested a media package with an element of another media package");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  /**
   * The elements of a media package stay where they have been stored if the media package is ingested under another
   * identifier, so they have to be checked against the identifier they have been stored under.
   */
  @Test
  public void testIngestWithIdentifierChecksStoredLocations() throws Exception {
    final String stored = "http://files.example.org/files/mediapackage/mp/element/file.xml";
    final WorkingFileRepository repository = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repository.getBaseUri()).andReturn(URI.create("http://files.example.org/files")).anyTimes();
    EasyMock.expect(repository.getURI("mp", "element", "file.xml")).andReturn(URI.create(stored)).anyTimes();
    EasyMock.expect(repository.getURI("renamed", "element", "file.xml"))
        .andReturn(URI.create("http://files.example.org/files/mediapackage/renamed/element/file.xml")).anyTimes();
    EasyMock.replay(repository);
    service.setWorkingFileRepository(repository);

    final MediaPackage mediaPackage = mediaPackageWithCatalogAt(stored);
    service.ingestWithIdentifier(mediaPackage, "renamed", null, null);
    Assertions.assertEquals("renamed", mediaPackage.getIdentifier().toString());
    Assertions.assertEquals(URI.create(stored), mediaPackage.getCatalog("element").getURI());

    // Without an identifier, the media package keeps its own
    final MediaPackage unchanged = mediaPackageWithCatalogAt(stored);
    service.ingestWithIdentifier(unchanged, null, null, null);
    Assertions.assertEquals("mp", unchanged.getIdentifier().toString());

    // The new identifier does not make the files of that media package its own
    try {
      service.ingestWithIdentifier(
          mediaPackageWithCatalogAt("http://files.example.org/files/mediapackage/renamed/element/file.xml"),
          "renamed", null, null);
      Assertions.fail("Ingested a media package with an element of the media package it is renamed to");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  private CloseableHttpResponse redirectResponse(String location) {
    final StatusLine statusLine = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(statusLine.getStatusCode()).andReturn(302).anyTimes();
    EasyMock.replay(statusLine);

    final Header header = EasyMock.createNiceMock(Header.class);
    EasyMock.expect(header.getValue()).andReturn(location).anyTimes();
    EasyMock.replay(header);

    final CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    EasyMock.expect(response.getStatusLine()).andReturn(statusLine).anyTimes();
    EasyMock.expect(response.getFirstHeader("Location")).andReturn(header).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(null).anyTimes();
    EasyMock.replay(response);
    return response;
  }

  /**
   * URI schemes are case insensitive (RFC 3986, section 3.1), so an upper case scheme must be fetched like any
   * other http URI rather than taking a different code path.
   */
  @Test
  public void testUpperCaseHttpSchemeIsFetchedAsHttp() throws Exception {
    service.testMode = false;

    MediaPackage mediaPackage = service.createMediaPackage();
    mediaPackage = service.addTrack(URI.create("HTTP://www.test.com/testfile.mov"), null, null, mediaPackage);

    Assertions.assertEquals(1, mediaPackage.getTracks().length);
  }

  @Test
  public void testContentDisposition() throws Exception {
    MediaPackage mediaPackage = null;

    mediaPackage = service.createMediaPackage();
    try {
      mediaPackage = service.addTrack(URI.create("http://www.test.com/testfile"), null, null, mediaPackage);
    } catch (Exception e) {
      Assertions.fail("Unable to read content dispostion filename: " + e.getMessage());
    }

    try {
      mediaPackage = service.addTrack(urlTrackNoFilename, null, null, mediaPackage);
      Assertions.fail("Allowed adding content without filename!");
    } catch (Exception e) {
      Assertions.assertNotNull(e);
    }
  }

  private void testAuthWhitelist(String url, String regex, boolean shouldFail, boolean shouldSendAuth,
      boolean shouldTouchMocks) throws Exception {
    customClient = EasyMock.createNiceMock(CloseableHttpClient.class);
    EasyMock.reset(httpClient);

    //There's one case (accessing the filesystem) where we *don't* expect the mocks to be used
    if (shouldTouchMocks) {
      if (shouldSendAuth) {
        EasyMock.expect(customClient.execute(EasyMock.anyObject())).andReturn(httpResponse).once();
        customClient.close();
        EasyMock.expectLastCall().once();
      } else {
        EasyMock.expect(httpClient.executeWithoutRedirects(
                EasyMock.anyObject(), EasyMock.anyObject(), EasyMock.anyBoolean()))
            .andReturn(httpResponse).once();
        httpClient.close(EasyMock.anyObject(HttpResponse.class));
        EasyMock.expectLastCall().once();
      }
    }
    EasyMock.replay(httpClient, customClient);

    //Recreate the service so we use our own, custom mocks
    service = new IngestServiceImpl() {
      @Override
      protected CloseableHttpClient getAuthedHttpClient(DnsResolver dnsResolver) {
        return customClient;
      }
    };
    setupService();

    MediaPackage mediaPackage = service.createMediaPackage();

    Dictionary<String, String> props = new Hashtable<>();
    props.put(IngestServiceImpl.DOWNLOAD_SOURCE, regex);
    props.put(IngestServiceImpl.DOWNLOAD_USER, "user");
    props.put(IngestServiceImpl.DOWNLOAD_PASSWORD, "password");

    service.updated(props);

    try {
      service.addTrack(URI.create(url), null, null, mediaPackage);
    } catch (IOException e) {
      if (!shouldFail) {
        Assertions.fail("Should not have failed!");
      }
    }
    EasyMock.verify(customClient, httpClient);
    EasyMock.reset(customClient, httpClient);
  }

  @Test
  public void testAuthWhitelist() throws Exception {
    // Test fetching something from something known to be inside the cluster. This should use the default
    // service-wide trusted client
    testAuthWhitelist("http://localhost/testfile", "", false, true, false);

    // Clear the whitelist, this should *never* send digest auth when fetching files
    testAuthWhitelist("http://www.example.org/testfile", "", false, false, true);
    // Non-matching regex
    testAuthWhitelist("http://www.example.org/testfile", "http://localhost.*", true, false, true);
    // Matching regex
    testAuthWhitelist("http://www.example.org/testfile", "http://localhost.*|http://www.example.org/.*",
        false, true, true);

    // Local filesystem should be actively rejected.  This file needs to *not* be in the resources directory
    // (look in the impl for why), and needs to be readable by the user running the test
    // NB: This is a horrible, horrible hack, but it's the only way I can think of to get *out* of test-classes.
    // If you try and ../ your way up above that getResource NPEs, as expected.
    testAuthWhitelist(getClass().getResource("./../../../../").toURI().resolve("../../pom.xml").toString(), ".*",
        true, false, false);
    // Test to ensure we can't use '..' to get around filters.  Removing the ".." works as expected, see below
    testAuthWhitelist(getClass().getResource("./../impl/IngestServiceImplTest.class").toURI().toString(), ".*",
        true, false, false);
    testAuthWhitelist(getClass().getResource("./IngestServiceImplTest.class").toURI().toString(), ".*",
        false, false, false);
  }


  @Test
  public void testSmilCreation() throws Exception {
    service.setWorkingFileRepository(new WorkingFileRepositoryImpl() {
      @Override
      public URI getBaseUri() {
        return URI.create("http://localhost:8080/files");
      }

      @Override
      public URI put(String mediaPackageID, String mediaPackageElementID, String filename, InputStream in)
              throws IOException {
        File file = new File(FileUtils.getTempDirectory(), mediaPackageElementID);
        file.deleteOnExit();
        FileUtils.write(file, IOUtils.toString(in), "UTF-8");
        return file.toURI();
      }

      @Override
      public InputStream get(String mediaPackageID, String mediaPackageElementID)
              throws NotFoundException, IOException {
        File file = new File(FileUtils.getTempDirectory(), mediaPackageElementID);
        return new FileInputStream(file);
      }
    });

    URI presenterUri = URI.create("http://localhost:8080/presenter.mp4");
    URI presenterUri2 = URI.create("http://localhost:8080/presenter2.mp4");
    URI presentationUri = URI.create("http://localhost:8080/presentation.mp4");

    MediaPackage mediaPackage = service.createMediaPackage();
    Catalog[] catalogs = mediaPackage.getCatalogs(MediaPackageElements.SMIL);
    Assertions.assertEquals(0, catalogs.length);

    mediaPackage = service.addPartialTrack(presenterUri, MediaPackageElements.PRESENTER_SOURCE_PARTIAL, 60000L,
            mediaPackage);
    mediaPackage = service.addPartialTrack(presenterUri2, MediaPackageElements.PRESENTER_SOURCE_PARTIAL, 120000L,
            mediaPackage);
    mediaPackage = service.addPartialTrack(presentationUri, MediaPackageElements.PRESENTATION_SOURCE_PARTIAL, 0L,
            mediaPackage);

    catalogs = mediaPackage.getCatalogs(MediaPackageElements.SMIL);
    Assertions.assertEquals(0, catalogs.length);

    FieldUtils.writeField(FieldUtils.getField(IngestServiceImpl.class, "skipCatalogs", true),
            service, false, true);
    service.ingest(mediaPackage);
    catalogs = mediaPackage.getCatalogs(MediaPackageElements.SMIL);
    Assertions.assertEquals(1, catalogs.length);

    Assertions.assertEquals(MimeTypes.SMIL, catalogs[0].getMimeType());
    Either<Exception, Document> eitherDoc = XmlUtil.parseNs(new InputSource(catalogs[0].getURI().toURL().openStream()));
    Assertions.assertTrue(eitherDoc.isRight());
    Document document = eitherDoc.right().value();
    Assertions.assertEquals(1, document.getElementsByTagName("par").getLength());
    Assertions.assertEquals(2, document.getElementsByTagName("seq").getLength());
    Assertions.assertEquals(2, document.getElementsByTagName("video").getLength());
    Assertions.assertEquals(1, document.getElementsByTagName("audio").getLength());
  }

  @Test
  public void testMergeScheduledMediaPackage() throws Exception {
    MediaPackage ingestMediaPackage = MediaPackageParser
            .getFromXml(IOUtils.toString(getClass().getResourceAsStream("/source-manifest-partial.xml"), "UTF-8"));

    Dictionary<String, String> properties = new Hashtable<>();
    properties.put(IngestServiceImpl.SKIP_ATTACHMENTS_KEY, "false");
    properties.put(IngestServiceImpl.SKIP_CATALOGS_KEY, "false");
    properties.put(IngestServiceImpl.ADD_ONLY_NEW_FLAVORS_KEY, "false");
    service.updated(properties);

    // skip series update with mocked dependencies
    DublinCoreCatalog dcCatalog = EasyMock.createNiceMock(DublinCoreCatalog.class);
    EasyMock.expect(dcCatalog.getFirst(EasyMock.anyObject())).andReturn(null).once();
    EasyMock.replay(dcCatalog);
    DublinCoreCatalogService dcService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dcService.load(EasyMock.anyObject())).andReturn(dcCatalog).once();
    EasyMock.replay(dcService);
    service.setDublinCoreService(dcService);

    MediaPackage mergedMediaPackage = service.ingest(ingestMediaPackage).getMediaPackage();
    Assertions.assertEquals(4, mergedMediaPackage.getTracks().length);
    Track track = mergedMediaPackage.getTrack("track-1");
    Assertions.assertEquals("/vonlya1.mov", track.getURI().toString());
    Assertions.assertEquals(4, mergedMediaPackage.getCatalogs().length);
    Assertions.assertEquals(2, mergedMediaPackage.getAttachments().length);
    Attachment attachment = mergedMediaPackage.getAttachment("cover");
    Assertions.assertEquals("attachments/cover.png", attachment.getURI().toString());

    // Validate fields
    Assertions.assertEquals(10045L, mergedMediaPackage.getDuration().doubleValue(), 0L);
    Assertions.assertEquals("t2", mergedMediaPackage.getTitle());
    Assertions.assertEquals("s2", mergedMediaPackage.getSeries());
    Assertions.assertEquals("st2", mergedMediaPackage.getSeriesTitle());
    Assertions.assertEquals("l2", mergedMediaPackage.getLicense());
    Assertions.assertEquals(1, mergedMediaPackage.getSubjects().length);
    Assertions.assertEquals("s2", mergedMediaPackage.getSubjects()[0]);
    Assertions.assertEquals(1, mergedMediaPackage.getContributors().length);
    Assertions.assertEquals("sd2", mergedMediaPackage.getContributors()[0]);
    Assertions.assertEquals(1, mergedMediaPackage.getCreators().length);
    Assertions.assertEquals("p2", mergedMediaPackage.getCreators()[0]);


  }

  @Test
  public void testOverwriteAndNoSkip() throws Exception {
    MediaPackage ingestMediaPackage = MediaPackageParser
            .getFromXml(IOUtils.toString(getClass().getResourceAsStream("/source-manifest-partial.xml"), "UTF-8"));

    // skip series update with mocked dependencies
    DublinCoreCatalog dcCatalog = EasyMock.createNiceMock(DublinCoreCatalog.class);
    EasyMock.expect(dcCatalog.getFirst(EasyMock.anyObject())).andReturn(null).anyTimes();
    EasyMock.replay(dcCatalog);
    DublinCoreCatalogService dcService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dcService.load(EasyMock.anyObject())).andReturn(dcCatalog).anyTimes();
    EasyMock.replay(dcService);
    service.setDublinCoreService(dcService);
    Dictionary<String, String> properties = new Hashtable<>();
    MediaPackage mergedMediaPackage = service.ingest(ingestMediaPackage).getMediaPackage();
    // check element skipping
    properties.put(IngestServiceImpl.SKIP_ATTACHMENTS_KEY, "true");
    properties.put(IngestServiceImpl.SKIP_CATALOGS_KEY, "true");
    properties.put(IngestServiceImpl.ADD_ONLY_NEW_FLAVORS_KEY, "true");
    service.updated(properties);
    // Existing Opencast mp has 3 catalogs and 1 attachment, the ingest mp has 4 and 2.
    mergedMediaPackage = service.ingest(ingestMediaPackage).getMediaPackage();
    Assertions.assertEquals(0, mergedMediaPackage.getCatalogs().length);
    Assertions.assertEquals(1, mergedMediaPackage.getAttachments().length);
  }

  @Test
  public void testVaryEpisodeWithOnlyNewFlavorsFalse() throws Exception {
    Dictionary<String, String> properties = new Hashtable<>();
    boolean isAddOnlyNew;
    // Test with properties and key is false
    properties.put(IngestServiceImpl.ADD_ONLY_NEW_FLAVORS_KEY, "false");
    service.updated(properties);
    // skip series update with mocked dependencies
    DublinCoreCatalog dcCatalog = EasyMock.createNiceMock(DublinCoreCatalog.class);
    EasyMock.expect(dcCatalog.getFirst(EasyMock.anyObject())).andReturn(null).once();
    EasyMock.replay(dcCatalog);
    DublinCoreCatalogService dcService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dcService.load(EasyMock.anyObject())).andReturn(dcCatalog).once();
    EasyMock.replay(dcService);
    service.setDublinCoreService(dcService);
    isAddOnlyNew = service.isAddOnlyNew;
    Assertions.assertFalse(isAddOnlyNew, "Updated overwrite property to false");
    testEpisodeUpdateNewAndExisting();
  }

  @Test
  public void testVaryEpisodeWithOnlyNewFlavorsMissingParam() throws Exception {
    Dictionary<String, String> properties = new Hashtable<>();
    boolean isAddOnlyNew;
    // Test with properties file but no overwrite param
    properties = new Hashtable<>();
    properties.put("blahblah", "blahblah");
    service.updated(properties);
    isAddOnlyNew = service.isAddOnlyNew;
    Assertions.assertTrue(isAddOnlyNew,
        "Is Add Only New defaults to true when param is not found (i.e. commented out)");

  }

  @Test
  public void testNoPropertiesEpisodeOverwriteParam() throws Exception {
    Dictionary<String, String> properties = new Hashtable<>();
    boolean isAddOnlyNew;
    properties = new Hashtable<>();
    service.updated(properties);
    isAddOnlyNew = service.isAddOnlyNew;
    Assertions.assertTrue(isAddOnlyNew, "Overwrite property defaults to true when param is commented out");
  }


  @Test
  public void testLegacyMediaPackageId() throws Exception {
    SchedulerService schedulerService = EasyMock.createNiceMock(SchedulerService.class);
    // skip series update with mocked dependencies
    DublinCoreCatalog dcCatalog = EasyMock.createNiceMock(DublinCoreCatalog.class);
    EasyMock.expect(dcCatalog.getFirst(EasyMock.anyObject())).andReturn(null).once();
    EasyMock.replay(dcCatalog);
    DublinCoreCatalogService dcService = EasyMock.createNiceMock(DublinCoreCatalogService.class);
    EasyMock.expect(dcService.load(EasyMock.anyObject())).andReturn(dcCatalog).once();
    EasyMock.replay(dcService);
    service.setDublinCoreService(dcService);
    Map<String, String> properties = new HashMap<String, String>();
    properties.put(CaptureParameters.INGEST_WORKFLOW_DEFINITION, "sample");
    properties.put("agent-name", "matterhorn-agent");
    EasyMock.expect(schedulerService.getCaptureAgentConfiguration(EasyMock.anyString())).andReturn(properties)
            .anyTimes();
    EasyMock.expect(schedulerService.getDublinCore(EasyMock.anyString()))
            .andReturn(DublinCores.read(urlCatalog1.toURL().openStream())).anyTimes();
    EasyMock.expect(schedulerService.getMediaPackage(EasyMock.anyString())).andThrow(new NotFoundException()).once();
    EasyMock.expect(schedulerService.getMediaPackage(EasyMock.anyString())).andReturn(schedulerMediaPackage).once();
    EasyMock.expect(schedulerService.getMediaPackage(EasyMock.anyString())).andThrow(new NotFoundException())
            .anyTimes();
    EasyMock.replay(schedulerService);
    service.setSchedulerService(schedulerService);

    final Capture<Map<String, String>> captureConfig = EasyMock.newCapture();
    WorkflowService workflowService = EasyMock.createNiceMock(WorkflowService.class);
    EasyMock.expect(workflowService.start(EasyMock.anyObject(WorkflowDefinition.class),
            EasyMock.anyObject(MediaPackage.class), EasyMock.capture(captureConfig)))
            .andReturn(new WorkflowInstance()).once();
    EasyMock.replay(workflowService);
    service.setWorkflowService(workflowService);

    Map<String, String> wfConfig = new HashMap<>();
    wfConfig.put(IngestServiceImpl.LEGACY_MEDIAPACKAGE_ID_KEY, "6f7a7850-3232-4719-9064-24c9bad2832f");
    service.ingest(ingestMediaPackage, null, wfConfig);
    Assertions.assertFalse(captureConfig.getValue().containsKey(IngestServiceImpl.LEGACY_MEDIAPACKAGE_ID_KEY));
  }

  /**
   * Test four cases: 1) If no config file 2) If config file but no key 3) If key and false value 4) If key and true
   * value
   *
   * @throws Exception
   */
  @Test
  public void testVarySeriesOverwriteConfiguration() throws Exception {
    boolean isAddOnlyNewSeries;
    Dictionary<String, String> properties = makeIngestProperties();

    // Test with no properties
    // NOTE: This test only works if the serivce.update() was not triggered by any previous tests
    testSeriesUpdateNewAndExisting(null);

    // Test with properties and no key
    testSeriesUpdateNewAndExisting(properties);

    // Test with properties and key is true
    isAddOnlyNewSeries = true;
    properties.put(IngestServiceImpl.ADD_ONLY_NEW_FLAVORS_KEY, String.valueOf(isAddOnlyNewSeries));
    testSeriesUpdateNewAndExisting(properties);

    // Test series overwrite key is false
    isAddOnlyNewSeries = false;
    properties.put(IngestServiceImpl.ADD_ONLY_NEW_FLAVORS_KEY, String.valueOf(isAddOnlyNewSeries));
    testSeriesUpdateNewAndExisting(properties);
  }

  @Test
  public void testFailedJobs() throws Exception {
    Assertions.assertEquals(0, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FINISHED).size());
    Assertions.assertEquals(0, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FAILED).size());
    service.addTrack(urlTrack, MediaPackageElements.PRESENTATION_SOURCE, null, service.createMediaPackage());
    Assertions.assertEquals(1, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FINISHED).size());
    Assertions.assertEquals(0, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FAILED).size());
    try {
      service.addTrack(URI.create("file//baduri"), MediaPackageElements.PRESENTATION_SOURCE, null,
              service.createMediaPackage());
    } catch (Exception e) {
      // Ignore exception
    }
    Assertions.assertEquals(1, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FINISHED).size());
    Assertions.assertEquals(1, serviceRegistry.getJobs(IngestServiceImpl.JOB_TYPE, Job.Status.FAILED).size());
  }

  @Test
  public void testInterruptedUploadIsDataFailure() throws Exception {
    useWorkingFileRepositoryReadingUploads();

    try {
      service.addTrack(brokenUpload(), "track.mp4", MediaPackageElements.PRESENTATION_SOURCE,
              service.createMediaPackage());
      Assertions.fail("The interrupted upload should have failed");
    } catch (IOException e) {
      // expected
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA), failedJobReasons);
  }

  @Test
  public void testInterruptedUploadIsDataFailureForAllUploadMethods() throws Exception {
    useWorkingFileRepositoryReadingUploads();

    final MediaPackageElementFlavor flavor = MediaPackageElements.PRESENTATION_SOURCE;
    final List<ThrowingUpload> uploads = List.of(
            () -> service.addPartialTrack(brokenUpload(), "track.mp4", flavor, 0L, service.createMediaPackage()),
            () -> service.addCatalog(brokenUpload(), "catalog.xml", flavor, service.createMediaPackage()),
            () -> service.addAttachment(brokenUpload(), "attachment.txt", flavor, service.createMediaPackage()));
    for (ThrowingUpload upload : uploads) {
      try {
        upload.run();
        Assertions.fail("The interrupted upload should have failed");
      } catch (IOException e) {
        // expected
      }
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA, Job.FailureReason.DATA, Job.FailureReason.DATA),
            failedJobReasons);
  }

  @Test
  public void testInterruptedZipUploadIsDataFailure() throws Exception {
    try {
      service.addZippedMediaPackage(brokenUpload());
      Assertions.fail("The interrupted upload should have failed");
    } catch (IngestException e) {
      // expected
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA), failedJobReasons);
  }

  @Test
  public void testFailedZipIngestRemovesMovedElements() throws Exception {
    List<String> moved = new ArrayList<>();
    List<String> deleted = new ArrayList<>();
    service.setWorkingFileRepository(new WorkingFileRepositoryImpl() {
      @Override
      public URI putInCollection(String collectionId, String fileName, InputStream in) throws IOException {
        IOUtils.toByteArray(in);
        return URI.create("http://localhost/files/collection/" + collectionId + "/" + fileName);
      }

      @Override
      public InputStream get(String mediaPackageID, String mediaPackageElementID) throws NotFoundException {
        throw new NotFoundException();
      }

      @Override
      public URI moveTo(String fromCollection, String fromFileName, String toMediaPackage, String toElement,
              String toFileName) {
        moved.add(toMediaPackage + "/" + toElement);
        return URI.create("http://localhost/files/mediapackage/" + toMediaPackage + "/" + toElement + "/" + toFileName);
      }

      @Override
      public boolean delete(String mediaPackageID, String mediaPackageElementID) {
        deleted.add(mediaPackageID + "/" + mediaPackageElementID);
        return true;
      }

      @Override
      public boolean deleteFromCollection(String collectionId, String fileName, boolean removeCollection) {
        return true;
      }
    });

    // The manifest references a second track which is not part of the zip file
    String manifest = "<mediapackage xmlns=\"http://mediapackage.opencastproject.org\" id=\"zip-test\"><media>"
        + "<track id=\"track-1\" type=\"presenter/source\"><url>a.mp4</url></track>"
        + "<track id=\"track-2\" type=\"presentation/source\"><url>missing.mp4</url></track>"
        + "</media></mediapackage>";
    ByteArrayOutputStream zip = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(zip)) {
      out.putNextEntry(new ZipEntry("a.mp4"));
      out.write("data".getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
      out.putNextEntry(new ZipEntry("manifest.xml"));
      out.write(manifest.getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }

    Assertions.assertThrows(MediaPackageException.class,
        () -> service.addZippedMediaPackage(new ByteArrayInputStream(zip.toByteArray())),
        "Ingesting a zip with a missing element should have failed");
    Assertions.assertEquals(List.of("zip-test/track-1"), moved);
    Assertions.assertEquals(moved, deleted);
  }

  @Test
  public void testStorageFailureIsNoDataFailure() throws Exception {
    service.setWorkingFileRepository(new WorkingFileRepositoryImpl() {
      @Override
      public URI put(String mediaPackageID, String mediaPackageElementID, String filename, InputStream in)
              throws IOException {
        IOUtils.toByteArray(in);
        throw new IOException("No space left on device");
      }
    });

    try {
      service.addTrack(new ByteArrayInputStream("data".getBytes()), "track.mp4",
              MediaPackageElements.PRESENTATION_SOURCE, service.createMediaPackage());
      Assertions.fail("The failing storage should have failed the ingest");
    } catch (IOException e) {
      // expected
    }
    Assertions.assertEquals(List.of(Job.FailureReason.NONE), failedJobReasons);
  }

  @Test
  public void testUnreachableMediaUriIsDataFailure() throws Exception {
    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(EasyMock.anyObject(HttpGet.class), EasyMock.anyObject(),
            EasyMock.anyBoolean()))
            .andThrow(new TrustedHttpClientException(new NoRouteToHostException("No route to host"))).anyTimes();
    EasyMock.replay(httpClient);

    try {
      service.addTrack(URI.create("https://user:secret@example.org/media/track.mp4?token=secret"),
              MediaPackageElements.PRESENTATION_SOURCE, null, service.createMediaPackage());
      Assertions.fail("Adding a track from an unreachable host should have failed");
    } catch (MediaFetchException e) {
      Assertions.assertEquals("https://example.org/media/track.mp4", e.getSource());
      Assertions.assertFalse(e.getMessage().contains("secret"));
      Assertions.assertTrue(e.getMessage().contains("No route to host"));
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA), failedJobReasons);
  }

  @Test
  public void testMediaUriWithErrorResponseIsDataFailureForAllUrlMethods() throws Exception {
    respondWith(404, null);

    final MediaPackageElementFlavor flavor = MediaPackageElements.PRESENTATION_SOURCE;
    final URI uri = URI.create("https://example.org/missing.mp4");
    final List<ThrowingUpload> downloads = List.of(
            () -> service.addTrack(uri, flavor, null, service.createMediaPackage()),
            () -> service.addPartialTrack(uri, flavor, 0L, service.createMediaPackage()),
            () -> service.addCatalog(uri, flavor, null, service.createMediaPackage()),
            () -> service.addAttachment(uri, flavor, null, service.createMediaPackage()));
    for (ThrowingUpload download : downloads) {
      try {
        download.run();
        Assertions.fail("Adding content which cannot be fetched should have failed");
      } catch (MediaFetchException e) {
        Assertions.assertTrue(e.getMessage().contains("404"));
      }
    }
    Assertions.assertEquals(Collections.nCopies(4, Job.FailureReason.DATA), failedJobReasons);
  }

  @Test
  public void testInterruptedDownloadIsDataFailure() throws Exception {
    useWorkingFileRepositoryReadingUploads();
    respondWith(200, brokenUpload());

    try {
      service.addTrack(URI.create("https://example.org/track.mp4"), MediaPackageElements.PRESENTATION_SOURCE, null,
              service.createMediaPackage());
      Assertions.fail("The interrupted download should have failed");
    } catch (MediaFetchException e) {
      // expected
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA), failedJobReasons);
  }

  @Test
  public void testStorageFailureOfDownloadIsNoDataFailure() throws Exception {
    service.setWorkingFileRepository(new WorkingFileRepositoryImpl() {
      @Override
      public URI put(String mediaPackageID, String mediaPackageElementID, String filename, InputStream in)
              throws IOException {
        IOUtils.toByteArray(in);
        throw new IOException("No space left on device");
      }
    });
    respondWith(200, new ByteArrayInputStream("data".getBytes()));

    try {
      service.addTrack(URI.create("https://example.org/track.mp4"), MediaPackageElements.PRESENTATION_SOURCE, null,
              service.createMediaPackage());
      Assertions.fail("The failing storage should have failed the ingest");
    } catch (IOException e) {
      Assertions.assertFalse(e instanceof MediaFetchException);
    }
    Assertions.assertEquals(List.of(Job.FailureReason.NONE), failedJobReasons);
  }

  @Test
  public void testMediaUriWithoutFilenameIsDataFailure() throws Exception {
    respondWith(200, new ByteArrayInputStream("data".getBytes()));

    try {
      service.addTrack(URI.create("https://example.org/track"), MediaPackageElements.PRESENTATION_SOURCE, null,
              service.createMediaPackage());
      Assertions.fail("Adding content without filename should have failed");
    } catch (MediaFetchException e) {
      // expected
    }
    Assertions.assertEquals(List.of(Job.FailureReason.DATA), failedJobReasons);
  }

  /** Makes the default HTTP client answer every request with the given status code and content */
  private void respondWith(int statusCode, InputStream content) throws Exception {
    StatusLine statusLine = EasyMock.createMock(StatusLine.class);
    EasyMock.expect(statusLine.getStatusCode()).andReturn(statusCode).anyTimes();
    HttpEntity entity = EasyMock.createMock(HttpEntity.class);
    EasyMock.expect(entity.getContent()).andReturn(content).anyTimes();
    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    EasyMock.expect(response.getStatusLine()).andReturn(statusLine).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(entity).anyTimes();
    EasyMock.replay(statusLine, entity, response);

    EasyMock.reset(httpClient);
    EasyMock.expect(httpClient.executeWithoutRedirects(EasyMock.anyObject(HttpGet.class), EasyMock.anyObject(),
            EasyMock.anyBoolean())).andReturn(response).anyTimes();
    EasyMock.replay(httpClient);
  }

  /** Makes the working file repository read all of an upload, like the real one does */
  private void useWorkingFileRepositoryReadingUploads() {
    service.setWorkingFileRepository(new WorkingFileRepositoryImpl() {
      @Override
      public URI put(String mediaPackageID, String mediaPackageElementID, String filename, InputStream in)
              throws IOException {
        IOUtils.toByteArray(in);
        return urlTrack;
      }
    });
  }

  @FunctionalInterface
  private interface ThrowingUpload {
    void run() throws Exception;
  }

  /** An upload of which the client goes away half way through */
  private static InputStream brokenUpload() {
    return new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("Idle timeout expired: 30000/30000 ms");
      }
    };
  }

  private void testEpisodeUpdateNewAndExisting() throws Exception {
    boolean isAddOnlyNew = service.isAddOnlyNew;
    MediaPackage partialIngestMediaPackage = MediaPackageParser
            .getFromXml(IOUtils.toString(getClass().getResourceAsStream("/source-manifest-partial.xml"), "UTF-8"));

    WorkflowInstance instance = service.ingest(partialIngestMediaPackage);

    MediaPackage mergedMediaPackage = instance.getMediaPackage();
    Assertions.assertEquals(4, mergedMediaPackage.getTracks().length);
    Track track = mergedMediaPackage.getTrack("track-1");
    Assertions.assertEquals("/vonlya1.mov", track.getURI().toString());
    // Existing mp has 3 catalogs 1 attachments, ingest mp has 4 and 2.
    Assertions.assertEquals(4, mergedMediaPackage.getCatalogs().length);
    Assertions.assertEquals(2, mergedMediaPackage.getAttachments().length);
    Attachment attachment = mergedMediaPackage.getAttachment("cover");

    // The live pub is always omitted, regardless of state of isAddOnlyNew
    Publication[] pubs = this.schedulerMediaPackage.getPublications();
    Assertions.assertEquals(1, pubs.length, "Pub is part of asset managed mediapackage");
    Publication[] pubs2 = mergedMediaPackage.getPublications();
    Assertions.assertEquals(0, pubs2.length, "Pub is not added back into ingested mediapackage");

    // Validate fields
    if (!isAddOnlyNew) { // overwrite
      Assertions.assertEquals("attachments/cover.png", attachment.getURI().toString());
      Assertions.assertEquals("t2", mergedMediaPackage.getTitle());
      Assertions.assertEquals("t2", mergedMediaPackage.getTitle());
      Assertions.assertEquals("s2", mergedMediaPackage.getSeries());
      Assertions.assertEquals("st2", mergedMediaPackage.getSeriesTitle());
      Assertions.assertEquals("l2", mergedMediaPackage.getLicense());
      Assertions.assertEquals(1, mergedMediaPackage.getSubjects().length);
      Assertions.assertEquals("s2", mergedMediaPackage.getSubjects()[0]);
      Assertions.assertEquals(1, mergedMediaPackage.getContributors().length);
      Assertions.assertEquals("sd2", mergedMediaPackage.getContributors()[0]);
      Assertions.assertEquals(1, mergedMediaPackage.getCreators().length);
      Assertions.assertEquals("p2", mergedMediaPackage.getCreators()[0]);

    } else { // no overwrite
      Assertions.assertEquals("/cover.png", attachment.getURI().toString());
      Assertions.assertEquals("t1", mergedMediaPackage.getTitle());
      Assertions.assertEquals("t1", mergedMediaPackage.getTitle());
      Assertions.assertEquals("s1", mergedMediaPackage.getSeries());
      Assertions.assertEquals("st1", mergedMediaPackage.getSeriesTitle());
      Assertions.assertEquals("l1", mergedMediaPackage.getLicense());
      Assertions.assertEquals(1, mergedMediaPackage.getSubjects().length);
      Assertions.assertEquals("s1", mergedMediaPackage.getSubjects()[0]);
      Assertions.assertEquals(1, mergedMediaPackage.getContributors().length);
      Assertions.assertEquals("sd1", mergedMediaPackage.getContributors()[0]);
      Assertions.assertEquals(1, mergedMediaPackage.getCreators().length);
      Assertions.assertEquals("p1", mergedMediaPackage.getCreators()[0]);
    }

    Assertions.assertEquals(10045L, mergedMediaPackage.getDuration().doubleValue(), 0L);

  }

  /**
   * Utility to set the default required properties
   *
   * @return default properties
   */
  private Dictionary<String, String> makeIngestProperties() {
    Dictionary<String, String> properties = new Hashtable<>();
    String downloadPassword = "CHANGE_ME";
    String downloadSource = "http://localhost";
    String downloadUser = "opencast_system_account";

    properties.put(IngestServiceImpl.DOWNLOAD_PASSWORD, downloadPassword);
    properties.put(IngestServiceImpl.DOWNLOAD_SOURCE, downloadSource);
    properties.put(IngestServiceImpl.DOWNLOAD_USER, downloadUser);

    return properties;
  }

  /**
   * Test method for {@link org.opencastproject.ingest.impl.IngestServiceImpl#updateSeries(
   * org.opencastproject.mediapackage.MediaPackage)}
   */
  private void testSeriesUpdateNewAndExisting(Dictionary<String, String> properties) throws Exception {

    // default expectation for series overwrite
    boolean isUpdateSeries = IngestServiceImpl.DEFAULT_ALLOW_SERIES_MODIFICATIONS;

    if (properties != null) {
      service.updated(properties);
      try {
        boolean testForValue = Boolean.parseBoolean(properties.get(IngestServiceImpl.MODIFY_OPENCAST_SERIES_KEY)
            .trim());
        isUpdateSeries = testForValue;
      } catch (Exception e) {
        // If key or value not found or not boolean, use the default overwrite expectation
      }
    }
    Catalog dcCatalog = EasyMock.createNiceMock(Catalog.class);
    EasyMock.expect(dcCatalog.getIdentifier()).andReturn("series-xacml").anyTimes();
    // The catalog is served by the mocked HTTP client, only http(s) locations are fetched
    EasyMock.expect(dcCatalog.getURI()).andReturn(URI.create("http://www.example.org/series.xml")).anyTimes();
    EasyMock.replay(dcCatalog);
    MediaPackage mp = EasyMock.createNiceMock(MediaPackage.class);
    EasyMock.expect(mp.getCatalogs((MediaPackageElementFlavor) EasyMock.anyObject()))
        .andReturn(Arrays.array(dcCatalog)).anyTimes();
    EasyMock.expect(mp.getAttachments(EasyMock.anyObject()))
        .andReturn(Arrays.array()).anyTimes();
    EasyMock.expect(mp.getElementsByFlavor(EasyMock.anyObject()))
        .andReturn(Arrays.array()).anyTimes();
    EasyMock.replay(mp);

    // Get test series dublin core for the mock return value
    File catalogFile = new File(urlCatalog2);
    if (!catalogFile.exists() || !catalogFile.canRead()) {
      throw new Exception("Unable to access test catalog " + urlCatalog2.getPath());
    }
    FileInputStream in = new FileInputStream(catalogFile);
    DublinCoreCatalog series = DublinCores.read(in);
    IOUtils.closeQuietly(in);

    // Set dublinCore service to return test dublin core
    DublinCoreCatalogService dublinCoreService = org.easymock.EasyMock.createNiceMock(DublinCoreCatalogService.class);
    org.easymock.EasyMock.expect(dublinCoreService.load(EasyMock.anyObject())).andReturn(series).anyTimes();
    org.easymock.EasyMock.replay(dublinCoreService);
    service.setDublinCoreService(dublinCoreService);

    // Test with mock found series
    seriesService = EasyMock.createNiceMock(SeriesService.class);
    EasyMock.expect(seriesService.getSeries((String) EasyMock.anyObject())).andReturn(series).once();
    EasyMock.expect(seriesService.updateSeries(series)).andReturn(series).once();
    EasyMock.replay(seriesService);
    service.setSeriesService(seriesService);

    // This is true or false depending on the isAddOnlyNew value
    Assertions.assertEquals(isUpdateSeries,
            service.updateSeries(mp), "Desire to update series is " + isUpdateSeries + ".");

    // Test with mock not found exception
    EasyMock.reset(seriesService);
    EasyMock.expect(seriesService.updateSeries(series)).andReturn(series).once();
    EasyMock.expect(seriesService.getSeries((String) EasyMock.anyObject())).andThrow(new NotFoundException()).once();
    EasyMock.replay(seriesService);

    service.setSeriesService(seriesService);

    // This should be true, i.e. create new series, in all cases
    Assertions.assertEquals(true, service.updateSeries(mp), "Always create a new series catalog.");
  }

}
