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
 * The raw events of one item, read from the archive for the days archived already, and from the database for the
 * later ones. Each day is read from exactly one of them, as archived days can still be in the database, too.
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
    // Archived before this, stored from this on
    Instant split = from.isAfter(archivedUntil) ? from : to.isBefore(archivedUntil) ? to : archivedUntil;
    List<RawEvent> events = new ArrayList<>();
    LocalDate firstDay = firstArchivedDay();
    if (split.isAfter(from) && firstDay != null) {
      LocalDate day = toDay(from).isBefore(firstDay) ? firstDay : toDay(from);
      for (; startOf(day).isBefore(split); day = day.plusDays(1)) {
        for (RawEvent event : archivedDay(day)) {
          if (!event.getTimestamp().isBefore(from) && event.getTimestamp().isBefore(split)) {
            events.add(event);
          }
        }
      }
    }
    if (to.isAfter(split)) {
      events.addAll(stored.get(split, to));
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

  private static LocalDate toDay(Instant instant) {
    return instant.atZone(ZoneOffset.UTC).toLocalDate();
  }

  private static Instant startOf(LocalDate day) {
    return day.atStartOfDay(ZoneOffset.UTC).toInstant();
  }
}
