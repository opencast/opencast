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

package org.opencastproject.event.handler;

import static org.easymock.EasyMock.anyBoolean;
import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.expect;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.opencastproject.assetmanager.api.AssetManager;
import org.opencastproject.assetmanager.api.Snapshot;
import org.opencastproject.assetmanager.api.Version;
import org.opencastproject.job.api.Job;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.CatalogImpl;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilder;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.message.broker.api.assetmanager.AssetManagerItem;
import org.opencastproject.oaipmh.persistence.OaiPmhDatabase;
import org.opencastproject.oaipmh.persistence.Query;
import org.opencastproject.oaipmh.persistence.SearchResult;
import org.opencastproject.oaipmh.persistence.SearchResultItem;
import org.opencastproject.publication.api.OaiPmhPublicationService;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.workspace.api.Workspace;

import org.easymock.Capture;
import org.easymock.EasyMock;
import org.easymock.EasyMockExtension;
import org.easymock.EasyMockSupport;
import org.easymock.Mock;
import org.easymock.MockType;
import org.easymock.TestSubject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.osgi.framework.BundleContext;

import java.net.URI;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * This class contains some tests for the {@link OaiPmhUpdatedEventHandler}.
 */
@ExtendWith(EasyMockExtension.class)
public class OaiPmhUpdatedEventHandlerTest extends EasyMockSupport {

  private static final String MEDIA_PACKAGE_TITLE = "test.mediapackage.title";
  private static final String OAIPMH_REPOSITORY = "test.oaipmh.repository";
  private static final String SYSTEM_ACCOUNT = "opencast_system_account";
  private static final MediaPackageBuilder MP_BUILDER = MediaPackageBuilderFactory.newInstance()
      .newMediaPackageBuilder();

  @TestSubject
  private OaiPmhUpdatedEventHandler cut = new OaiPmhUpdatedEventHandler();

  // Dependencies of class under test
  @Mock
  private AssetManager assetManagerMock;
  @Mock
  private SecurityService securityServiceMock;
  @Mock
  private Workspace workspace;
  @Mock
  private OaiPmhDatabase oaiPmhDatabaseMock;
  @Mock
  private OaiPmhPublicationService oaiPmhPublicationService;

  private Capture<User> adminUserCapture;
  private Capture<Query> queryCapture;
  private Capture<String> orgIdCapture;
  private Capture<String> mpIdCapture;
  private Capture<String> snapshotVersionCapture;

  @BeforeEach
  public void setup() throws Exception {
    BundleContext bundleContextMock = EasyMock.createNiceMock(BundleContext.class);
    expect(bundleContextMock.getProperty("org.opencastproject.security.digest.user"))
        .andReturn(SYSTEM_ACCOUNT).anyTimes();
    EasyMock.replay(bundleContextMock);

    Map<String, Object> props = new HashMap<>();
    props.put(OaiPmhUpdatedEventHandler.CFG_PROPAGATE_EPISODE, "true");
    props.put(OaiPmhUpdatedEventHandler.CFG_FLAVORS, "dublincore/*,security/*");
    props.put(OaiPmhUpdatedEventHandler.CFG_TAGS, "archive");
    cut.updated(bundleContextMock, props);

    expect(workspace.read(anyObject())).andAnswer(() -> getClass().getResourceAsStream("/episode.xml")).anyTimes();
  }

  /**
   * Tests "normal" behavior, where the media package contains at least one element with the given flavor and tags
   */
  @Test
  public void testHandleEvent() throws Exception {
    Catalog episodeCatalog = CatalogImpl.newInstance();
    episodeCatalog.setURI(URI.create("/episode.xml"));
    episodeCatalog.setFlavor(MediaPackageElementFlavor.parseFlavor("dublincore/episode"));
    episodeCatalog.addTag("archive");
    MediaPackage updatedMp = createMediaPackage(episodeCatalog);

    // these are the interactions we expect with the asset manager
    mockAssetManager(updatedMp);

    // these are the interactions we expect with the security service
    mockSecurityService();

    // these are the interactions we expect for the OAI-PMH database
    mockOaiPmhDatabase();

    Capture<MediaPackage> mpCapture = Capture.newInstance();
    Capture<String> repositoryCapture = Capture.newInstance();
    Capture<Set<String>> flavorsCapture = Capture.newInstance();
    Capture<Set> tagsCapture = Capture.newInstance();
    expect(oaiPmhPublicationService.updateMetadata(capture(mpCapture), capture(repositoryCapture),
            capture(flavorsCapture), capture(tagsCapture), anyBoolean()))
            .andAnswer(() -> mock(Job.class)).times(1);

    replayAll();

    cut.handleEvent(createSnapshot(updatedMp));

    assertEquals(updatedMp.getIdentifier().toString(), mpCapture.getValue().getIdentifier().toString());
    assertEquals(OAIPMH_REPOSITORY, repositoryCapture.getValue());
    Assertions.assertNotNull(flavorsCapture.getValue());
    Assertions.assertTrue(flavorsCapture.getValue().contains("dublincore/*"));
    Assertions.assertTrue(flavorsCapture.getValue().contains("security/*"));
    Assertions.assertTrue(tagsCapture.getValue().contains("archive"));
    Assertions.assertTrue(snapshotVersionCapture.hasCaptured());
    Assertions.assertEquals("3", snapshotVersionCapture.getValue());
  }

  /**
   * Tests if publishing to OAI-PMH is skipped, if the episode is not known by OAI-PMH.
   */
  @Test
  public void testEpisodeNotKnownByOaiPmh() throws Exception {
    Catalog episodeCatalog = CatalogImpl.newInstance();
    episodeCatalog.setURI(URI.create("/episode.xml"));
    episodeCatalog.setFlavor(MediaPackageElementFlavor.parseFlavor("dublincore/episode"));
    episodeCatalog.addTag("archive");
    MediaPackage updatedMp = createMediaPackage(episodeCatalog);

    // these are the interactions we expect with the asset manager
    mockAssetManager(updatedMp);
    // these are the interactions we expect with the security service
    mockSecurityService();

    // mock the OAI-PMH database
    SearchResult searchResultMock = mock(MockType.NICE, SearchResult.class);
    expect(searchResultMock.getItems()).andReturn(Collections.EMPTY_LIST).anyTimes();
    queryCapture = Capture.newInstance();
    expect(oaiPmhDatabaseMock.search(capture(queryCapture))).andReturn(searchResultMock);

    replayAll();

    cut.handleEvent(createSnapshot(updatedMp));

    // the OAI-PMH publication service should not be called as the media package isn't mocked in the OAI-PMH database
    verifyAll();
  }

  /**
   * The media package does not contains elements with the configured tag, the publication should be skipped
   */
  @Test
  public void testNoElementsWithGivenFlavorAndTags() throws Exception {
    Catalog episodeCatalog = CatalogImpl.newInstance();
    episodeCatalog.setURI(URI.create("/episode.xml"));
    episodeCatalog.setFlavor(MediaPackageElementFlavor.parseFlavor("dublincore/episode"));
    // the episode catalog isn't tagged with archive
    MediaPackage updatedMp = createMediaPackage();

    // these are the interactions we expect with the asset manager
    mockAssetManager(updatedMp);
    // these are the interactions we expect with the security service
    mockSecurityService();

    replayAll();

    cut.handleEvent(createSnapshot(updatedMp));

    // the OAI-PMH publication service should not be called as the media package isn't mocked in the OAI-PMH database
    verifyAll();
  }

  /**
   * The media package does not contains any elements, the publication should be skipped
   */
  @Test
  public void testNoElementsForPublishing() throws Exception {
    MediaPackage updatedMp = createMediaPackage();

    // these are the interactions we expect with the asset manager
    mockAssetManager(updatedMp);
    // these are the interactions we expect with the security service
    mockSecurityService();

    replayAll();

    cut.handleEvent(createSnapshot(updatedMp));

    // the OAI-PMH publication service should not be called as the media package isn't mocked in the OAI-PMH database
    verifyAll();
  }

  private AssetManagerItem.TakeSnapshot createSnapshot(MediaPackage mediaPackage) throws Exception {
    AccessControlList acl = new AccessControlList();
    AssetManagerItem.TakeSnapshot result = AssetManagerItem.add(workspace, mediaPackage, acl, 3L, new Date());
    return result;
  }

  private MediaPackage createMediaPackage(MediaPackageElement... elements) throws MediaPackageException {
    MediaPackage result = MP_BUILDER.createNew();
    result.setTitle(MEDIA_PACKAGE_TITLE);
    for (MediaPackageElement mpe : elements) {
      result.add(mpe);
    }
    return result;
  }

  private void mockAssetManager(MediaPackage mediaPackage) {
    snapshotVersionCapture = EasyMock.newCapture();
    expect(assetManagerMock.toVersion(capture(snapshotVersionCapture))).andReturn(Optional.of(mock(Version.class)));
    Snapshot snapshot = mock(Snapshot.class);
    expect(snapshot.getMediaPackage()).andReturn(mediaPackage);
    expect(assetManagerMock.getSnapshotByMpIdOrgIdAndVersion(EasyMock.anyString(), EasyMock.anyString(),
        EasyMock.anyObject()))
        .andReturn(Optional.of(snapshot)).anyTimes();
  }

  private void mockSecurityService() {
    Organization organization = new DefaultOrganization();
    User user = mock(User.class);
    expect(user.getOrganization()).andReturn(organization).anyTimes();
    adminUserCapture = Capture.newInstance();
    expect(securityServiceMock.getUser()).andReturn(user);
    expect(securityServiceMock.getOrganization()).andReturn(organization);
    securityServiceMock.setUser(capture(adminUserCapture));
    securityServiceMock.setUser(user);
    securityServiceMock.setOrganization(organization);
  }

  private void mockOaiPmhDatabase() {
    SearchResult searchResultMock = mock(MockType.NICE, SearchResult.class);
    SearchResultItem searchResultItemMock = mock(MockType.NICE, SearchResultItem.class);
    expect(searchResultMock.getItems()).andReturn(Collections.singletonList(searchResultItemMock)).anyTimes();
    expect(searchResultItemMock.getRepository()).andReturn(OAIPMH_REPOSITORY).anyTimes();
    queryCapture = Capture.newInstance();
    expect(oaiPmhDatabaseMock.search(capture(queryCapture))).andReturn(searchResultMock);
  }
}
