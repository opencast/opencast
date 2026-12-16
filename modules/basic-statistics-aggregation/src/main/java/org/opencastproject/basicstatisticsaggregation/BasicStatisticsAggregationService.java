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

import org.opencastproject.basicstatistics.BasicStatisticsService;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.RawEventConsumerProgress;
import org.opencastproject.basicstatistics.RawEventRef;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseException;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseService;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseException;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseService;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseService.TotalsSum;
import org.opencastproject.opensearch.api.SearchIndexException;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.EventSearchQuery;
import org.opencastproject.opensearch.index.objects.series.SeriesSearchQuery;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.Permissions;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.util.SecurityUtil;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.StatefulJob;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.impl.StdSchedulerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Continuously (re-)aggregates raw basic-statistics events into hourly view/watchtime buckets.
 *
 * Must only run on a single node in the cluster. Each tick finds which items have new raw activity since the
 * last tick, then fully re-scans and recomputes each affected item's day from the complete raw event log (raw
 * events are immutable, so this is always safe/idempotent) rather than trying to incrementally track partial
 * state across ticks. How far it has processed raw events is recorded as a {@link RawEventConsumerProgress}, so
 * that the retention cleanup keeps the ones it still needs.
 */
@Component(
    property = {
        "service.description=Basic Statistics Aggregation Service",
    },
    immediate = true,
    service = BasicStatisticsAggregationService.class
)
public class BasicStatisticsAggregationService {

  /** How often the aggregation tick runs. */
  private static final long TICK_INTERVAL_MILLIS = 2 * 60 * 1000;

  /** How far beyond a day's boundary to look for raw events, so a session spanning midnight is seen in full. */
  private static final Duration DAY_BOUNDARY_MARGIN = Duration.ofHours(6);

  /** Name under which aggregation records how far it has processed raw events, see {@link RawEventConsumerProgress}. */
  static final String RAW_EVENT_CONSUMER = "aggregation";

  /** Covers commit latency and the clocks of different nodes not being exactly in sync. */
  private static final Duration CLOCK_MARGIN = Duration.ofMinutes(1);

  /** How long after its timestamp a raw event may still show up in the database. */
  static final Duration MAX_STORAGE_DELAY = BasicStatisticsService.MAX_EVENT_DELAY.plus(CLOCK_MARGIN);

  /** How much of a backlog of raw events is read at once, e.g. after aggregation was not running for a while. */
  private static final Duration CATCH_UP_SLICE = Duration.ofHours(1);

  /** How old a change has to be before {@link #getChangedTotals} returns it. */
  private static final Duration CHANGE_SETTLE_TIME = Duration.ofSeconds(5);

  private static final Logger logger = LoggerFactory.getLogger(BasicStatisticsAggregationService.class);

  private Scheduler quartz = null;

  private BasicStatisticsDatabaseService rawEventDatabase;
  private BasicStatisticsAggregationDatabaseService aggregationDatabase;
  private OpenSearchIndex openSearchIndex;
  private OrganizationDirectoryService organizationDirectoryService;
  private SecurityService securityService;

  private RawEventArchiver rawEventArchiver;

  private DurationLookup durationLookup;

  private Clock clock = Clock.systemUTC();

  /**
   * Raw events within {@link #MAX_STORAGE_DELAY} that have been processed already: id to timestamp. Only used by
   * {@link #runTick}, which never runs concurrently. Lost on restart, so the window is processed once more then.
   */
  private final Map<Long, Instant> processedIds = new HashMap<>();

  /** Only one re-aggregation runs at a time, as it can hold many raw events in memory. */
  private final AtomicBoolean reaggregating = new AtomicBoolean();

  /** Test seam: {@link #durationLookup} is otherwise only ever built internally, in {@link #activate}. */
  void setDurationLookupForTesting(DurationLookup durationLookup) {
    this.durationLookup = durationLookup;
  }

  void setClockForTesting(Clock clock) {
    this.clock = clock;
  }

  @Reference
  public void setBasicStatisticsDatabaseService(BasicStatisticsDatabaseService rawEventDatabase) {
    this.rawEventDatabase = rawEventDatabase;
  }

  @Reference
  public void setRawEventArchiver(RawEventArchiver rawEventArchiver) {
    this.rawEventArchiver = rawEventArchiver;
  }

  @Reference
  public void setBasicStatisticsAggregationDatabaseService(
      BasicStatisticsAggregationDatabaseService aggregationDatabase) {
    this.aggregationDatabase = aggregationDatabase;
  }

  @Reference
  public void setOpenSearchIndex(OpenSearchIndex openSearchIndex) {
    this.openSearchIndex = openSearchIndex;
  }

  @Reference
  public void setOrganizationDirectoryService(OrganizationDirectoryService organizationDirectoryService) {
    this.organizationDirectoryService = organizationDirectoryService;
  }

  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  @Activate
  public void activate(ComponentContext cc) {
    try {
      String systemUserName = SecurityUtil.getSystemUserName(cc);
      durationLookup = new DurationLookup(openSearchIndex, organizationDirectoryService, systemUserName);

      // StdSchedulerFactory's no-arg constructor returns a scheduler shared by name ("DefaultQuartzScheduler")
      // across the whole JVM; naming this one keeps its start()/shutdown() from affecting unrelated schedulers.
      Properties quartzProperties = new Properties();
      quartzProperties.setProperty("org.quartz.scheduler.instanceName", "BasicStatisticsAggregationScheduler");
      // Explicit properties replace Quartz's defaults, which include the thread pool size.
      quartzProperties.setProperty("org.quartz.threadPool.threadCount", "1");
      quartz = new StdSchedulerFactory(quartzProperties).getScheduler();
      quartz.start();

      JobDetail job = JobBuilder.newJob(AggregationTickJob.class)
          .withIdentity("basicstatistics-aggregation-tick")
          .build();
      job.getJobDataMap().put("service", this);

      Trigger trigger = TriggerBuilder.newTrigger()
          .withIdentity("basicstatistics-aggregation-tick-trigger")
          .startAt(new Date())
          .withSchedule(SimpleScheduleBuilder.simpleSchedule()
              .withIntervalInMilliseconds(TICK_INTERVAL_MILLIS)
              .repeatForever())
          .build();

      quartz.scheduleJob(job, trigger);
    } catch (SchedulerException e) {
      throw new RuntimeException(e);
    }
  }

  @Deactivate
  public void deactivate() {
    if (quartz != null) {
      try {
        quartz.shutdown(true);
      } catch (SchedulerException e) {
        logger.warn("Unable to shut down Quartz scheduler", e);
      }
    }
  }

  /**
   * Whether the current user may read the statistics of an item: administrators may read all of them, everyone else
   * only those of items they have write access to. Statistics of items that no longer exist are kept, so only
   * administrators can still read them.
   */
  public boolean mayReadStatistics(ItemType itemType, String itemId) throws SearchIndexException {
    if (currentUserIsAdmin()) {
      return true;
    }
    User user = securityService.getUser();
    String organization = securityService.getOrganization().getId();
    return switch (itemType) {
      case VIDEO -> openSearchIndex.getByQuery(new EventSearchQuery(organization, user)
          .withoutActions()
          .withAction(Permissions.Action.WRITE)
          .withIdentifier(itemId))
          .getDocumentCount() > 0;
    };
  }

  /**
   * Whether the current user may read the statistics of the items of a series: administrators may read all of them,
   * everyone else only those of series they have write access to.
   */
  public boolean mayReadSeriesStatistics(String seriesId) throws SearchIndexException {
    if (currentUserIsAdmin()) {
      return true;
    }
    User user = securityService.getUser();
    String organization = securityService.getOrganization().getId();
    return openSearchIndex.getByQuery(new SeriesSearchQuery(organization, user)
        .withoutActions()
        .withAction(Permissions.Action.WRITE)
        .withIdentifier(seriesId))
        .getDocumentCount() > 0;
  }

  private boolean currentUserIsAdmin() {
    return SecurityUtil.isAdmin(securityService.getUser(), securityService.getOrganization());
  }

  /**
   * Sum up the all-time totals of all items of a series, scoped to the current request's organization.
   */
  public SeriesTotal getSeriesTotal(ItemType itemType, String seriesId)
          throws SearchIndexException, BasicStatisticsAggregationDatabaseException {
    String organization = securityService.getOrganization().getId();
    List<String> itemIds = switch (itemType) {
      case VIDEO -> openSearchIndex.getEventIdsOfSeries(seriesId, organization);
    };
    TotalsSum sum = aggregationDatabase.sumTotals(organization, itemType, itemIds);
    return new SeriesTotal(itemIds.size(), sum.views(), sum.watchtime());
  }

  /**
   * Get the totals of the items whose statistics changed at or after {@code since}, scoped to the current request's
   * organization, ordered by their last change and then by their id. Items that changed exactly at {@code since} are
   * only included if their id comes after {@code after}, if given, so that a client can continue where the previous
   * page ended.
   * <p>
   * Changes are only returned once they are at least {@link #CHANGE_SETTLE_TIME} old. Some databases store the time
   * of a change only to the second, and a change is committed shortly after that time is taken. Without the delay, a
   * change could still appear before the point a client has already read up to, and the client would miss it.
   */
  public List<AggregatedTotal> getChangedTotals(ItemType itemType, Instant since, String after, int limit)
          throws BasicStatisticsAggregationDatabaseException {
    return aggregationDatabase.getChangedTotals(securityService.getOrganization().getId(), itemType, since,
        after == null ? "" : after, Instant.now(clock).minus(CHANGE_SETTLE_TIME), limit);
  }

  /**
   * Get the all-time view/watchtime total for an item, scoped to the current request's organization.
   */
  public AggregatedTotal getTotal(ItemType itemType, String itemId)
          throws BasicStatisticsAggregationDatabaseException {
    return aggregationDatabase.getTotal(securityService.getOrganization().getId(), itemType, itemId);
  }

  /**
   * Get the hourly view/watchtime buckets for an item over the given (inclusive) day range, scoped to the current
   * request's organization. Only days with views or watchtime are included.
   */
  public List<AggregatedEvent> getAggregatedEvents(ItemType itemType, String itemId, LocalDate from, LocalDate to)
          throws BasicStatisticsAggregationDatabaseException {
    return aggregationDatabase.getAggregatedEvents(securityService.getOrganization().getId(), itemType, itemId,
        from, to);
  }

  /**
   * Re-aggregate one item over the given day range (or, if {@code from}/{@code to} are null, all recorded
   * history), scoped to the current request's organization. Days archived are read from the archive.
   *
   * Only days with raw events of the item are recomputed. The raw events of other days may be gone, which must not
   * reset their views.
   *
   * @return the number of days recomputed
   * @throws ReaggregationRunningException if another re-aggregation is running
   */
  public int reaggregate(ItemType itemType, String itemId, LocalDate from, LocalDate to)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException, IOException,
          ReaggregationRunningException {
    if (!reaggregating.compareAndSet(false, true)) {
      throw new ReaggregationRunningException();
    }
    try {
      long start = System.nanoTime();
      int recomputed = reaggregateItem(itemType, itemId, from, to);
      logger.info("Re-aggregated {} days of {} {} in {} s", recomputed, itemType.getApiName(), itemId,
          String.format(Locale.ROOT, "%.1f", (System.nanoTime() - start) / 1e9));
      return recomputed;
    } finally {
      reaggregating.set(false);
    }
  }

  private int reaggregateItem(ItemType itemType, String itemId, LocalDate from, LocalDate to)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException, IOException {
    String organization = securityService.getOrganization().getId();
    ArchivedRawEventSource source = new ArchivedRawEventSource(rawEventArchiver.getArchive(), organization, itemType,
        itemId, storedRawEvents(organization, itemType, itemId));

    // There are no raw events at all before this
    LocalDate first = source.firstArchivedDay();
    Instant oldestStored = rawEventDatabase.getOldestRawEventTimestamp(Instant.EPOCH);
    if (oldestStored != null && (first == null || toDay(oldestStored).isBefore(first))) {
      first = toDay(oldestStored);
    }
    if (first == null) {
      return 0;
    }
    LocalDate today = toDay(clock.instant());
    LocalDate start = from == null || from.isBefore(first) ? first : from;
    LocalDate end = to == null || to.isAfter(today) ? today : to;

    // A day at a time, so that only a few days of raw events are in memory at once
    int recomputed = 0;
    for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
      if (!source.get(startOf(day), startOf(day.plusDays(1))).isEmpty()) {
        reaggregateDay(new ItemDay(organization, itemType, itemId, day), source);
        recomputed++;
      }
    }
    return recomputed;
  }

  /**
   * Run one aggregation tick: find raw events stored since the last tick, and fully recompute the days they affect.
   *
   * New raw events are found by their timestamp. As they can be stored up to {@link #MAX_STORAGE_DELAY} after it, that
   * window is read again on every tick, skipping the raw events among them that have already been processed.
   */
  void runTick() {
    Instant now = clock.instant();
    // Everything with a timestamp before this has been stored by now.
    Instant complete = now.minus(MAX_STORAGE_DELAY);
    try {
      Instant processedUntil = rawEventDatabase.getProcessedUntil(RAW_EVENT_CONSUMER);
      if (processedUntil == null) {
        processedUntil = Instant.EPOCH;
      }
      Instant from = processedUntil;
      // Skip a stretch without any raw events, e.g. everything before the first one ever stored.
      Instant oldest = rawEventDatabase.getOldestRawEventTimestamp(from);
      Instant skipTo = oldest == null || oldest.isAfter(complete) ? complete : oldest;
      if (skipTo.isAfter(from)) {
        from = skipTo;
      }

      while (from.isBefore(now)) {
        Instant to = min(from.plus(CATCH_UP_SLICE), now);
        processRawEvents(from, to, now);
        Instant done = min(to, complete);
        // Never moves backwards, e.g. if the clock does.
        if (done.isAfter(processedUntil)) {
          processedUntil = done;
          rawEventDatabase.setProcessedUntil(RAW_EVENT_CONSUMER, processedUntil);
          Instant notReadAgainBefore = processedUntil;
          processedIds.values().removeIf(timestamp -> timestamp.isBefore(notReadAgainBefore));
        }
        from = to;
      }
    } catch (BasicStatisticsDatabaseException | BasicStatisticsAggregationDatabaseException | IOException e) {
      logger.warn("Failed to run basic statistics aggregation tick", e);
    }
  }

  /** Recomputes the days affected by raw events with a timestamp in the given range that are not processed yet. */
  private void processRawEvents(Instant from, Instant to, Instant now)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException, IOException {
    List<RawEventRef> unprocessed = new ArrayList<>();
    Set<ItemDay> touched = new HashSet<>();
    for (RawEventRef event : rawEventDatabase.getRawEventRefs(from, to)) {
      if (!processedIds.containsKey(event.id())) {
        unprocessed.add(event);
        touched.addAll(affectedDays(event, now));
      }
    }
    for (ItemDay itemDay : touched) {
      reaggregateDay(itemDay, storedRawEvents(itemDay.organization(), itemDay.itemType(), itemDay.itemId()));
    }
    for (RawEventRef event : unprocessed) {
      processedIds.put(event.id(), event.timestamp());
    }
  }

  /**
   * The days whose numbers a raw event can change: its own, and the neighboring ones within
   * {@link #DAY_BOUNDARY_MARGIN}, as recomputing those reads it, too. E.g. the watched events after midnight decide
   * whether a play just before midnight is a view. Days that have not started yet are left out: they have no raw
   * events so far, and the ones they get will affect them anyway.
   */
  private static Set<ItemDay> affectedDays(RawEventRef event, Instant now) {
    Set<LocalDate> days = new HashSet<>();
    days.add(toDay(event.timestamp().minus(DAY_BOUNDARY_MARGIN)));
    days.add(toDay(event.timestamp()));
    LocalDate next = toDay(event.timestamp().plus(DAY_BOUNDARY_MARGIN));
    if (!next.atStartOfDay(ZoneOffset.UTC).toInstant().isAfter(now.plus(CLOCK_MARGIN))) {
      days.add(next);
    }
    Set<ItemDay> itemDays = new HashSet<>();
    for (LocalDate day : days) {
      itemDays.add(new ItemDay(event.organization(), event.itemType(), event.itemId(), day));
    }
    return itemDays;
  }

  private static LocalDate toDay(Instant instant) {
    return instant.atZone(ZoneOffset.UTC).toLocalDate();
  }

  private static Instant startOf(LocalDate day) {
    return day.atStartOfDay(ZoneOffset.UTC).toInstant();
  }

  private static Instant min(Instant a, Instant b) {
    return a.isBefore(b) ? a : b;
  }

  /** The raw events of one item in the database. */
  private RawEventSource storedRawEvents(String organization, ItemType itemType, String itemId) {
    return (from, to) -> rawEventDatabase.getRawEvents(organization, itemType, itemId, from, to);
  }

  /** Synchronized: {@link #runTick} and {@link #reaggregate} can otherwise call this for the same item/day at once. */
  private synchronized void reaggregateDay(ItemDay itemDay, RawEventSource source)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException, IOException {
    Instant dayStart = startOf(itemDay.day());
    Instant dayEnd = startOf(itemDay.day().plusDays(1));

    List<RawEvent> marginEvents = source.get(dayStart.minus(DAY_BOUNDARY_MARGIN), dayEnd.plus(DAY_BOUNDARY_MARGIN));
    HourlyBuckets recomputed = ViewCorrelator.correlate(marginEvents, dayStart, itemDay.organization(),
        itemDay.itemId(), durationLookup);

    AggregatedEvent existing = aggregationDatabase.getAggregatedEvent(itemDay.organization(), itemDay.itemType(),
        itemDay.itemId(), itemDay.day());
    if (existing == null && Arrays.stream(recomputed.getViews()).sum() == 0
        && Arrays.stream(recomputed.getWatchtime()).sum() == 0) {
      // Only days with views or watchtime are stored; nothing to create, and nothing to change on the total.
      return;
    }
    long previousViews = existing != null ? Arrays.stream(existing.getViews()).sum() : 0;
    long previousWatchtime = existing != null ? Arrays.stream(existing.getWatchtime()).sum() : 0;

    AggregatedEvent updated = existing != null
        ? existing
        : new AggregatedEvent(itemDay.organization(), itemDay.itemType(), itemDay.itemId(), itemDay.day());
    updated.setViews(recomputed.getViews());
    updated.setWatchtime(recomputed.getWatchtime());

    long deltaViews = Arrays.stream(recomputed.getViews()).sum() - previousViews;
    long deltaWatchtime = Arrays.stream(recomputed.getWatchtime()).sum() - previousWatchtime;
    // Both in one transaction, so a crash between them can never leave the total out of sync with the buckets.
    aggregationDatabase.updateAggregatedEventAndTotal(updated, deltaViews, deltaWatchtime, Instant.now(clock));
  }

  /**
   * The summed up all-time totals of the items of a series.
   *
   * @param items how many items the series has, with or without statistics
   */
  public record SeriesTotal(int items, long views, long watchtime) {
  }

  /** Thrown if a re-aggregation is requested while another one is running. */
  public static class ReaggregationRunningException extends Exception {
    private static final long serialVersionUID = 1L;

    ReaggregationRunningException() {
      super("Another re-aggregation is running");
    }
  }

  /** One item on one day, the unit that is recomputed. */
  private record ItemDay(String organization, ItemType itemType, String itemId, LocalDate day) {
  }

  /** {@code StatefulJob}: Quartz never runs two ticks of this job at once, even if one overruns the interval. */
  public static class AggregationTickJob implements StatefulJob {
    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
      BasicStatisticsAggregationService service =
          (BasicStatisticsAggregationService) context.getMergedJobDataMap().get("service");
      service.runTick();
    }
  }
}
