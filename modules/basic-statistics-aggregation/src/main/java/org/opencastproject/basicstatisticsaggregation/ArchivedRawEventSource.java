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

/**
 * The raw events of one item, read from the archive for the days it holds, and from the database for the others: the
 * later days not archived yet, and the earlier ones the archive has deleted already but the database may still hold.
 * Each day is read from exactly one of them, as archived days can still be in the database, too.
 *
 * Archived days are only read once: recomputing a day also reads its neighbors, so consecutive days are read more
 * than once.
 */
class ArchivedRawEventSource implements RawEventSource {

  private final RawEventArchive archive;
  private final String organization;
  private final ItemType itemType;
  private final String itemId;
  /** The start of the first day that is not archived */
  private final Instant archivedUntil;
  private final RawEventSource stored;

  private final Map<LocalDate, List<RawEvent>> archivedDays = new HashMap<>();
  private LocalDate firstArchivedDay;
  private boolean firstArchivedDayKnown = false;

  ArchivedRawEventSource(RawEventArchive archive, String organization, ItemType itemType, String itemId,
      Instant archivedUntil, RawEventSource stored) {
    this.archive = archive;
    this.organization = organization;
    this.itemType = itemType;
    this.itemId = itemId;
    this.archivedUntil = archivedUntil;
    this.stored = stored;
  }

  @Override
  public List<RawEvent> get(Instant from, Instant to) throws BasicStatisticsDatabaseException, IOException {
    LocalDate firstDay = firstArchivedDay();
    if (firstDay == null) {
      return stored.get(from, to);
    }
    // The archive holds [archiveStart, archiveEnd) of the requested range
    Instant archiveStart = latest(from, startOf(firstDay));
    Instant archiveEnd = earliest(to, archivedUntil);
    if (!archiveStart.isBefore(archiveEnd)) {
      return stored.get(from, to);
    }
    List<RawEvent> events = new ArrayList<>();
    if (from.isBefore(archiveStart)) {
      events.addAll(stored.get(from, archiveStart));
    }
    for (LocalDate day = toDay(archiveStart); startOf(day).isBefore(archiveEnd); day = day.plusDays(1)) {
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

  private List<RawEvent> archivedDay(LocalDate day) throws IOException {
    List<RawEvent> events = archivedDays.get(day);
    if (events == null) {
      events = archive.readDay(organization, day, itemType, itemId);
      archivedDays.put(day, events);
    }
    return events;
  }

  private LocalDate firstArchivedDay() throws IOException {
    if (!firstArchivedDayKnown) {
      firstArchivedDay = archive.firstDay(organization);
      firstArchivedDayKnown = true;
    }
    return firstArchivedDay;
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
