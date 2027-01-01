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

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatisticsaggregation.BasicStatisticsAggregationService.SeriesTotal;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseService;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseService.TotalsSum;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.SecurityService;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;

import java.util.List;

public class SeriesTotalTest {

  private static final JaxbOrganization ORGANIZATION = new DefaultOrganization();

  @Test
  public void seriesTotalSumsUpTheTotalsOfItsEvents() throws Exception {
    OpenSearchIndex index = EasyMock.createMock(OpenSearchIndex.class);
    EasyMock.expect(index.getEventIdsOfSeries("series-1", ORGANIZATION.getId())).andReturn(List.of("a", "b", "c"));
    BasicStatisticsAggregationDatabaseService database = EasyMock.createMock(
        BasicStatisticsAggregationDatabaseService.class);
    EasyMock.expect(database.sumTotals(ORGANIZATION.getId(), ItemType.VIDEO, List.of("a", "b", "c")))
        .andReturn(new TotalsSum(7, 300));
    SecurityService securityService = EasyMock.createMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(ORGANIZATION).anyTimes();
    EasyMock.replay(index, database, securityService);

    BasicStatisticsAggregationService service = new BasicStatisticsAggregationService();
    service.setSecurityService(securityService);
    service.setOpenSearchIndex(index);
    service.setBasicStatisticsAggregationDatabaseService(database);

    assertEquals(new SeriesTotal(3, 7, 300), service.getSeriesTotal(ItemType.VIDEO, "series-1"));
  }
}
