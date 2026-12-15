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

import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class ArchivedRawEventSourceTest {

  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);
  private static final long ARCHIVED = 1L;
  private static final long STORED = 2L;

  private RawEventArchive archive;
  /** The ranges read from the database */
  private final List<String> storedReads = new ArrayList<>();
  /** The raw events in the database, one per hour of the three days */
  private final List<RawEvent> stored = new ArrayList<>();

  @BeforeEach
  public void setUp(@TempDir Path directory) throws Exception {
    archive = new RawEventArchive(directory);
    // The archive holds the same days as the database, but only the first one counts as archived
    for (LocalDate day : List.of(DAY, DAY.plusDays(1), DAY.plusDays(2))) {
      try (RawEventArchive.DayWriter writer = archive.writeDay(day)) {
        for (int hour = 0; hour < 24; hour++) {
          writer.write(event("item", ARCHIVED, at(day, hour)));
          writer.write(event("other-item", ARCHIVED, at(day, hour)));
          stored.add(event("item", STORED, at(day, hour)));
        }
        writer.commit();
      }
    }
  }

  private ArchivedRawEventSource source(Instant archivedUntil) {
    return new ArchivedRawEventSource(archive, "org", ItemType.VIDEO, "item", archivedUntil, (from, to) -> {
      storedReads.add(from + "/" + to);
      return stored.stream().filter(event -> !event.getTimestamp().isBefore(from) && event.getTimestamp().isBefore(to))
          .collect(Collectors.toList());
    });
  }

  /** Each day is read from exactly one place, with the switch at midnight, even if it is in both. */
  @Test
  public void readsArchivedDaysFromTheArchiveAndLaterOnesFromTheDatabase() throws Exception {
    List<RawEvent> events = source(at(DAY.plusDays(1), 0)).get(at(DAY, 18), at(DAY.plusDays(1), 6));

    assertEquals(List.of(
        "18:00 archived", "19:00 archived", "20:00 archived", "21:00 archived", "22:00 archived", "23:00 archived",
        "00:00 stored", "01:00 stored", "02:00 stored", "03:00 stored", "04:00 stored", "05:00 stored"),
        describe(events));
    assertEquals(List.of(at(DAY.plusDays(1), 0) + "/" + at(DAY.plusDays(1), 6)), storedReads);
  }

  @Test
  public void readsOnlyTheArchiveForArchivedDays() throws Exception {
    List<RawEvent> events = source(at(DAY.plusDays(2), 0)).get(at(DAY, 22), at(DAY.plusDays(1), 2));

    assertEquals(List.of("22:00 archived", "23:00 archived", "00:00 archived", "01:00 archived"), describe(events));
    assertEquals(List.of(), storedReads);
  }

  @Test
  public void readsOnlyTheDatabaseAfterTheArchive() throws Exception {
    List<RawEvent> events = source(at(DAY, 0)).get(at(DAY.plusDays(1), 22), at(DAY.plusDays(2), 1));

    assertEquals(List.of("22:00 stored", "23:00 stored", "00:00 stored"), describe(events));
  }

  /** E.g. when re-aggregating all of an item's history */
  @Test
  public void startsReadingTheArchiveAtItsFirstDay() throws Exception {
    List<RawEvent> events = source(at(DAY.plusDays(1), 0)).get(Instant.EPOCH, at(DAY, 2));

    assertEquals(List.of("00:00 archived", "01:00 archived"), describe(events));
  }

  /** E.g. when the archive keeps raw events for a shorter time than the database */
  @Test
  public void readsDaysTheArchiveHasDeletedFromTheDatabase() throws Exception {
    archive.deleteDaysBefore(DAY.plusDays(1));

    List<RawEvent> events = source(at(DAY.plusDays(2), 0)).get(at(DAY, 22), at(DAY.plusDays(1), 2));

    assertEquals(List.of("22:00 stored", "23:00 stored", "00:00 archived", "01:00 archived"), describe(events));
    assertEquals(List.of(at(DAY, 22) + "/" + at(DAY.plusDays(1), 0)), storedReads);
  }

  @Test
  public void readsOnlyTheDatabaseIfTheArchiveIsEmpty() throws Exception {
    archive.deleteDaysBefore(DAY.plusDays(3));

    List<RawEvent> events = source(at(DAY.plusDays(2), 0)).get(at(DAY, 22), at(DAY.plusDays(1), 2));

    assertEquals(List.of("22:00 stored", "23:00 stored", "00:00 stored", "01:00 stored"), describe(events));
  }

  private static List<String> describe(List<RawEvent> events) {
    return events.stream()
        .map(event -> event.getTimestamp().toString().substring(11, 16) + " "
            + (event.getSession() == ARCHIVED ? "archived" : "stored"))
        .collect(Collectors.toList());
  }

  private static Instant at(LocalDate day, int hour) {
    return day.atTime(hour, 0).toInstant(ZoneOffset.UTC);
  }

  private static RawEvent event(String itemId, long session, Instant timestamp) {
    return new RawEvent("org", timestamp, session, ItemType.VIDEO, itemId, EventType.VIDEO_PLAY, null);
  }
}
