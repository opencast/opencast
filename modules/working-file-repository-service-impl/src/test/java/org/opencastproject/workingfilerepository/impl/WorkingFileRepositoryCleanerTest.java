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
import org.junit.jupiter.api.Test;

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
      cleaner.cleanup();
    } finally {
      cleaner.shutdown();
    }

    EasyMock.verify(repo);
  }
}
