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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseServiceImpl;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseServiceImpl;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.SecurityService;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

/**
 * Covers reaggregate function and getters.
 */
public class BasicStatisticsAggregationServiceTest {

  private static final String ORGANIZATION = DefaultOrganization.DEFAULT_ORGANIZATION_ID;
  private static final String ITEM_ID = "item-1";
  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);

  private BasicStatisticsDatabaseServiceImpl rawEventDatabase;
  private BasicStatisticsAggregationDatabaseServiceImpl aggregationDatabase;
  private BasicStatisticsAggregationService service;

  @BeforeEach
  public void setUp() {
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(new DefaultOrganization()).anyTimes();
    EasyMock.replay(securityService);

    rawEventDatabase = new BasicStatisticsDatabaseServiceImpl();
    rawEventDatabase.setEntityManagerFactory(newEntityManagerFactory(BasicStatisticsDatabaseServiceImpl
        .PERSISTENCE_UNIT));
    rawEventDatabase.setDBSessionFactory(getDbSessionFactory());
    rawEventDatabase.activate(null);

    aggregationDatabase = new BasicStatisticsAggregationDatabaseServiceImpl();
    aggregationDatabase.setEntityManagerFactory(newEntityManagerFactory(BasicStatisticsAggregationDatabaseServiceImpl
        .PERSISTENCE_UNIT));
    aggregationDatabase.setDBSessionFactory(getDbSessionFactory());
    aggregationDatabase.activate(null);

    service = new BasicStatisticsAggregationService();
    service.setBasicStatisticsDatabaseService(rawEventDatabase);
    service.setBasicStatisticsAggregationDatabaseService(aggregationDatabase);
    service.setSecurityService(securityService);
    service.setDurationLookupForTesting(new DurationLookup(null, null, null));
  }

  @Test
  public void reaggregateTurnsRawActivityIntoAggregateAndTotal() throws Exception {
    Instant play = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(10 * 3600).toInstant();
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_PLAY, play, null),
        rawEvent(EventType.FETCH_FILE, play.plusSeconds(5), null),
        // 35s claimed, 15s after play: within the 2.5x rate cap (37s), so fully counted.
        rawEvent(EventType.VIDEO_WATCHED, play.plusSeconds(15), "{\"from\":0,\"to\":35000}")));

    int daysRecomputed = service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY);

    assertEquals(1, daysRecomputed);

    AggregatedEvent event = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY);
    assertEquals(1, event.getViews()[10]);
    assertEquals(35, event.getWatchtime()[10]);

    AggregatedTotal total = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(1, total.getTotalViews());
    assertEquals(35, total.getTotalWatchtime());
  }

  /** Only days with at least one view are stored; a fetch with no play never produces one. */
  @Test
  public void reaggregateDoesNotCreateARowWithoutAnyView() throws Exception {
    Instant fetch = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(10 * 3600).toInstant();
    rawEventDatabase.createRawEvents(List.of(rawEvent(EventType.FETCH_FILE, fetch, null)));

    int daysRecomputed = service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY);

    assertEquals(1, daysRecomputed);
    assertNull(aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY));
    assertEquals(0, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
  }

  /** Re-running reaggregate after more activity was recorded must add the difference, not just overwrite it. */
  @Test
  public void reaggregateAppliesDeltaWhenCalledAgainWithMoreActivity() throws Exception {
    Instant play1 = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(10 * 3600).toInstant();
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_PLAY, play1, null),
        rawEvent(EventType.FETCH_FILE, play1.plusSeconds(5), null),
        rawEvent(EventType.VIDEO_WATCHED, play1.plusSeconds(15), "{\"from\":0,\"to\":35000}")));
    service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY);

    AggregatedTotal afterFirst = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(1, afterFirst.getTotalViews());
    assertEquals(35, afterFirst.getTotalWatchtime());

    // A second, independent session watching the same item on the same day, discovered only on the next pass.
    Instant play2 = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(11 * 3600).toInstant();
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(2L, EventType.VIDEO_PLAY, play2, null),
        rawEvent(2L, EventType.FETCH_FILE, play2.plusSeconds(5), null),
        rawEvent(2L, EventType.VIDEO_WATCHED, play2.plusSeconds(15), "{\"from\":0,\"to\":35000}")));

    service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY);

    AggregatedEvent event = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY);
    assertEquals(1, event.getViews()[10]);
    assertEquals(1, event.getViews()[11]);
    assertEquals(2, Arrays.stream(event.getViews()).sum());

    AggregatedTotal total = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(2, total.getTotalViews());
    assertEquals(70, total.getTotalWatchtime());
  }

  @Test
  public void runTickAggregatesNewRawEventsAndAdvancesCursor() throws Exception {
    Instant play = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(10 * 3600).toInstant();
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_PLAY, play, null),
        rawEvent(EventType.FETCH_FILE, play.plusSeconds(5), null),
        rawEvent(EventType.VIDEO_WATCHED, play.plusSeconds(15), "{\"from\":0,\"to\":35000}")));
    assertEquals(0, aggregationDatabase.getCursor());

    service.runTick();

    AggregatedEvent event = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY);
    assertEquals(1, event.getViews()[10]);
    assertEquals(35, event.getWatchtime()[10]);
    AggregatedTotal total = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(1, total.getTotalViews());
    assertEquals(35, total.getTotalWatchtime());

    long maxRawEventId = rawEventDatabase.getRawEventsSince(ItemType.VIDEO, 0).stream()
        .mapToLong(RawEvent::getId)
        .max()
        .orElseThrow();
    assertEquals(maxRawEventId, aggregationDatabase.getCursor());
  }

  /** No new raw activity since the last tick: nothing to do, and the cursor is left exactly where it was. */
  @Test
  public void runTickDoesNothingWhenThereIsNoNewRawActivity() throws Exception {
    service.runTick();

    assertEquals(0, aggregationDatabase.getCursor());
  }

  private static RawEvent rawEvent(EventType eventType, Instant timestamp, String payload) {
    return rawEvent(1L, eventType, timestamp, payload);
  }

  private static RawEvent rawEvent(long session, EventType eventType, Instant timestamp, String payload) {
    return new RawEvent(ORGANIZATION, timestamp, session, ItemType.VIDEO, ITEM_ID, eventType, payload);
  }
}
