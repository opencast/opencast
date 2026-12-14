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


package query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.list.api.ResourceListFilter;
import org.opencastproject.list.api.ResourceListFilter.SourceType;
import org.opencastproject.list.common.query.EventListQuery;
import org.opencastproject.list.common.query.SeriesListQuery;

import org.junit.jupiter.api.Test;

import java.util.Optional;

/**
 * The read/write access filters must not reference a values list: resolving the ACL roles list enumerates every user
 * (one ROLE_USER_* role each), which makes the admin UI filters.json request take tens of seconds on large
 * installations.
 */
public class AccessFiltersTest {

  private static void assertFreeTextWithoutValuesList(ResourceListFilter<String> filter) {
    assertEquals(SourceType.FREETEXT, filter.getSourceType());
    assertTrue(filter.getValuesListName().isEmpty(), filter.getName() + " must not have a values list");
  }

  @Test
  public void eventAccessFiltersHaveNoValuesList() {
    assertFreeTextWithoutValuesList(EventListQuery.createReadAccessFilter(Optional.empty()));
    assertFreeTextWithoutValuesList(EventListQuery.createWriteAccessFilter(Optional.empty()));
  }

  @Test
  public void seriesAccessFiltersHaveNoValuesList() {
    assertFreeTextWithoutValuesList(SeriesListQuery.createReadAccessFilter(Optional.empty()));
    assertFreeTextWithoutValuesList(SeriesListQuery.createWriteAccessFilter(Optional.empty()));
  }

  @Test
  public void accessFilterValueIsKept() {
    assertEquals(Optional.of("ROLE_ADMIN"),
        EventListQuery.createReadAccessFilter(Optional.of("ROLE_ADMIN")).getValue());
  }
}
