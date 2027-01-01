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

package org.opencastproject.basicstatisticsaggregation.persistence;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatisticsaggregation.AggregatedEvent;
import org.opencastproject.basicstatisticsaggregation.AggregatedTotal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import javax.persistence.EntityManagerFactory;

/**
 * Covers:
 * - a day's hourly buckets can be upserted and read back
 * - all-time total accumulates across multiple calls rather than being overwritten by them
 * - the last change of a total, and paging through changed totals
 * - summing up the totals of many items.
 */
public class BasicStatisticsAggregationDatabaseServiceImplTest {

  private static final String ORGANIZATION = "mh_default_org";
  private static final ItemType ITEM_TYPE = ItemType.VIDEO;
  private static final String ITEM_ID = "item-1";
  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);
  private static final Instant T1 = Instant.parse("2026-01-15T10:00:00Z");
  private static final Instant T2 = Instant.parse("2026-01-15T10:02:00Z");
  private static final Instant LATER = Instant.parse("2026-01-16T00:00:00Z");

  private EntityManagerFactory emf;
  private BasicStatisticsAggregationDatabaseServiceImpl persistence;

  @BeforeEach
  public void setUp() {
    emf = newEntityManagerFactory(BasicStatisticsAggregationDatabaseServiceImpl.PERSISTENCE_UNIT);
    persistence = new BasicStatisticsAggregationDatabaseServiceImpl();
    persistence.setEntityManagerFactory(emf);
    persistence.setDBSessionFactory(getDbSessionFactory());
    persistence.activate(null);
  }

  /** Stores the given views in hour 10 of the day, adding the difference to the previous views to the total */
  private void write(String itemId, LocalDate day, int views, long viewsDelta, Instant at) throws Exception {
    int[] buckets = new int[24];
    buckets[10] = views;
    AggregatedEvent event = new AggregatedEvent(ORGANIZATION, ITEM_TYPE, itemId, day);
    event.setViews(buckets);
    event.setWatchtime(new long[24]);
    persistence.updateAggregatedEventAndTotal(event, viewsDelta, 0, at);
  }

  @Test
  public void updateUpsertsRatherThanDuplicating() throws Exception {
    write(ITEM_ID, DAY, 2, 2, T1);
    assertEquals(2, persistence.getAggregatedEvent(ORGANIZATION, ITEM_TYPE, ITEM_ID, DAY).getViews()[10]);

    // Re-aggregating the same day should update the existing row, not create a second one.
    write(ITEM_ID, DAY, 5, 3, T2);

    List<AggregatedEvent> all = persistence.getAggregatedEvents(ORGANIZATION, ITEM_TYPE, ITEM_ID, DAY, DAY);
    assertEquals(1, all.size());
    assertEquals(5, all.get(0).getViews()[10]);
  }

  @Test
  public void updateAggregatedEventAndTotalAppliesBoth() throws Exception {
    int[] views = new int[24];
    views[10] = 2;
    long[] watchtime = new long[24];
    watchtime[10] = 90;
    AggregatedEvent event = new AggregatedEvent(ORGANIZATION, ITEM_TYPE, ITEM_ID, DAY);
    event.setViews(views);
    event.setWatchtime(watchtime);

    persistence.updateAggregatedEventAndTotal(event, 2, 90, T1);

    AggregatedEvent storedEvent = persistence.getAggregatedEvent(ORGANIZATION, ITEM_TYPE, ITEM_ID, DAY);
    assertArrayEquals(views, storedEvent.getViews());
    assertArrayEquals(watchtime, storedEvent.getWatchtime());
    AggregatedTotal storedTotal = persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID);
    assertEquals(2, storedTotal.getTotalViews());
    assertEquals(90, storedTotal.getTotalWatchtime());
  }

  @Test
  public void totalAccumulatesAcrossDays() throws Exception {
    assertEquals(0, persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID).getTotalViews());

    write(ITEM_ID, DAY, 3, 3, T1);
    write(ITEM_ID, DAY.plusDays(1), 2, 2, T2);

    assertEquals(5, persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID).getTotalViews());
  }

  @Test
  public void lastChangedOnlyMovesWhenTheBucketsChange() throws Exception {
    write(ITEM_ID, DAY, 2, 2, T1);
    assertEquals(T1, persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID).getLastChanged());

    // Recomputing a day without a different result is no change
    write(ITEM_ID, DAY, 2, 0, T2);
    assertEquals(T1, persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID).getLastChanged());

    write(ITEM_ID, DAY, 3, 1, T2);
    assertEquals(T2, persistence.getTotal(ORGANIZATION, ITEM_TYPE, ITEM_ID).getLastChanged());
  }

  @Test
  public void changedTotalsArePagedByTimeAndId() throws Exception {
    write("c", DAY, 1, 1, T1);
    write("a", DAY, 1, 1, T2);
    write("b", DAY, 1, 1, T2);
    write("d", DAY, 1, 1, T2.plusSeconds(1));

    assertEquals(List.of("c", "a", "b", "d"), changedIds(T1, "", LATER, 10));
    assertEquals(List.of("a", "b", "d"), changedIds(T2, "", LATER, 10));
    // Continuing after the first item of a page that ended within a group of changes at the same time
    assertEquals(List.of("c", "a"), changedIds(T1, "", LATER, 2));
    assertEquals(List.of("b", "d"), changedIds(T2, "a", LATER, 2));
    // Changes from the until on are left out
    assertEquals(List.of("c"), changedIds(T1, "", T2, 10));
  }

  private List<String> changedIds(Instant since, String after, Instant until, int limit) throws Exception {
    return persistence.getChangedTotals(ORGANIZATION, ITEM_TYPE, since, after, until, limit).stream()
        .map(AggregatedTotal::getItemId)
        .collect(Collectors.toList());
  }

  @Test
  public void sumTotalsCoversManyItems() throws Exception {
    write("item-0", DAY, 2, 2, T1);
    write("item-1499", DAY, 3, 3, T1);
    write("not-asked-for", DAY, 100, 100, T1);
    List<String> ids = new ArrayList<>();
    for (int i = 0; i < 1500; i++) {
      ids.add("item-" + i);
    }

    BasicStatisticsAggregationDatabaseService.TotalsSum sum = persistence.sumTotals(ORGANIZATION, ITEM_TYPE, ids);

    assertEquals(5, sum.views());
    assertEquals(0, sum.watchtime());
    assertEquals(new BasicStatisticsAggregationDatabaseService.TotalsSum(0, 0),
        persistence.sumTotals(ORGANIZATION, ITEM_TYPE, List.of()));
  }
}
