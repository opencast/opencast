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

import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseException;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseService;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Archives raw events to disk once their day is complete, see {@link RawEventArchive}. This way they can be kept for
 * much longer than in the database, e.g. to aggregate them again with an improved algorithm.
 *
 * Like aggregation, this must only run on a single node in the cluster. It records how far it has archived raw events
 * as a {@link org.opencastproject.basicstatistics.RawEventConsumerProgress}, so that they are not deleted from the
 * database before.
 */
@Component(
    property = {
        "service.description=Basic Statistics Raw Event Archiver",
    },
    immediate = true,
    service = RawEventArchiver.class
)
public class RawEventArchiver {

  private static final Logger logger = LoggerFactory.getLogger(RawEventArchiver.class);

  /** Name under which the archiver records how far it has archived raw events. */
  static final String RAW_EVENT_CONSUMER = "archive";

  /** Framework property for the archive directory. */
  static final String ARCHIVE_DIR_KEY = "org.opencastproject.basicstatistics.archive.dir";

  private static final String ENABLED_KEY = "enabled";

  private static final String RETENTION_DAYS_KEY = "retention.days";

  private static final long RUN_INTERVAL_MINUTES = 60;

  private BasicStatisticsDatabaseService rawEventDatabase;

  private RawEventArchive archive;

  private Clock clock = Clock.systemUTC();

  private volatile boolean enabled = true;

  /** How many days of archived raw events to keep. 0 keeps them forever. */
  private volatile long retentionDays = 0;

  private ScheduledExecutorService executor;

  /** The day before which archived days were deleted last, so that this is only done once a day. */
  private LocalDate deletedBefore;

  @Reference
  public void setBasicStatisticsDatabaseService(BasicStatisticsDatabaseService rawEventDatabase) {
    this.rawEventDatabase = rawEventDatabase;
  }

  RawEventArchive getArchive() {
    return archive;
  }

  void setArchiveForTesting(RawEventArchive archive) {
    this.archive = archive;
  }

  void setClockForTesting(Clock clock) {
    this.clock = clock;
  }

  @Activate
  void activate(ComponentContext cc, Map<String, Object> properties) {
    String directory = Objects.toString(cc.getBundleContext().getProperty(ARCHIVE_DIR_KEY), "").trim();
    archive = new RawEventArchive(directory.isEmpty()
        ? Paths.get(cc.getBundleContext().getProperty("org.opencastproject.storage.dir"), "basic-statistics-archive")
        : Paths.get(directory));
    modified(properties);

    executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
      Thread thread = new Thread(runnable, "basic-statistics-archive");
      thread.setDaemon(true);
      return thread;
    });
    executor.scheduleWithFixedDelay(this::run, 0, RUN_INTERVAL_MINUTES, TimeUnit.MINUTES);
  }

  @Modified
  void modified(Map<String, Object> properties) {
    enabled = !"false".equalsIgnoreCase(Objects.toString(properties.get(ENABLED_KEY), "true").trim());
    if (enabled) {
      logger.info("Archiving basic statistics raw events to {}", archive.getRoot());
    } else {
      logger.info("Not archiving basic statistics raw events");
    }
    String retention = Objects.toString(properties.get(RETENTION_DAYS_KEY), "0").trim();
    try {
      retentionDays = Math.max(0, Long.parseLong(retention));
    } catch (NumberFormatException e) {
      logger.warn("Invalid value '{}' for {}, keeping archived raw events forever", retention, RETENTION_DAYS_KEY);
      retentionDays = 0;
    }
  }

  @Deactivate
  void deactivate() {
    executor.shutdownNow();
  }

  /** Archives all complete days not archived yet, and deletes the ones past retention. */
  void run() {
    try {
      if (enabled) {
        archiveCompleteDays();
      } else {
        // Otherwise, its progress would keep raw events in the database forever
        rawEventDatabase.deleteConsumerProgress(RAW_EVENT_CONSUMER);
      }
      if (retentionDays > 0) {
        LocalDate before = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(retentionDays);
        if (!before.equals(deletedBefore)) {
          int deleted = archive.deleteDaysBefore(before);
          if (deleted > 0) {
            logger.info("Deleted {} basic statistics archive files from before {}", deleted, before);
          }
          deletedBefore = before;
        }
      }
    } catch (BasicStatisticsDatabaseException | IOException | RuntimeException e) {
      logger.warn("Failed to archive basic statistics raw events, trying again in an hour. Until then, they are kept "
          + "in the database.", e);
    }
  }

  private void archiveCompleteDays() throws BasicStatisticsDatabaseException, IOException {
    // A day is complete once no more raw events can be stored for it.
    LocalDate firstIncomplete = toDay(clock.instant().minus(BasicStatisticsAggregationService.MAX_STORAGE_DELAY));
    Instant processedUntil = rawEventDatabase.getProcessedUntil(RAW_EVENT_CONSUMER);
    if (processedUntil == null) {
      // Until now, nothing kept retention from deleting raw events, and it may be deleting the oldest day right now.
      // So that it is never archived half, the raw events are only protected now, and archived on the next run.
      Instant oldest = rawEventDatabase.getOldestRawEventTimestamp(Instant.EPOCH);
      LocalDate from = oldest == null || !toDay(oldest).isBefore(firstIncomplete) ? firstIncomplete : toDay(oldest);
      rawEventDatabase.setProcessedUntil(RAW_EVENT_CONSUMER, startOf(from));
      return;
    }
    while (true) {
      // Days without raw events are skipped
      Instant oldest = rawEventDatabase.getOldestRawEventTimestamp(processedUntil);
      if (oldest == null || !toDay(oldest).isBefore(firstIncomplete)) {
        Instant done = startOf(firstIncomplete);
        if (done.isAfter(processedUntil)) {
          rawEventDatabase.setProcessedUntil(RAW_EVENT_CONSUMER, done);
        }
        return;
      }
      LocalDate day = toDay(oldest);
      archiveDay(day);
      processedUntil = startOf(day.plusDays(1));
      rawEventDatabase.setProcessedUntil(RAW_EVENT_CONSUMER, processedUntil);
    }
  }

  private void archiveDay(LocalDate day) throws BasicStatisticsDatabaseException, IOException {
    long count = 0;
    try (RawEventArchive.DayWriter writer = archive.writeDay(day)) {
      // An hour at a time, so that a busy day is never loaded at once
      Instant end = startOf(day.plusDays(1));
      for (Instant hour = startOf(day); hour.isBefore(end); hour = hour.plus(Duration.ofHours(1))) {
        for (RawEvent event : rawEventDatabase.getRawEvents(hour, hour.plus(Duration.ofHours(1)))) {
          writer.write(event);
          count++;
        }
      }
      writer.commit();
    }
    logger.info("Archived {} basic statistics raw events of {}", count, day);
  }

  private static LocalDate toDay(Instant instant) {
    return instant.atZone(ZoneOffset.UTC).toLocalDate();
  }

  private static Instant startOf(LocalDate day) {
    return day.atStartOfDay(ZoneOffset.UTC).toInstant();
  }
}
