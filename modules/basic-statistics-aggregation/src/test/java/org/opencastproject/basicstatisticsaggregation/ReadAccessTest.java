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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.opensearch.api.SearchResult;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.opensearch.index.objects.event.EventSearchQuery;
import org.opencastproject.opensearch.index.objects.series.Series;
import org.opencastproject.opensearch.index.objects.series.SeriesSearchQuery;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;

import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;


public class ReadAccessTest {

  private static final String ITEM_ID = "item-1";
  private static final JaxbOrganization ORGANIZATION = new DefaultOrganization();

  @Test
  public void adminMayReadWithoutIndexLookup() throws Exception {
    OpenSearchIndex index = EasyMock.createStrictMock(OpenSearchIndex.class);
    EasyMock.replay(index);

    assertTrue(service(user(DefaultOrganization.DEFAULT_ORGANIZATION_ADMIN), index)
        .mayReadStatistics(ItemType.VIDEO, ITEM_ID));
    EasyMock.verify(index);
  }

  @Test
  public void userWithWriteAccessMayRead() throws Exception {
    Capture<EventSearchQuery> query = Capture.newInstance();
    OpenSearchIndex index = index(query, 1);

    assertTrue(service(user("ROLE_USER"), index).mayReadStatistics(ItemType.VIDEO, ITEM_ID));
    assertArrayEquals(new String[] { ITEM_ID }, query.getValue().getIdentifier());
    assertArrayEquals(new String[] { "write" }, query.getValue().getActions());
  }

  @Test
  public void userWithoutWriteAccessMayNotRead() throws Exception {
    OpenSearchIndex index = index(Capture.newInstance(), 0);

    assertFalse(service(user("ROLE_USER"), index).mayReadStatistics(ItemType.VIDEO, ITEM_ID));
  }

  @Test
  public void userWithWriteAccessToSeriesMayReadItsStatistics() throws Exception {
    Capture<SeriesSearchQuery> query = Capture.newInstance();
    @SuppressWarnings("unchecked")
    SearchResult<Series> result = EasyMock.createMock(SearchResult.class);
    EasyMock.expect(result.getDocumentCount()).andReturn(1L).anyTimes();
    OpenSearchIndex index = EasyMock.createMock(OpenSearchIndex.class);
    EasyMock.expect(index.getByQuery(EasyMock.capture(query))).andReturn(result);
    EasyMock.replay(result, index);

    assertTrue(service(user("ROLE_USER"), index).mayReadSeriesStatistics("series-1"));
    assertArrayEquals(new String[] { "series-1" }, query.getValue().getIdentifier());
    assertArrayEquals(new String[] { "write" }, query.getValue().getActions());
  }

  private static User user(String role) {
    return new JaxbUser("user", "test", ORGANIZATION, new JaxbRole(role, ORGANIZATION));
  }

  @SuppressWarnings("unchecked")
  private static OpenSearchIndex index(Capture<EventSearchQuery> query, long documentCount) throws Exception {
    SearchResult<Event> result = EasyMock.createMock(SearchResult.class);
    EasyMock.expect(result.getDocumentCount()).andReturn(documentCount).anyTimes();
    OpenSearchIndex index = EasyMock.createMock(OpenSearchIndex.class);
    EasyMock.expect(index.getByQuery(EasyMock.capture(query))).andReturn(result);
    EasyMock.replay(result, index);
    return index;
  }

  private static BasicStatisticsAggregationService service(User user, OpenSearchIndex index) {
    SecurityService securityService = EasyMock.createMock(SecurityService.class);
    EasyMock.expect(securityService.getUser()).andReturn(user).anyTimes();
    EasyMock.expect(securityService.getOrganization()).andReturn(ORGANIZATION).anyTimes();
    EasyMock.replay(securityService);

    BasicStatisticsAggregationService service = new BasicStatisticsAggregationService();
    service.setSecurityService(securityService);
    service.setOpenSearchIndex(index);
    return service;
  }
}
