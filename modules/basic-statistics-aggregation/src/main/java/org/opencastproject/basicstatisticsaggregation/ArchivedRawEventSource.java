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

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;

/**
 * The raw events of one item: from the archive for the days from its first to its last archived day, and from the
 * database for all others. Each day is read from only one of them, as archived days can still be in the database. A
 * day in between without a file had no raw events of the organization.
 *
 * Archived days are kept in memory while they can still be needed by a caller going through the days in order:
 * recomputing a day also reads its neighbors.
 */
class ArchivedRawEventSource implements RawEventSource {

  private final RawEventArchive archive;
  private final String organization;
  private final ItemType itemType;
  private final String itemId;
  private final RawEventSource stored;

  private final Map<LocalDate, List<RawEvent>> readDays = new HashMap<>();
  private NavigableSet<LocalDate> archivedDays;

  ArchivedRawEventSource(RawEventArchive archive, String organization, ItemType itemType, String itemId,
      RawEventSource stored) {
    this.archive = archive;
    this.organization = organization;
    this.itemType = itemType;
    this.itemId = itemId;
    this.stored = stored;
  }

  @Override
  public List<RawEvent> get(Instant from, Instant to) throws BasicStatisticsDatabaseException, IOException {
    readDays.keySet().removeIf(day -> day.isBefore(toDay(from).minusDays(1)));
    NavigableSet<LocalDate> days = archivedDays();
    if (days.isEmpty()) {
      return stored.get(from, to);
    }
    // The archive holds [archiveStart, archiveEnd) of the requested range
    Instant archiveStart = latest(from, startOf(days.first()));
    Instant archiveEnd = earliest(to, startOf(days.last().plusDays(1)));
    if (!archiveStart.isBefore(archiveEnd)) {
      return stored.get(from, to);
    }
    List<RawEvent> events = new ArrayList<>();
    if (from.isBefore(archiveStart)) {
      events.addAll(stored.get(from, archiveStart));
    }
    for (LocalDate day = toDay(archiveStart); startOf(day).isBefore(archiveEnd); day = day.plusDays(1)) {
      if (!days.contains(day)) {
        continue;
      }
      for (RawEvent event : archivedDay(day)) {
        if (!event.getTimestamp().isBefore(archiveStart) && event.getTimestamp().isBefore(archiveEnd)) {
          events.add(event);
        }
      }
    }
    if (archiveEnd.isBefore(to)) {
      events.addAll(stored.get(archiveEnd, to));
    }
    return events;
  }

  /** The first day archived for the organization, or {@code null} if nothing is archived for it. */
  LocalDate firstArchivedDay() throws IOException {
    NavigableSet<LocalDate> days = archivedDays();
    return days.isEmpty() ? null : days.first();
  }

  private List<RawEvent> archivedDay(LocalDate day) throws IOException {
    List<RawEvent> events = readDays.get(day);
    if (events == null) {
      events = archive.readDay(organization, day, itemType, itemId);
      readDays.put(day, events);
    }
    return events;
  }

  private NavigableSet<LocalDate> archivedDays() throws IOException {
    if (archivedDays == null) {
      archivedDays = archive.days(organization);
    }
    return archivedDays;
  }

  private static Instant latest(Instant a, Instant b) {
    return a.isAfter(b) ? a : b;
  }

  private static Instant earliest(Instant a, Instant b) {
    return a.isBefore(b) ? a : b;
  }

  private static LocalDate toDay(Instant instant) {
    return instant.atZone(ZoneOffset.UTC).toLocalDate();
  }

  private static Instant startOf(LocalDate day) {
    return day.atStartOfDay(ZoneOffset.UTC).toInstant();
  }
}
