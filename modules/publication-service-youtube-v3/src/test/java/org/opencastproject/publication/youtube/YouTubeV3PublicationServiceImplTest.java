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

package org.opencastproject.publication.youtube;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.expectLastCall;
import static org.easymock.EasyMock.replay;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.publication.youtube.auth.ClientCredentials;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.serviceregistry.api.HostRegistration;
import org.opencastproject.serviceregistry.api.HostRegistrationInMemory;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.workspace.api.Workspace;

import com.google.api.client.googleapis.json.GoogleJsonError;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;
import com.google.api.services.youtube.model.Playlist;
import com.google.api.services.youtube.model.PlaylistItem;
import com.google.api.services.youtube.model.Video;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Dictionary;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;

public class YouTubeV3PublicationServiceImplTest {

  private YouTubeV3PublicationServiceImpl service;
  private YouTubeAPIVersion3Service youTubeService;
  private OrganizationDirectoryService orgDirectory;
  private SecurityService security;
  private ServiceRegistry registry;
  private UserDirectoryService userDirectoryService;
  private Workspace workspace;

  @TempDir
  private File testFolder;

  @BeforeEach
  public void before() throws Exception {
    youTubeService = createMock(YouTubeAPIVersion3Service.class);
    youTubeService.initialize(anyObject(ClientCredentials.class));
    expectLastCall();
    orgDirectory = createMock(OrganizationDirectoryService.class);
    security = createMock(SecurityService.class);
    registry = createMock(ServiceRegistry.class);
    List<HostRegistration> hosts = new LinkedList<HostRegistration>();
    HostRegistration host = new HostRegistrationInMemory("localhost", "localhost", "AllInOne", 1.0F, 1, 1024L);
    hosts.add(host);
    expect(registry.getHostRegistrations()).andReturn(hosts).anyTimes();
    userDirectoryService = createMock(UserDirectoryService.class);
    workspace = createMock(Workspace.class);
    //
    service = new YouTubeV3PublicationServiceImpl(youTubeService);
    service.setOrganizationDirectoryService(orgDirectory);
    service.setSecurityService(security);
    service.setServiceRegistry(registry);
    service.setUserDirectoryService(userDirectoryService);
    service.setWorkspace(workspace);
  }

  @Test
  public void testPublishNewPlaylist() throws Exception {
    final File baseDir = new File(this.getClass().getResource("/mediapackage").toURI());
    final String xml = FileUtils.readFileToString(new File(baseDir, "manifest.xml"));
    final MediaPackage mediaPackage = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder()
        .loadFromXml(xml);
    //
    expect(youTubeService.getMyPlaylistByTitle(mediaPackage.getTitle())).andReturn(null).once();
    expect(youTubeService.createPlaylist(mediaPackage.getSeriesTitle(), null,
      YouTubeAPIVersion3Service.PrivacyStatus.PUBLIC, mediaPackage.getSeries()))
      .andReturn(new Playlist()).once();
    expect(youTubeService.addVideoToMyChannel(anyObject(VideoUpload.class))).andReturn(new Video()).once();
    expect(youTubeService.addPlaylistItem(anyObject(String.class), anyObject(String.class)))
      .andReturn(new PlaylistItem()).once();

    expect(registry.createJob(anyObject(String.class), anyObject(String.class), anyObject(List.class),
          anyObject(Float.class))).andReturn(new JobImpl()).once();
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);
    service.updated(getServiceProperties());
    service.publish(mediaPackage, mediaPackage.getTracks()[0], null, null);
  }

  private static Job jobWithOperationAndArgs(final String operation, final String... args) {
    final JobImpl job = new JobImpl();
    job.setOperation(operation);
    job.setArguments(Arrays.asList(args));
    return job;
  }

  private static GoogleJsonResponseException googleJsonResponseException(final int statusCode, final String reason)
          throws IOException {
    final HttpResponseException.Builder builder =
        new HttpResponseException.Builder(statusCode, "error", new HttpHeaders());
    final GoogleJsonError details = new GoogleJsonError();
    details.setCode(statusCode);
    if (reason != null) {
      final GoogleJsonError.ErrorInfo errorInfo = new GoogleJsonError.ErrorInfo();
      errorInfo.setReason(reason);
      details.setErrors(Collections.singletonList(errorInfo));
    }
    return new GoogleJsonResponseException(builder, details);
  }

  @Test
  public void testProcessPlaylistOperationFailsWhenServiceNotInitialized() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(false);
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    try {
      service.process(jobWithOperationAndArgs("CreatePlaylist", "title", "description", "public"));
      fail("Expected a ServiceRegistryException because the YouTube service is not configured");
    } catch (ServiceRegistryException e) {
      assertTrue(e.getCause() instanceof IllegalStateException);
    }
  }

  @Test
  public void testProcessCreatePlaylistDefaultsPrivacyStatusToUnlisted() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.createPlaylistWithPrivacyStatus("title", "", "unlisted"))
        .andReturn(new Playlist().setId("PL1"));
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals("PL1", service.process(jobWithOperationAndArgs("CreatePlaylist", "title", "", "")));
  }

  @Test
  public void testProcessCreatePlaylistRejectsInvalidPrivacyStatus() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    try {
      service.process(jobWithOperationAndArgs("CreatePlaylist", "title", "", "bogus"));
      fail("Expected a ServiceRegistryException because the privacy status is invalid");
    } catch (ServiceRegistryException e) {
      assertTrue(e.getCause() instanceof IllegalArgumentException);
      assertTrue(e.getCause().getMessage().contains("privacyStatus must be one of"));
    }
  }

  @Test
  public void testProcessCreatePlaylistAcceptsValidPrivacyStatus() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.createPlaylistWithPrivacyStatus("title", "description", "PUBLIC"))
        .andReturn(new Playlist().setId("PL2"));
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals("PL2", service.process(jobWithOperationAndArgs("CreatePlaylist", "title", "description", "PUBLIC")));
  }

  @Test
  public void testProcessRemovePlaylistItemReturnsFalseWhenNotPresent() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.removeVideoFromPlaylist("PL1", "V1")).andReturn(false);
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals("false", service.process(jobWithOperationAndArgs("RemovePlaylistItem", "PL1", "V1")));
  }

  @Test
  public void testProcessRemovePlaylistItemReturnsTrueWhenRemoved() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.removeVideoFromPlaylist("PL1", "V1")).andReturn(true);
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals("true", service.process(jobWithOperationAndArgs("RemovePlaylistItem", "PL1", "V1")));
  }

  @Test
  public void testProcessRemovePlaylistItemReturnsNullWhenPlaylistNotFound() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.removeVideoFromPlaylist("PL1", "V1"))
        .andThrow(googleJsonResponseException(404, "notFound"));
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals(null, service.process(jobWithOperationAndArgs("RemovePlaylistItem", "PL1", "V1")));
  }

  @Test
  public void testProcessRemovePlaylistItemPropagatesNonNotFoundError() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.removeVideoFromPlaylist("PL1", "V1"))
        .andThrow(googleJsonResponseException(500, "backendError"));
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    try {
      service.process(jobWithOperationAndArgs("RemovePlaylistItem", "PL1", "V1"));
      fail("Expected the non-404 error to propagate instead of being swallowed");
    } catch (ServiceRegistryException e) {
      assertTrue(e.getCause() instanceof GoogleJsonResponseException);
    }
  }

  @Test
  public void testAddPlaylistItemRetriesTransientConflictThenSucceeds() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.findPlaylistItem("PL1", "V1")).andReturn(null);
    expect(youTubeService.addPlaylistItem("PL1", "V1"))
        .andThrow(googleJsonResponseException(409, "conflict"))
        .andReturn(new PlaylistItem().setId("PI1"));
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    assertEquals("false|PI1", service.process(jobWithOperationAndArgs("AddPlaylistItem", "PL1", "V1")));
  }

  @Test
  public void testAddPlaylistItemDoesNotRetryNonTransientConflict() throws Exception {
    expect(youTubeService.isInitialized()).andReturn(true);
    expect(youTubeService.findPlaylistItem("PL1", "V1")).andReturn(null);
    expect(youTubeService.addPlaylistItem("PL1", "V1"))
        .andThrow(googleJsonResponseException(409, "quotaExceeded")).once();
    replay(youTubeService, orgDirectory, security, registry, userDirectoryService, workspace);

    try {
      service.process(jobWithOperationAndArgs("AddPlaylistItem", "PL1", "V1"));
      fail("Expected a non-transient conflict to fail on the first attempt");
    } catch (ServiceRegistryException e) {
      assertTrue(e.getCause() instanceof GoogleJsonResponseException);
    }
  }

  private Dictionary getServiceProperties() throws IOException {
    final Properties p = new Properties();
    YouTubeUtils.put(p, YouTubeKey.credentialDatastore, "credentialDatastore");
    final String absolutePath = UnitTestUtils.getMockClientSecretsFile("clientId",
        newFile(testFolder, "client-secrets-youtube-v3.json")).getAbsolutePath();
    YouTubeUtils.put(p, YouTubeKey.clientSecretsV3, absolutePath);
    YouTubeUtils.put(p, YouTubeKey.dataStore, "dataStore");
    YouTubeUtils.put(p, YouTubeKey.keywords, "foo");
    YouTubeUtils.put(p, YouTubeKey.defaultPlaylist, "foo");
    YouTubeUtils.put(p, YouTubeKey.makeVideosPrivate, "true");
    // maxFieldLength is optional so we skip
    return p;
  }

  private static File newFile(File parent, String child) throws IOException {
    File result = new File(parent, child);
    result.createNewFile();
    return result;
  }

}
