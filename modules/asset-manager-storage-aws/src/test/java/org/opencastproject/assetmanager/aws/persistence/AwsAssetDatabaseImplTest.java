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

package org.opencastproject.assetmanager.aws.persistence;

import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.assetmanager.api.storage.StoragePath;
import org.opencastproject.assetmanager.impl.VersionImpl;
import org.opencastproject.util.PathSupport;

import com.mchange.v2.c3p0.ComboPooledDataSource;
import com.mchange.v2.c3p0.DataSources;

import org.apache.commons.io.FileUtils;
import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.ComponentContext;

import java.io.File;
import java.sql.SQLException;
import java.util.List;
import java.util.TreeSet;

public class AwsAssetDatabaseImplTest {

  private ComboPooledDataSource pooledDataSource;
  private String storage;

  private ComponentContext cc;

  private AwsAssetDatabaseImpl database;

  private static final String ORG = "org";
  private static final String MP_ID = "abcd";
  private static final String ASSET1_ID = "efgh";
  private static final String ASSET2_ID = "ijkl";
  private static final String AWS_VERSION_1 = "mnop";
  private static final String AWS_VERSION_2 = "qrst";

  @BeforeEach
  public void setUp() throws Exception {
    long currentTime = System.currentTimeMillis();
    storage = PathSupport.concat("target", "db" + currentTime + ".h2.db");

    BundleContext bc = EasyMock.createNiceMock(BundleContext.class);
    cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getBundleContext()).andReturn(bc).anyTimes();
    EasyMock.replay(bc, cc);

    database = new AwsAssetDatabaseImpl();
    database.setEntityManagerFactory(newEntityManagerFactory(AwsAssetDatabaseImpl.PERSISTENCE_UNIT));
    database.setDBSessionFactory(getDbSessionFactory());
    database.activate(cc);
  }

  @AfterEach
  public void tearDown() throws SQLException {
    database.deactivate(cc);
    DataSources.destroy(pooledDataSource);
    FileUtils.deleteQuietly(new File(storage));
  }

  @Test
  public void testStoreMapping() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    AwsAssetMapping mapping = database.findMapping(path);
    Assertions.assertNotNull(mapping);
    Assertions.assertEquals("archive_path/" + ASSET1_ID, mapping.getObjectKey());
    Assertions.assertEquals(AWS_VERSION_1, mapping.getObjectVersion());
    Assertions.assertNull(mapping.getDeletionDate());
  }

  @Test
  public void testDeleteMapping() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    AwsAssetMapping mapping = database.findMapping(path);
    Assertions.assertNotNull(mapping);

    database.deleteMapping(path);
    // Mapping row is not deleted, but findMapping should not find it
    mapping = database.findMapping(path);
    Assertions.assertNull(mapping);
    // Mapping should have its deletion date set
    List<AwsAssetMapping> mappings = database.findAllByMediaPackage(MP_ID);
    Assertions.assertEquals(1, mappings.size());
    Assertions.assertNotNull(mappings.get(0).getDeletionDate());
  }

  @Test
  public void testFindMapping() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    AwsAssetMapping mapping = database.findMapping(path);
    Assertions.assertNotNull(mapping);
    Assertions.assertEquals("archive_path/" + ASSET1_ID, mapping.getObjectKey());
    Assertions.assertEquals(AWS_VERSION_1, mapping.getObjectVersion());
    Assertions.assertNull(mapping.getDeletionDate());
  }

  @Test
  public void testFindMappingByKey() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // Store another mapping with the same key (logic hard-link to existing file)
    path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET2_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    List<AwsAssetMapping> mappings = database.findMappingsByKey("archive_path/" + ASSET1_ID);
    Assertions.assertEquals(2, mappings.size());
    AwsAssetMapping m1 = mappings.get(0);
    AwsAssetMapping m2 = mappings.get(1);
    Assertions.assertTrue(
        (ASSET1_ID.equals(m1.getMediaPackageElementId()) && ASSET2_ID.equals(m2.getMediaPackageElementId()))
            || (ASSET2_ID.equals(m1.getMediaPackageElementId()) && ASSET1_ID.equals(m2.getMediaPackageElementId())));
  }

  @Test
  public void testFindMappingByMediaPackageAndVersion() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // Another version of the SAME asset (same checksum)
    path = new StoragePath(ORG, MP_ID, new VersionImpl(2L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // One more version
    path = new StoragePath(ORG, MP_ID, new VersionImpl(3L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    // Search by media package, version 2
    path = new StoragePath(ORG, MP_ID, new VersionImpl(2L), null);

    List<AwsAssetMapping> mappings = database.findMappingsByMediaPackageAndVersion(path);
    Assertions.assertEquals(1, mappings.size());
    Assertions.assertEquals(2L, mappings.get(0).getVersion().longValue());
  }

  @Test
  public void testFindMappingByMediaPackageNoVersion() throws Exception {
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // Another version
    path = new StoragePath(ORG, MP_ID, new VersionImpl(2L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // One more version
    path = new StoragePath(ORG, MP_ID, new VersionImpl(3L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    // Search by media package, any version
    path = new StoragePath(ORG, MP_ID, null, null);

    List<AwsAssetMapping> mappings = database.findMappingsByMediaPackageAndVersion(path);
    Assertions.assertEquals(3, mappings.size());
    // Store versions found in order
    TreeSet<Long> versions = new TreeSet<Long>();
    versions.add(mappings.get(0).getVersion());
    versions.add(mappings.get(1).getVersion());
    versions.add(mappings.get(2).getVersion());
    Assertions.assertEquals(3, versions.size());
    long count = 1;
    for (long v : versions) {
      Assertions.assertEquals(count++, v);
    }
  }

  // public List<AwsAssetMapping> findAllByMediaPackage(String mpId) throws AwsAssetDatabaseException {
  @Test
  public void testFindAllByMediaPackage() throws Exception {
    // Store an asset
    StoragePath path1 = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET1_ID);
    database.storeMapping(path1, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // Store another asset
    StoragePath path2 = new StoragePath(ORG, MP_ID, new VersionImpl(1L), ASSET2_ID);
    database.storeMapping(path2, "archive_path/" + ASSET2_ID, AWS_VERSION_2);
    // Another version of the asset 1 (same checksum)
    StoragePath path = new StoragePath(ORG, MP_ID, new VersionImpl(2L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);
    // One more version
    path = new StoragePath(ORG, MP_ID, new VersionImpl(3L), ASSET1_ID);
    database.storeMapping(path, "archive_path/" + ASSET1_ID, AWS_VERSION_1);

    // Delete version 1
    database.deleteMapping(path1);
    database.deleteMapping(path2);

    // Search by media package
    List<AwsAssetMapping> mappings = database.findAllByMediaPackage(MP_ID);
    // Deleted assets should also be returned
    Assertions.assertEquals(4, mappings.size());
  }
}
