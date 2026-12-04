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
package org.opencastproject.transcription.ibmwatson;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.assetmanager.api.AssetManager;
import org.opencastproject.assetmanager.api.Snapshot;
import org.opencastproject.assetmanager.util.Workflows;
import org.opencastproject.kernel.mail.SmtpService;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilder;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.serviceregistry.api.IncidentService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryInMemoryImpl;
import org.opencastproject.systems.OpencastConstants;
import org.opencastproject.transcription.api.TranscriptionServiceException;
import org.opencastproject.transcription.ibmwatson.IBMWatsonTranscriptionService.WorkflowDispatcher;
import org.opencastproject.transcription.persistence.TranscriptionDatabaseImpl;
import org.opencastproject.transcription.persistence.TranscriptionJobControl;
import org.opencastproject.transcription.persistence.TranscriptionProviderControl;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.workflow.api.ConfiguredWorkflow;
import org.opencastproject.workflow.api.WorkflowDatabaseException;
import org.opencastproject.workflow.api.WorkflowDefinition;
import org.opencastproject.workflow.api.WorkflowDefinitionImpl;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowService;
import org.opencastproject.workspace.api.Workspace;

import org.apache.http.HttpEntity;
import org.apache.http.HttpStatus;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.impl.client.CloseableHttpClient;
import org.easymock.Capture;
import org.easymock.EasyMock;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.ComponentContext;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.Dictionary;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class IBMWatsonTranscriptionServiceTest {
  private static final String MP_ID = "mpId1";
  private static final String TRACK_ID = "audioTrack1";
  private static final String JOB_ID = "jobId1";
  private static final long TRACK_DURATION = 60000;
  private static final Date DATE_EXPECTED = null;
  private static final String PULLED_TRANSCRIPTION_FILE = "pulled_transcription.json";
  private static final String PULLED_TRANSCRIPTION_ERROR_FILE = "pulled_transcription_error.json";
  private static final String PUSHED_TRANSCRIPTION_FILE = "pushed_transcription.json";
  private static final String COMPLETE_WITH_ERROR_FILE = "complete_with_error.json";
  private static final String IN_PROGRESS_JOB = "in_progress_job.json";
  private static final String WAITING_JOB = "waiting_job.json";
  private static final String WATSON_URL = "https://test.stream.watsonplatform.net/speech-to-text/api";
  private static final String API_KEY = "test-api-key";
  private static final String RETRY_WORKFLOW = "retry-workflow";
  private static final String PROVIDER = "IBM Watson";
  private static final long PROVIDER_ID = 1;

  private CloseableHttpClient httpClient;
  private MediaPackage mediaPackage;
  private JSONParser jsonParser = new JSONParser();
  private File audioFile;

  private IBMWatsonTranscriptionService service;
  private TranscriptionDatabaseImpl database;
  private Workspace workspace;
  private AssetManager assetManager;
  private WorkflowService wfService;
  private JaxbOrganization org;
  private SmtpService smtpService;
  private Dictionary<String, Object> props = new Hashtable<String, Object>();
  private ComponentContext cc;

  @BeforeEach
  public void setUp() throws Exception {
    MediaPackageBuilder builder = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder();

    URI mediaPackageURI = IBMWatsonTranscriptionServiceTest.class.getResource("/mp.xml").toURI();
    mediaPackage = builder.loadFromXml(mediaPackageURI.toURL().openStream());

    URI audioUrl = IBMWatsonTranscriptionServiceTest.class.getResource("/audio.ogg").toURI();
    audioFile = new File(audioUrl);

    props.put(IBMWatsonTranscriptionService.ENABLED_CONFIG, "true");
    props.put(IBMWatsonTranscriptionService.IBM_WATSON_API_KEY_CONFIG, API_KEY);
    props.put(IBMWatsonTranscriptionService.IBM_WATSON_SERVICE_URL_CONFIG, WATSON_URL);
    props.put(IBMWatsonTranscriptionService.COMPLETION_CHECK_BUFFER_CONFIG, 0);
    props.put(IBMWatsonTranscriptionService.MAX_PROCESSING_TIME_CONFIG, 0);
    props.put(IBMWatsonTranscriptionService.NOTIFICATION_EMAIL_CONFIG, "anyone@opencast.org");

    cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getProperties()).andReturn(props).anyTimes();
    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bc.getProperty(OpencastConstants.SERVER_URL_PROPERTY)).andReturn("http://THIS_SERVER");
    EasyMock.expect(bc.getProperty("org.opencastproject.security.digest.user")).andReturn("matterhorn_system_account");
    EasyMock.expect(cc.getBundleContext()).andReturn(bc).anyTimes();

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    Map<String, String> orgProps = new HashMap<String, String>();
    orgProps.put(IBMWatsonTranscriptionService.ADMIN_URL_PROPERTY, "http://ADMIN_SERVER");
    org = new JaxbOrganization(DefaultOrganization.DEFAULT_ORGANIZATION_ID,
            DefaultOrganization.DEFAULT_ORGANIZATION_NAME, null, DefaultOrganization.DEFAULT_ORGANIZATION_ADMIN,
            DefaultOrganization.DEFAULT_ORGANIZATION_ANONYMOUS, orgProps);
    User user = new JaxbUser("admin", null, "test", org, new JaxbRole(SecurityConstants.GLOBAL_ADMIN_ROLE, org));
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();
    EasyMock.expect(securityService.getUser()).andReturn(user).anyTimes();

    OrganizationDirectoryService orgDirectory = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(orgDirectory.getOrganization((String) EasyMock.anyObject())).andReturn(org).anyTimes();
    UserDirectoryService userDirectory = EasyMock.createNiceMock(UserDirectoryService.class);
    EasyMock.expect(userDirectory.loadUser("admin")).andReturn(user).anyTimes();

    IncidentService incident = EasyMock.createNiceMock(IncidentService.class);

    smtpService = EasyMock.createNiceMock(SmtpService.class);
    smtpService.send((String) EasyMock.anyObject(), (String) EasyMock.anyObject(), (String) EasyMock.anyObject());
    EasyMock.expectLastCall().once();

    EasyMock.replay(bc, cc, securityService, orgDirectory, userDirectory, incident, smtpService);

    // Mocks for WorkflowDispatcher test
    assetManager = EasyMock.createNiceMock(AssetManager.class);
    wfService = EasyMock.createNiceMock(WorkflowService.class);

    workspace = EasyMock.createNiceMock(Workspace.class);

    // Database
    database = new TranscriptionDatabaseImpl() {
      @Override
      public TranscriptionProviderControl findIdByProvider(String provider) {
        return new TranscriptionProviderControl(PROVIDER_ID, PROVIDER);
      }
    };
    database.setEntityManagerFactory(newEntityManagerFactory("org.opencastproject.transcription.persistence"));
    database.setDBSessionFactory(getDbSessionFactory());
    database.activate(null);

    httpClient = EasyMock.createNiceMock(CloseableHttpClient.class);
    service = new IBMWatsonTranscriptionService() {
      @Override
      protected CloseableHttpClient makeHttpClient() {
        return httpClient;
      }
    };
    ServiceRegistry serviceRegistry = new ServiceRegistryInMemoryImpl(service, securityService, userDirectory,
            orgDirectory, incident);
    service.setOrganizationDirectoryService(orgDirectory);
    service.setSecurityService(securityService);
    service.setServiceRegistry(serviceRegistry);
    service.setUserDirectoryService(userDirectory);
    service.setWorkspace(workspace);
    service.setDatabase(database);
    service.setAssetManager(assetManager);
    service.setWorkflowService(wfService);
    service.setSmtpService(smtpService);
  }

  @AfterEach
  public void tearDown() throws Exception {
  }

  @Test
  public void testRegisterCallback200() throws Exception {
    service.activate(cc);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status);
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK);
    EasyMock.replay(response, status);

    Capture<HttpPost> capturedPost = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedPost), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response);
    EasyMock.replay(httpClient);

    service.registerCallback();
    Assertions.assertTrue(service.isCallbackAlreadyRegistered());
    Assertions.assertEquals(
            WATSON_URL + "/v1/register_callback?callback_url=http://ADMIN_SERVER/transcripts/watson/results",
            capturedPost.getValue().getURI().toString());
  }

  @Test
  public void testRegisterCallback201() throws Exception {
    service.activate(cc);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status);
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_CREATED);
    EasyMock.replay(response, status);

    Capture<HttpPost> capturedPost = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedPost), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response);
    EasyMock.replay(httpClient);

    service.registerCallback();
    Assertions.assertTrue(service.isCallbackAlreadyRegistered());
    Assertions.assertEquals(
            WATSON_URL + "/v1/register_callback?callback_url=http://ADMIN_SERVER/transcripts/watson/results",
            capturedPost.getValue().getURI().toString());
  }

  @Test
  public void testRegisterCallbackErrors() throws Exception {
    service.activate(cc);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_BAD_REQUEST).anyTimes();
    EasyMock.replay(response, status);

    EasyMock.expect(httpClient.execute(EasyMock.anyObject(HttpPost.class), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    service.registerCallback();
    Assertions.assertFalse(service.isCallbackAlreadyRegistered());
  }

  @Test
  public void testCreateRecognitionsJob() throws Exception {
    service.activate(cc);

    EasyMock.expect(workspace.get(EasyMock.anyObject(URI.class))).andReturn(audioFile);
    EasyMock.replay(workspace);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(new ByteArrayInputStream(new String("{\"id\": \"" + JOB_ID
            + "\", \"status\": \"waiting\", \"url\": \"" + WATSON_URL + "/v1/recognitions/"
            + JOB_ID + "\"}").getBytes(StandardCharsets.UTF_8)));

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_CREATED).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpPost> capturedPost = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedPost), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    service.createRecognitionsJob(MP_ID, mediaPackage.getTrack("audioTrack1"));
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions?inactivity_timeout=-1&timestamps=true&smart_formatting=true"
            + "&user_token=" + MP_ID + "&callback_url=http://ADMIN_SERVER"
            + "/transcripts/watson/results&events=recognitions.completed_with_results,recognitions.failed",
            capturedPost.getValue().getURI().toString());
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
  }

  @Test
  public void testCreateRecognitionsJobErrors() throws Exception {
    assertThrows(TranscriptionServiceException.class, () -> {
      service.activate(cc);

      EasyMock.expect(workspace.get(EasyMock.anyObject(URI.class))).andReturn(audioFile);
      EasyMock.replay(workspace);

      CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
      StatusLine status = EasyMock.createNiceMock(StatusLine.class);
      EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
      EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_CREATED).once(); // register callback
      EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_SERVICE_UNAVAILABLE).once();
      EasyMock.replay(response, status);

      Capture<HttpPost> capturedPost = Capture.newInstance();
      EasyMock.expect(httpClient.execute(EasyMock.capture(capturedPost), EasyMock.anyObject(HttpClientContext.class)))
              .andReturn(response).anyTimes();
      EasyMock.replay(httpClient);

      service.createRecognitionsJob(MP_ID, mediaPackage.getTrack("audioTrack1"));
    });
  }

  @Test
  public void testTranscriptionDone() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PUSHED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    JSONObject obj = (JSONObject) jsonParser.parse(new InputStreamReader(stream));

    Capture<String> capturedCollection = Capture.newInstance();
    Capture<String> capturedFileName = Capture.newInstance();
    EasyMock.expect(workspace.putInCollection(EasyMock.capture(capturedCollection), EasyMock.capture(capturedFileName),
            EasyMock.anyObject(InputStream.class))).andReturn(new URI("http://anything"));
    EasyMock.replay(workspace);

    long before = System.currentTimeMillis();
    service.transcriptionDone(MP_ID, obj);
    long after = System.currentTimeMillis();
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.TranscriptionComplete.name(), job.getStatus());
    Assertions.assertNotNull(job.getDateCompleted());
    Assertions.assertTrue(before <= job.getDateCompleted().getTime() && job.getDateCompleted().getTime() <= after);
    // Check if results were saved into a collection
    Assertions.assertEquals(IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION, capturedCollection.getValue());
    Assertions.assertEquals(JOB_ID + ".json", capturedFileName.getValue());
  }

  @Test
  public void testTranscriptionError() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PUSHED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    JSONObject obj = (JSONObject) jsonParser.parse(new InputStreamReader(stream));

    service.transcriptionError(MP_ID, obj);
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.name(), job.getStatus());
    Assertions.assertNull(job.getDateCompleted());

    EasyMock.verify(smtpService);
  }

  @Test
  public void testTranscriptionErrorWithMaxAttempts() throws Exception {
    props.put(IBMWatsonTranscriptionService.MAX_ATTEMPTS_CONFIG, 2);
    props.put(IBMWatsonTranscriptionService.RETRY_WORKLFOW_CONFIG, RETRY_WORKFLOW);
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PUSHED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    JSONObject obj = (JSONObject) jsonParser.parse(new InputStreamReader(stream));

    service.transcriptionError(MP_ID, obj);
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Retry.name(), job.getStatus());
    Assertions.assertNull(job.getDateCompleted());
  }

  @Test
  public void testTranscriptionErrorMaxAttemptsExceeded() throws Exception {
    props.put(IBMWatsonTranscriptionService.MAX_ATTEMPTS_CONFIG, 2);
    props.put(IBMWatsonTranscriptionService.RETRY_WORKLFOW_CONFIG, RETRY_WORKFLOW);
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PUSHED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, "another_job", TranscriptionJobControl.Status.Error.name(),
            TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    JSONObject obj = (JSONObject) jsonParser.parse(new InputStreamReader(stream));

    service.transcriptionError(MP_ID, obj);
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.name(), job.getStatus());
    Assertions.assertNull(job.getDateCompleted());

    EasyMock.verify(smtpService);
  }

  @Test
  public void testTranscriptionCompleteWithError() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + COMPLETE_WITH_ERROR_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    JSONObject obj = (JSONObject) jsonParser.parse(new InputStreamReader(stream));

    service.transcriptionDone(MP_ID, obj);
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.name(), job.getStatus());
    Assertions.assertNull(job.getDateCompleted());

    EasyMock.verify(smtpService);
  }

  @Test
  public void testGetAndSaveJobResults() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PULLED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    Capture<String> capturedCollection = Capture.newInstance();
    Capture<String> capturedFileName = Capture.newInstance();
    EasyMock.expect(workspace.putInCollection(EasyMock.capture(capturedCollection), EasyMock.capture(capturedFileName),
            EasyMock.anyObject(InputStream.class))).andReturn(new URI("http://anything"));
    EasyMock.replay(workspace);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    long before = System.currentTimeMillis();
    service.getAndSaveJobResults(JOB_ID);
    long after = System.currentTimeMillis();
    // Check if correct url was invoked
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID,
            capturedGet.getValue().getURI().toString());
    // Check if status and date in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.TranscriptionComplete.name(), job.getStatus());
    Assertions.assertNotNull(job.getDateCompleted());
    Assertions.assertTrue(before <= job.getDateCompleted().getTime() && job.getDateCompleted().getTime() <= after);
    // Check if results were saved into a collection
    Assertions.assertEquals(IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION, capturedCollection.getValue());
    Assertions.assertEquals(JOB_ID + ".json", capturedFileName.getValue());
  }

  @Test
  public void testGetAndSaveJobResultsError404() throws Exception {
    service.activate(cc);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_NOT_FOUND).anyTimes();
    EasyMock.replay(response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    try {
      service.getAndSaveJobResults(JOB_ID);
    } catch (TranscriptionServiceException e) {
      Assertions.assertEquals(404, e.getCode());
      return;
    }
    Assertions.fail("TranscriptionServiceException not thrown");
  }

  @Test
  public void testGetAndSaveJobResultsError503() throws Exception {
    assertThrows(TranscriptionServiceException.class, () -> {
      service.activate(cc);

      CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
      StatusLine status = EasyMock.createNiceMock(StatusLine.class);
      EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
      EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_SERVICE_UNAVAILABLE).anyTimes();
      EasyMock.replay(response, status);

      Capture<HttpGet> capturedGet = Capture.newInstance();
      EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
              .andReturn(response).anyTimes();
      EasyMock.replay(httpClient);

      service.getAndSaveJobResults(JOB_ID);
    });
  }

  @Test
  public void testGetGeneratedTranscriptionNoJobId() throws Exception {
    service.activate(cc);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID, "audioTrack2", "jobId2",
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.updateJobControl(JOB_ID, TranscriptionJobControl.Status.TranscriptionComplete.name());

    URI uri = new URI("http://ADMIN_SERVER/collection/" + IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION + "/"
            + JOB_ID + ".json");
    EasyMock.expect(workspace.getCollectionURI(IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION, JOB_ID + ".json"))
            .andReturn(uri);
    EasyMock.expect(workspace.get(uri)).andReturn(null); // Doesn't matter what is returned
    EasyMock.replay(workspace);

    MediaPackageElement mpe = service.getGeneratedTranscription(MP_ID, null, Track.TYPE);
    Assertions.assertEquals("captions", mpe.getFlavor().getType());
    Assertions.assertEquals("ibm-watson-json", mpe.getFlavor().getSubtype());
    Assertions.assertEquals(uri.toString(), mpe.getURI().toString());
  }

  @Test
  public void testGetGeneratedTranscriptionNotInWorkspace() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PULLED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    URI uri = new URI("http://ADMIN_SERVER/collection/" + IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION + "/"
            + JOB_ID + ".json");
    EasyMock.expect(workspace.getCollectionURI(IBMWatsonTranscriptionService.TRANSCRIPT_COLLECTION, JOB_ID + ".json"))
            .andReturn(uri);
    EasyMock.expect(workspace.get(uri)).andThrow(new NotFoundException());
    EasyMock.expect(workspace.putInCollection(EasyMock.anyObject(String.class), EasyMock.anyObject(String.class),
            EasyMock.anyObject(InputStream.class))).andReturn(uri);
    EasyMock.replay(workspace);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    EasyMock.expect(httpClient.execute(EasyMock.anyObject(HttpGet.class), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    MediaPackageElement mpe = service.getGeneratedTranscription(MP_ID, JOB_ID, Track.TYPE);
    Assertions.assertEquals("captions", mpe.getFlavor().getType());
    Assertions.assertEquals("ibm-watson-json", mpe.getFlavor().getSubtype());
    Assertions.assertEquals(uri.toString(), mpe.getURI().toString());
  }

  private Capture<Set<String>> mockAssetManagerAndWorkflow(String wfDefId, boolean wfStarted)
          throws NotFoundException, WorkflowDatabaseException {
    // Mocks for query, result, etc
    Snapshot snapshot = EasyMock.createNiceMock(Snapshot.class);
    EasyMock.expect(snapshot.getOrganizationId()).andReturn(org.getId());
    EasyMock.expect(assetManager.getLatestSnapshot(EasyMock.anyString())).andReturn(Optional.of(snapshot)).anyTimes();

    EasyMock.replay(snapshot, assetManager);

    Capture<Set<String>> capturedMpIds = Capture.newInstance();
    WorkflowDefinition wfDef = new WorkflowDefinitionImpl();
    EasyMock.expect(wfService.getWorkflowDefinitionById(wfDefId)).andReturn(wfDef);
    List<WorkflowInstance> wfList = new ArrayList<WorkflowInstance>();
    if (wfStarted) {
      wfList.add(new WorkflowInstance());
    }
    Workflows wfs = EasyMock.createNiceMock(Workflows.class);
    EasyMock.expect(wfs.applyWorkflowToLatestVersion(EasyMock.capture(capturedMpIds),
            EasyMock.anyObject(ConfiguredWorkflow.class))).andReturn(wfList);
    service.setWfUtil(wfs);

    EasyMock.replay(wfService, wfs);

    return capturedMpIds;
  }

  @Test
  public void testWorkflowDispatcherRunTranscriptionCompletedState() throws Exception {
    service.activate(cc);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl("mpId2", "audioTrack2", "jobId2",
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.updateJobControl(JOB_ID, TranscriptionJobControl.Status.TranscriptionComplete.name());

    Capture<Set<String>> capturedMpIds
        = mockAssetManagerAndWorkflow(IBMWatsonTranscriptionService.DEFAULT_WF_DEF, true);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if only one mp has a workflow created for it
    Assertions.assertEquals(1, capturedMpIds.getValue().size());
    // And if it was the correct one
    Assertions.assertEquals(MP_ID, capturedMpIds.getValue().iterator().next());
    // Check if status in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Closed.name(), job.getStatus());
  }

  @Test
  public void testWorkflowDispatcherRunProgressState() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + PULLED_TRANSCRIPTION_FILE);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), 0, DATE_EXPECTED, PROVIDER);
    database.storeJobControl("mpId2", "audioTrack2", "jobId2",
        TranscriptionJobControl.Status.InProgress.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    EasyMock.expect(workspace.putInCollection(EasyMock.anyObject(String.class), EasyMock.anyObject(String.class),
            EasyMock.anyObject(InputStream.class))).andReturn(new URI("http://anything"));
    EasyMock.replay(workspace);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response);
    EasyMock.replay(httpClient);

    Capture<Set<String>> capturedMpIds
        = mockAssetManagerAndWorkflow(IBMWatsonTranscriptionService.DEFAULT_WF_DEF, true);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID,
            capturedGet.getValue().getURI().toString());
    // Check if only one mp has a workflow created for it
    Assertions.assertEquals(1, capturedMpIds.getValue().size());
    // And if it was the correct one
    Assertions.assertEquals(MP_ID, capturedMpIds.getValue().iterator().next());
    // Check if status in db was updated
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Closed.name(), job.getStatus());
  }

  @Test
  public void testWorkflowDispatcherFailedState() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class
            .getResourceAsStream("/" + PULLED_TRANSCRIPTION_ERROR_FILE);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), 0, DATE_EXPECTED, PROVIDER);

    EasyMock.replay(workspace);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID, capturedGet.getValue().getURI().toString());

    // Check if the job status was updated and email was sent
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.toString(), j.getStatus());
    EasyMock.verify(smtpService);
  }

  @Test
  public void testWorkflowDispatcherJobNotFound() throws Exception {
    service.activate(cc);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_NOT_FOUND).anyTimes();
    EasyMock.replay(response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), 0, DATE_EXPECTED, PROVIDER);

    EasyMock.replay(workspace);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID,
            capturedGet.getValue().getURI().toString());

    // Check if the job status was updated and email was sent
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(TranscriptionJobControl.Status.Canceled.toString(), j.getStatus());
    EasyMock.verify(smtpService);
  }

  @Test
  public void testWorkflowDispatcherJobInProgressTooLong() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + IN_PROGRESS_JOB);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), 0, DATE_EXPECTED, PROVIDER);

    EasyMock.replay(workspace);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID,
            capturedGet.getValue().getURI().toString());

    // Check if the job status was updated and email was sent
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.toString(), j.getStatus());
    EasyMock.verify(smtpService);
  }

  @Test
  public void testWorkflowDispatcherJobInProgressTooLongWithMaxAttempts() throws Exception {
    props.put(IBMWatsonTranscriptionService.MAX_ATTEMPTS_CONFIG, 2);
    props.put(IBMWatsonTranscriptionService.RETRY_WORKLFOW_CONFIG, RETRY_WORKFLOW);
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + IN_PROGRESS_JOB);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.InProgress.name(), 0, DATE_EXPECTED, PROVIDER);
    Capture<Set<String>> capturedMpIds = mockAssetManagerAndWorkflow(RETRY_WORKFLOW, true);

    EasyMock.replay(workspace);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID, capturedGet.getValue().getURI().toString());

    // Check if the job status was updated and email was sent
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.toString(), j.getStatus());
  }

  @Test
  public void testWorkflowDispatcherJobWaitingTooLong() throws Exception {
    service.activate(cc);

    InputStream stream = IBMWatsonTranscriptionServiceTest.class.getResourceAsStream("/" + WAITING_JOB);

    HttpEntity httpEntity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(httpEntity.getContent()).andReturn(stream);

    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    StatusLine status = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(response.getStatusLine()).andReturn(status).anyTimes();
    EasyMock.expect(response.getEntity()).andReturn(httpEntity).anyTimes();
    EasyMock.expect(status.getStatusCode()).andReturn(HttpStatus.SC_OK).anyTimes();
    EasyMock.replay(httpEntity, response, status);

    Capture<HttpGet> capturedGet = Capture.newInstance();
    EasyMock.expect(httpClient.execute(EasyMock.capture(capturedGet), EasyMock.anyObject(HttpClientContext.class)))
            .andReturn(response).anyTimes();
    EasyMock.replay(httpClient);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, TranscriptionJobControl.Status.InProgress.name(), 0,
            DATE_EXPECTED, PROVIDER);

    EasyMock.replay(workspace);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if it called the external service to get the results
    Assertions.assertEquals(WATSON_URL + "/v1/recognitions/" + JOB_ID, capturedGet.getValue().getURI().toString());

    // Check if the job status was updated and email was sent
    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.toString(), j.getStatus());
    EasyMock.verify(smtpService);
  }

  @Test
  public void testWorkflowDispatcherRetry() throws Exception {
    props.put(IBMWatsonTranscriptionService.MAX_ATTEMPTS_CONFIG, 2);
    props.put(IBMWatsonTranscriptionService.RETRY_WORKLFOW_CONFIG, RETRY_WORKFLOW);
    service.activate(cc);

    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID,
        TranscriptionJobControl.Status.Retry.name(), TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    Capture<Set<String>> capturedMpIds = mockAssetManagerAndWorkflow(RETRY_WORKFLOW, true);

    WorkflowDispatcher dispatcher = service.new WorkflowDispatcher();
    dispatcher.run();

    // Check if mp has a workflow created for it
    Assertions.assertEquals(1, capturedMpIds.getValue().size());
    Assertions.assertEquals(MP_ID, capturedMpIds.getValue().iterator().next());
    // Check if status of retry job in db was updated to error
    TranscriptionJobControl job = database.findByJob(JOB_ID);
    Assertions.assertNotNull(job);
    Assertions.assertEquals(TranscriptionJobControl.Status.Error.name(), job.getStatus());
  }

}
