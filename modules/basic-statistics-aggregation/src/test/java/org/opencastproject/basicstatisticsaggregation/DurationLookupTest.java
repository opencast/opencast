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

package org.opencastproject.basicstatisticsaggregation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.User;
import org.opencastproject.util.NotFoundException;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;

import java.util.Optional;

/** A failed or successful lookup (unknown item, down index, ...) must not re-hit the index on every call. */
public class DurationLookupTest {

  @Test
  public void failedLookupIsCachedNotRetried() throws Exception {
    OrganizationDirectoryService organizationDirectoryService =
        EasyMock.createMock(OrganizationDirectoryService.class);
    // Expected exactly once: a second, uncached call would mean the failure wasn't cached.
    EasyMock.expect(organizationDirectoryService.getOrganization("org")).andThrow(new NotFoundException("no org"));
    EasyMock.replay(organizationDirectoryService);

    DurationLookup lookup = new DurationLookup(null, organizationDirectoryService, "system-user");

    assertFalse(lookup.getDurationSeconds("org", "item-1").isPresent());
    assertFalse(lookup.getDurationSeconds("org", "item-1").isPresent());

    EasyMock.verify(organizationDirectoryService);
  }

  @Test
  public void successfulLookupIsCachedNotRetried() throws Exception {
    OrganizationDirectoryService organizationDirectoryService =
        EasyMock.createMock(OrganizationDirectoryService.class);
    // Expected exactly once: a second, cached call must not re-hit the organization directory or the index.
    EasyMock.expect(organizationDirectoryService.getOrganization("org")).andReturn(new DefaultOrganization());

    OpenSearchIndex index = EasyMock.createMock(OpenSearchIndex.class);
    Event event = new Event("item-1", "org");
    event.setDuration(120_000);
    EasyMock.expect(index.getEvent(EasyMock.eq("item-1"), EasyMock.anyObject(Organization.class),
        EasyMock.anyObject(User.class))).andReturn(Optional.of(event));
    EasyMock.replay(organizationDirectoryService, index);

    DurationLookup lookup = new DurationLookup(index, organizationDirectoryService, "system-user");

    assertEquals(Optional.of(120L), lookup.getDurationSeconds("org", "item-1"));
    assertEquals(Optional.of(120L), lookup.getDurationSeconds("org", "item-1"));

    EasyMock.verify(organizationDirectoryService, index);
  }
}
