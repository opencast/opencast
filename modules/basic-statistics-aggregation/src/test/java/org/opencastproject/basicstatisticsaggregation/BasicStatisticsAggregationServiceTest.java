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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseServiceImpl;
import org.opencastproject.basicstatisticsaggregation.BasicStatisticsAggregationService.ReaggregationRunningException;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseServiceImpl;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.SecurityService;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.NavigableSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Covers reaggregate function, the aggregation tick and getters.
 */
public class BasicStatisticsAggregationServiceTest {

  private static final String ORGANIZATION = DefaultOrganization.DEFAULT_ORGANIZATION_ID;
  private static final String ITEM_ID = "item-1";
  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);

  private BasicStatisticsDatabaseServiceImpl rawEventDatabase;
  private BasicStatisticsAggregationDatabaseServiceImpl aggregationDatabase;
  private BasicStatisticsAggregationService service;
  private RawEventArchive archive;

  @BeforeEach
  public void setUp(@TempDir Path archiveDirectory) {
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

    archive = new RawEventArchive(archiveDirectory);
    RawEventArchiver archiver = new RawEventArchiver();
    archiver.setArchiveForTesting(archive);
    service.setRawEventArchiver(archiver);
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

  /** The next day has no views of its own, only the watchtime of the view across midnight. */
  @Test
  public void reaggregateKeepsWatchtimeAfterMidnight() throws Exception {
    Instant play = DAY.atStartOfDay(ZoneOffset.UTC).plusSeconds(24 * 3600 - 30).toInstant();
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_PLAY, play, null),
        rawEvent(EventType.FETCH_FILE, play.plusSeconds(5), null),
        rawEvent(EventType.VIDEO_WATCHED, play.plusSeconds(50), "{\"from\":0,\"to\":35000}")));

    service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY.plusDays(1));

    assertEquals(1, aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY).getViews()[23]);
    AggregatedEvent nextDay = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID,
        DAY.plusDays(1));
    assertEquals(0, Arrays.stream(nextDay.getViews()).sum());
    assertEquals(35, nextDay.getWatchtime()[0]);
    AggregatedTotal total = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(1, total.getTotalViews());
    assertEquals(35, total.getTotalWatchtime());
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

  /** Days no longer in the database can be re-aggregated from the archive. */
  @Test
  public void reaggregateReadsArchivedDays() throws Exception {
    archive(view(1L, at(DAY, 10, 0)));

    assertEquals(1, service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY));

    assertEquals(1, aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY).getViews()[10]);
  }

  @Test
  public void reaggregateFindsArchivedDaysWithoutARange() throws Exception {
    archive(view(1L, at(DAY, 10, 0)));

    assertEquals(1, service.reaggregate(ItemType.VIDEO, ITEM_ID, null, null));

    assertEquals(1, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
  }

  /** A view across midnight, with the day before it archived, and the day after it only in the database. */
  @Test
  public void reaggregateCombinesArchiveAndDatabaseAcrossMidnight() throws Exception {
    Instant play = at(DAY, 23, 59).plusSeconds(30);
    archive(List.of(
        rawEvent(EventType.VIDEO_PLAY, play, null),
        rawEvent(EventType.FETCH_FILE, play.plusSeconds(5), null)));
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_WATCHED, play.plusSeconds(50), "{\"from\":0,\"to\":35000}")));

    service.reaggregate(ItemType.VIDEO, ITEM_ID, DAY, DAY.plusDays(1));

    assertEquals(1, aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY).getViews()[23]);
  }

  /** The raw events of other days may be gone, e.g. deleted from the database without being archived. */
  @Test
  public void reaggregateLeavesDaysWithoutRawEventsUnchanged() throws Exception {
    AggregatedEvent earlier = new AggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY.minusDays(1));
    int[] views = new int[24];
    views[10] = 3;
    earlier.setViews(views);
    earlier.setWatchtime(new long[24]);
    aggregationDatabase.updateAggregatedEventAndTotal(earlier, 3, 0, Instant.now());
    archive(view(1L, at(DAY, 10, 0)));

    assertEquals(1, service.reaggregate(ItemType.VIDEO, ITEM_ID, null, null));

    assertEquals(3, aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY.minusDays(1))
        .getViews()[10]);
    assertEquals(4, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
  }

  @Test
  public void reaggregateRunsOnlyOnceAtATime() throws Exception {
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    RawEventArchiver archiver = new RawEventArchiver();
    archiver.setArchiveForTesting(new RawEventArchive(archive.getRoot()) {
      @Override
      NavigableSet<LocalDate> days(String organization) throws IOException {
        // Only the first re-aggregation is held up
        if (reading.getCount() > 0) {
          reading.countDown();
          try {
            release.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            throw new IOException(e);
          }
        }
        return super.days(organization);
      }
    });
    service.setRawEventArchiver(archiver);
    archive(view(1L, at(DAY, 10, 0)));
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<Integer> first = executor.submit(() -> service.reaggregate(ItemType.VIDEO, ITEM_ID, null, null));
      assertTrue(reading.await(10, TimeUnit.SECONDS));

      assertThrows(ReaggregationRunningException.class,
          () -> service.reaggregate(ItemType.VIDEO, ITEM_ID, null, null));

      release.countDown();
      assertEquals(1, first.get(10, TimeUnit.SECONDS));
      assertEquals(1, service.reaggregate(ItemType.VIDEO, ITEM_ID, null, null));
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  /** Archives the given raw events */
  private void archive(List<RawEvent> events) throws Exception {
    for (LocalDate day : events.stream().map(event -> event.getTimestamp().atZone(ZoneOffset.UTC).toLocalDate())
        .distinct().collect(Collectors.toList())) {
      try (RawEventArchive.DayWriter writer = archive.writeDay(day)) {
        for (RawEvent event : events) {
          if (event.getTimestamp().atZone(ZoneOffset.UTC).toLocalDate().equals(day)) {
            writer.write(event);
          }
        }
        writer.commit();
      }
    }
  }

  @Test
  public void runTickAggregatesNewRawEventsAndRecordsProgress() throws Exception {
    Instant play = at(DAY, 10, 0);
    rawEventDatabase.createRawEvents(view(1L, play));

    tickAt(at(DAY, 10, 20));

    AggregatedEvent event = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY);
    assertEquals(1, event.getViews()[10]);
    assertEquals(35, event.getWatchtime()[10]);
    AggregatedTotal total = aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID);
    assertEquals(1, total.getTotalViews());
    assertEquals(35, total.getTotalWatchtime());
    // raw events may still be stored up to 15 minutes after their timestamp, plus a minute of margin
    assertEquals(at(DAY, 10, 4), processedUntil());
  }

  /** Raw events stored late, with a timestamp before ones already processed, must still be found. */
  @Test
  public void runTickFindsRawEventsStoredLate() throws Exception {
    rawEventDatabase.createRawEvents(view(1L, at(DAY, 10, 15)));
    tickAt(at(DAY, 10, 20));

    rawEventDatabase.createRawEvents(view(2L, at(DAY, 10, 8)));
    tickAt(at(DAY, 10, 22));

    assertEquals(2, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
  }

  /** Whether a play just before midnight is a view can depend on the raw events after it. */
  @Test
  public void runTickRecomputesThePreviousDayForRawEventsAfterMidnight() throws Exception {
    Instant play = at(DAY, 23, 59).plusSeconds(30);
    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_PLAY, play, null),
        rawEvent(EventType.FETCH_FILE, play.plusSeconds(5), null)));
    tickAt(at(DAY.plusDays(1), 0, 0).plusSeconds(10));
    assertNull(aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY));

    rawEventDatabase.createRawEvents(List.of(
        rawEvent(EventType.VIDEO_WATCHED, play.plusSeconds(50), "{\"from\":0,\"to\":35000}")));
    tickAt(at(DAY.plusDays(1), 0, 2));

    AggregatedEvent event = aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY);
    assertEquals(1, event.getViews()[23]);
  }

  /** E.g. after aggregation was not running for a while, or raw events were stored before it was installed. */
  @Test
  public void runTickCatchesUpOnABacklog() throws Exception {
    rawEventDatabase.createRawEvents(view(1L, at(DAY, 10, 0)));
    rawEventDatabase.createRawEvents(view(2L, at(DAY.plusDays(3), 10, 0)));

    tickAt(at(DAY.plusDays(5), 0, 0));

    assertEquals(2, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
    assertEquals(1, aggregationDatabase.getAggregatedEvent(ORGANIZATION, ItemType.VIDEO, ITEM_ID, DAY.plusDays(3))
        .getViews()[10]);
    assertEquals(at(DAY.plusDays(4), 23, 44), processedUntil());
  }

  @Test
  public void runTickRecordsProgressWithoutAnyRawEvents() throws Exception {
    tickAt(at(DAY, 10, 20));

    assertEquals(at(DAY, 10, 4), processedUntil());
    assertEquals(0, aggregationDatabase.getTotal(ORGANIZATION, ItemType.VIDEO, ITEM_ID).getTotalViews());
  }

  @Test
  public void runTickNeverMovesProgressBackwards() throws Exception {
    tickAt(at(DAY, 10, 20));
    tickAt(at(DAY, 10, 0));

    assertEquals(at(DAY, 10, 4), processedUntil());
  }

  private void tickAt(Instant now) {
    service.setClockForTesting(Clock.fixed(now, ZoneOffset.UTC));
    service.runTick();
  }

  private Instant processedUntil() throws Exception {
    return rawEventDatabase.getProcessedUntil(BasicStatisticsAggregationService.RAW_EVENT_CONSUMER);
  }

  private static Instant at(LocalDate day, int hour, int minute) {
    return day.atTime(hour, minute).toInstant(ZoneOffset.UTC);
  }

  /** Raw events of a session that make up one view, with 35 seconds of watchtime */
  private static List<RawEvent> view(long session, Instant play) {
    return List.of(
        rawEvent(session, EventType.VIDEO_PLAY, play, null),
        rawEvent(session, EventType.FETCH_FILE, play.plusSeconds(5), null),
        rawEvent(session, EventType.VIDEO_WATCHED, play.plusSeconds(15), "{\"from\":0,\"to\":35000}"));
  }

  private static RawEvent rawEvent(EventType eventType, Instant timestamp, String payload) {
    return rawEvent(1L, eventType, timestamp, payload);
  }

  private static RawEvent rawEvent(long session, EventType eventType, Instant timestamp, String payload) {
    return new RawEvent(ORGANIZATION, timestamp, session, ItemType.VIDEO, ITEM_ID, eventType, payload);
  }
}
