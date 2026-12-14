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

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseException;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseService;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseException;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseService;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Continuously (re-)aggregates raw basic-statistics events into hourly view/watchtime buckets.
 *
 * Must only run on a single node in the cluster. Each tick finds which items have new raw activity since the
 * last tick, then fully re-scans and recomputes each affected item's day from the complete raw event log (raw
 * events are immutable, so this is always safe/idempotent) rather than trying to incrementally track partial
 * state across ticks.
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

  private static final Logger logger = LoggerFactory.getLogger(BasicStatisticsAggregationService.class);

  private Scheduler quartz = null;

  private BasicStatisticsDatabaseService rawEventDatabase;
  private BasicStatisticsAggregationDatabaseService aggregationDatabase;
  private OpenSearchIndex openSearchIndex;
  private OrganizationDirectoryService organizationDirectoryService;
  private SecurityService securityService;

  private DurationLookup durationLookup;

  /** Test seam: {@link #durationLookup} is otherwise only ever built internally, in {@link #activate}. */
  void setDurationLookupForTesting(DurationLookup durationLookup) {
    this.durationLookup = durationLookup;
  }

  @Reference
  public void setBasicStatisticsDatabaseService(BasicStatisticsDatabaseService rawEventDatabase) {
    this.rawEventDatabase = rawEventDatabase;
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
   * Get the all-time view/watchtime total for an item, scoped to the current request's organization.
   */
  public AggregatedTotal getTotal(ItemType itemType, String itemId)
          throws BasicStatisticsAggregationDatabaseException {
    return aggregationDatabase.getTotal(securityService.getOrganization().getId(), itemType, itemId);
  }

  /**
   * Get the hourly view/watchtime buckets for an item over the given (inclusive) day range, scoped to the current
   * request's organization. Only days with at least one recorded view are included.
   */
  public List<AggregatedEvent> getAggregatedEvents(ItemType itemType, String itemId, LocalDate from, LocalDate to)
          throws BasicStatisticsAggregationDatabaseException {
    return aggregationDatabase.getAggregatedEvents(securityService.getOrganization().getId(), itemType, itemId,
        from, to);
  }

  /**
   * Re-aggregate one item over the given day range (or, if {@code from}/{@code to} are null, all recorded
   * history), scoped to the current request's organization.
   *
   * @return the number of days recomputed
   */
  public int reaggregate(ItemType itemType, String itemId, LocalDate from, LocalDate to)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException {
    String organization = securityService.getOrganization().getId();
    Instant rangeStart = from != null ? from.atStartOfDay(ZoneOffset.UTC).toInstant() : Instant.EPOCH;
    Instant rangeEnd = to != null ? to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant() : Instant.now();

    List<RawEvent> events = rawEventDatabase.getRawEvents(organization, itemType, itemId, rangeStart,
        rangeEnd);

    Set<ItemDay> touched = new HashSet<>();
    for (RawEvent event : events) {
      touched.add(new ItemDay(organization, itemType, itemId,
          event.getTimestamp().atZone(ZoneOffset.UTC).toLocalDate()));
    }

    for (ItemDay day : touched) {
      reaggregateDay(day);
    }

    return touched.size();
  }

  /**
   * Run one aggregation tick: find items with new raw activity since the last tick, and fully recompute the
   * affected days.
   */
  void runTick() {
    try {
      long cursor = aggregationDatabase.getCursor();
      // The cursor is a raw event id, assigned from a single sequence shared by all item types, so one cursor
      // position is meaningful across all of them; only the lookup itself needs to be repeated per type.
      List<RawEvent> newEvents = new ArrayList<>();
      for (ItemType itemType : ItemType.values()) {
        newEvents.addAll(rawEventDatabase.getRawEventsSince(itemType, cursor));
      }
      if (newEvents.isEmpty()) {
        return;
      }

      Set<ItemDay> touched = new HashSet<>();
      long maxId = cursor;
      for (RawEvent event : newEvents) {
        touched.add(new ItemDay(event.getOrganization(), event.getItemType(), event.getItemId(),
            event.getTimestamp().atZone(ZoneOffset.UTC).toLocalDate()));
        if (event.getId() > maxId) {
          maxId = event.getId();
        }
      }

      for (ItemDay itemDay : touched) {
        reaggregateDay(itemDay);
      }

      aggregationDatabase.setCursor(maxId);
    } catch (BasicStatisticsDatabaseException | BasicStatisticsAggregationDatabaseException e) {
      logger.warn("Failed to run basic statistics aggregation tick", e);
    }
  }

  /** Synchronized: {@link #runTick} and {@link #reaggregate} can otherwise call this for the same item/day at once. */
  private synchronized void reaggregateDay(ItemDay itemDay)
          throws BasicStatisticsDatabaseException, BasicStatisticsAggregationDatabaseException {
    Instant dayStart = itemDay.day().atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant dayEnd = dayStart.plusSeconds(24 * 60 * 60);

    List<RawEvent> marginEvents = rawEventDatabase.getRawEvents(itemDay.organization(), itemDay.itemType(),
        itemDay.itemId(), dayStart.minus(DAY_BOUNDARY_MARGIN), dayEnd.plus(DAY_BOUNDARY_MARGIN));
    HourlyBuckets recomputed = ViewCorrelator.correlate(marginEvents, dayStart, itemDay.organization(),
        itemDay.itemId(), durationLookup);

    AggregatedEvent existing = aggregationDatabase.getAggregatedEvent(itemDay.organization(), itemDay.itemType(),
        itemDay.itemId(), itemDay.day());
    if (existing == null && Arrays.stream(recomputed.getViews()).sum() == 0) {
      // Only days with at least one view are stored; nothing to create, and nothing to change on the total.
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
    aggregationDatabase.updateAggregatedEventAndTotal(updated, deltaViews, deltaWatchtime);
  }

  /**
   * Used only within a single {@link #runTick()} call to collect the distinct set of item-days that need
   * re-aggregating.
   */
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
