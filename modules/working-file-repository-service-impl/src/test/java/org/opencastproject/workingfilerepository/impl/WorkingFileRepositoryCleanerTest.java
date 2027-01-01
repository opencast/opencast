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

package org.opencastproject.workingfilerepository.impl;

import org.opencastproject.workingfilerepository.api.WorkingFileRepository;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

public class WorkingFileRepositoryCleanerTest {

  /**
   * The media package cleanup must not depend on a collections list. With no
   * collections configured, cleaning up still has to remove old media
   * packages, and must not touch any collection.
   */
  @Test
  public void testCleanupWithoutCollections() throws Exception {
    WorkingFileRepository repo = EasyMock.createMock(WorkingFileRepository.class);
    EasyMock.expect(repo.cleanupOldFilesFromMediaPackage(100)).andReturn(true).once();
    EasyMock.replay(repo);

    WorkingFileRepositoryCleaner cleaner = new WorkingFileRepositoryCleaner(repo, 86400, 100, List.of());
    try {
      // The Quartz scheduler must actually start with an empty collections
      // list; calling cleanup() directly would not prove that.
      Assertions.assertTrue(cleaner.isSchedulerActive());
      cleaner.cleanup();
    } finally {
      cleaner.shutdown();
    }

    EasyMock.verify(repo);
  }

  @Test
  public void testCleanupWithNullCollections() throws Exception {
    WorkingFileRepository repo = EasyMock.createMock(WorkingFileRepository.class);
    EasyMock.expect(repo.cleanupOldFilesFromMediaPackage(100)).andReturn(true).once();
    EasyMock.replay(repo);

    WorkingFileRepositoryCleaner cleaner = new WorkingFileRepositoryCleaner(repo, 86400, 100, null);
    try {
      Assertions.assertTrue(cleaner.isSchedulerActive());
      cleaner.cleanup();
    } finally {
      cleaner.shutdown();
    }

    EasyMock.verify(repo);
  }

  /**
   * The opt-out is the period or the max age, not the collections list:
   * values &lt;= 0 must keep the scheduler from starting at all.
   */
  @Test
  public void testSchedulerStaysOffWhenPeriodOrMaxAgeOptOut() throws Exception {
    WorkingFileRepository repo = EasyMock.createMock(WorkingFileRepository.class);
    EasyMock.replay(repo);

    Assertions.assertFalse(new WorkingFileRepositoryCleaner(repo, 0, 100, List.of()).isSchedulerActive());
    Assertions.assertFalse(new WorkingFileRepositoryCleaner(repo, -1, 100, List.of()).isSchedulerActive());
    Assertions.assertFalse(new WorkingFileRepositoryCleaner(repo, 86400, 0, List.of()).isSchedulerActive());
    Assertions.assertFalse(new WorkingFileRepositoryCleaner(repo, 86400, -1, List.of()).isSchedulerActive());

    EasyMock.verify(repo);
  }

  /**
   * End to end with real files and no collections configured: a media
   * package file older than the max age is deleted, a newer one is kept,
   * and an old file in a collection that is not listed stays untouched.
   */
  @Test
  public void testCleanupDeletesOldMediaPackageFilesWithoutCollections(@TempDir Path root) throws Exception {
    Path oldMediaFile = Paths.get(root.toString(), WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX,
        "old-media-package", "old-element", "old.mp4");
    Path newMediaFile = Paths.get(root.toString(), WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX,
        "new-media-package", "new-element", "new.mp4");
    Path unlistedCollectionFile = Paths.get(root.toString(), WorkingFileRepository.COLLECTION_PATH_PREFIX,
        "unlisted-collection", "old.zip");
    for (Path file : List.of(oldMediaFile, newMediaFile, unlistedCollectionFile)) {
      Files.createDirectories(file.getParent());
      Files.writeString(file, "synthetic test file");
    }
    FileTime tenDaysAgo = FileTime.from(Instant.now().minus(Duration.ofDays(10)));
    Files.setLastModifiedTime(oldMediaFile, tenDaysAgo);
    Files.setLastModifiedTime(unlistedCollectionFile, tenDaysAgo);

    WorkingFileRepositoryImpl repo = new WorkingFileRepositoryImpl();
    repo.rootDirectory = root.toString();

    WorkingFileRepositoryCleaner cleaner = new WorkingFileRepositoryCleaner(repo, 86400, 2, List.of());
    try {
      Assertions.assertTrue(cleaner.isSchedulerActive());
      cleaner.cleanup();
    } finally {
      cleaner.shutdown();
    }

    Assertions.assertFalse(Files.exists(oldMediaFile), "old media package file should have been deleted");
    Assertions.assertTrue(Files.exists(newMediaFile), "new media package file must be kept");
    Assertions.assertTrue(Files.exists(unlistedCollectionFile),
        "files in collections that are not listed must not be deleted");
  }
}
