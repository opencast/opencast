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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseServiceImpl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

public class RawEventArchiverTest {

  private static final LocalDate DAY = LocalDate.of(2026, 1, 15);

  private Path directory;

  private BasicStatisticsDatabaseServiceImpl rawEventDatabase;
  private RawEventArchive archive;
  private RawEventArchiver archiver;

  @BeforeEach
  public void setUp(@TempDir Path directory) {
    this.directory = directory;
    rawEventDatabase = new BasicStatisticsDatabaseServiceImpl();
    rawEventDatabase.setEntityManagerFactory(newEntityManagerFactory(BasicStatisticsDatabaseServiceImpl
        .PERSISTENCE_UNIT));
    rawEventDatabase.setDBSessionFactory(getDbSessionFactory());
    rawEventDatabase.activate(null);

    archive = new RawEventArchive(directory);
    archiver = new RawEventArchiver();
    archiver.setBasicStatisticsDatabaseService(rawEventDatabase);
    archiver.setArchiveForTesting(archive);
    archiver.modified(Map.of());
  }

  /** As after the first run, which only protects the raw events from retention. */
  private void registerArchive() throws Exception {
    rawEventDatabase.setProcessedUntil(RawEventArchiver.RAW_EVENT_CONSUMER, startOf(DAY.minusDays(100)));
  }

  /** Retention may be deleting the oldest day at that moment, which must not leave it half archived. */
  @Test
  public void firstRunOnlyProtectsRawEventsAndArchivesThemOnTheNextRun() throws Exception {
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 10, 0))));

    runAt(at(DAY.plusDays(2), 1, 0));
    assertEquals(startOf(DAY), processedUntil());
    assertFalse(Files.exists(directory.resolve("org")));

    runAt(at(DAY.plusDays(2), 2, 0));
    assertEquals(List.of(at(DAY, 10, 0)), timestamps("org", DAY));
    assertEquals(startOf(DAY.plusDays(2)), processedUntil());
  }

  @Test
  public void firstRunWithoutRawEventsStartsAtTheFirstIncompleteDay() throws Exception {
    runAt(at(DAY, 10, 0));

    assertEquals(startOf(DAY), processedUntil());
  }

  /** A day is only archived once no more raw events can be stored for it, 16 minutes after midnight. */
  @Test
  public void archivesCompleteDaysOnly() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 23, 50)), event("org", at(DAY.plusDays(1), 0, 5))));

    runAt(at(DAY.plusDays(1), 0, 15));
    assertFalse(Files.exists(archive.dayFile("org", DAY)));
    assertEquals(startOf(DAY), processedUntil());

    runAt(at(DAY.plusDays(1), 0, 16));
    assertEquals(List.of(at(DAY, 23, 50)), timestamps("org", DAY));
    assertFalse(Files.exists(archive.dayFile("org", DAY.plusDays(1))));
    assertEquals(startOf(DAY.plusDays(1)), processedUntil());
  }

  @Test
  public void archivesEachOrganizationSeparately() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 10, 0)), event("other", at(DAY, 11, 0)),
        event("org", at(DAY, 12, 0))));

    runAt(at(DAY.plusDays(1), 1, 0));

    assertEquals(List.of(at(DAY, 10, 0), at(DAY, 12, 0)), timestamps("org", DAY));
    assertEquals(List.of(at(DAY, 11, 0)), timestamps("other", DAY));
  }

  @Test
  public void archivedRawEventsCanBeReadBack() throws Exception {
    registerArchive();
    RawEvent watched = new RawEvent("org", at(DAY, 10, 0), Long.MAX_VALUE, ItemType.VIDEO, "item-1",
        EventType.VIDEO_WATCHED, "{\"from\":0,\"to\":35000}");
    RawEvent play = new RawEvent("org", at(DAY, 9, 59).plusMillis(123), -7L, ItemType.VIDEO, "item-1",
        EventType.VIDEO_PLAY, null);
    rawEventDatabase.createRawEvents(List.of(watched, play));

    runAt(at(DAY.plusDays(1), 1, 0));

    List<RawEvent> read = archive.readDay("org", DAY);
    assertEquals(2, read.size());
    assertEquals(play.getTimestamp(), read.get(0).getTimestamp());
    assertEquals(-7L, read.get(0).getSession());
    assertNull(read.get(0).getEventPayload());
    assertEquals("org", read.get(1).getOrganization());
    assertEquals(Long.MAX_VALUE, read.get(1).getSession());
    assertEquals(ItemType.VIDEO, read.get(1).getItemType());
    assertEquals("item-1", read.get(1).getItemId());
    assertEquals(EventType.VIDEO_WATCHED, read.get(1).getEventType());
    assertEquals("{\"from\":0,\"to\":35000}", read.get(1).getEventPayload());
  }

  @Test
  public void skipsDaysWithoutRawEvents() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 10, 0)), event("org", at(DAY.plusDays(3), 10, 0))));

    runAt(at(DAY.plusDays(5), 1, 0));

    assertEquals(List.of(DAY + ".jsonl.gz", DAY.plusDays(3) + ".jsonl.gz"), archivedFiles("org"));
    assertEquals(startOf(DAY.plusDays(5)), processedUntil());
  }

  /** E.g. after a crash between archiving a day and recording that. */
  @Test
  public void archivingADayAgainReplacesIt() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 10, 0))));
    runAt(at(DAY.plusDays(1), 1, 0));

    rawEventDatabase.setProcessedUntil(RawEventArchiver.RAW_EVENT_CONSUMER, startOf(DAY));
    runAt(at(DAY.plusDays(1), 1, 0));

    assertEquals(List.of(at(DAY, 10, 0)), timestamps("org", DAY));
    assertEquals(List.of(DAY + ".jsonl.gz"), archivedFiles("org"));
  }

  @Test
  public void neverMovesProgressBackwards() throws Exception {
    runAt(at(DAY, 10, 0));
    runAt(at(DAY.minusDays(3), 10, 0));

    assertEquals(startOf(DAY), processedUntil());
  }

  /** Otherwise, raw events would be kept in the database for the disabled archive forever. */
  @Test
  public void disablingRemovesProgress() throws Exception {
    runAt(at(DAY, 10, 0));

    archiver.modified(Map.of("enabled", "false"));
    runAt(at(DAY, 11, 0));

    assertNull(processedUntil());
  }

  @Test
  public void deletesArchivedDaysPastRetention() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY.minusDays(31), 10, 0)),
        event("org", at(DAY.minusDays(30), 10, 0))));
    runAt(at(DAY, 10, 0));
    assertEquals(2, archivedFiles("org").size());

    archiver.modified(Map.of("retention.days", "30"));
    runAt(at(DAY, 10, 0));

    assertEquals(List.of(DAY.minusDays(30) + ".jsonl.gz"), archivedFiles("org"));
  }

  @Test
  public void deletesArchivedDaysPastRetentionOnceADay() throws Exception {
    registerArchive();
    archiver.modified(Map.of("retention.days", "30"));
    runAt(at(DAY, 10, 0));
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY.minusDays(31), 10, 0))));
    rawEventDatabase.setProcessedUntil(RawEventArchiver.RAW_EVENT_CONSUMER, startOf(DAY.minusDays(31)));

    runAt(at(DAY, 11, 0));
    assertEquals(List.of(DAY.minusDays(31) + ".jsonl.gz"), archivedFiles("org"));

    runAt(at(DAY.plusDays(1), 10, 0));
    assertEquals(List.of(), archivedFiles("org"));
  }

  @Test
  public void deletesArchivedDaysPastRetentionWhileTurnedOff() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY.minusDays(31), 10, 0))));
    runAt(at(DAY, 10, 0));
    assertEquals(1, archivedFiles("org").size());

    archiver.modified(Map.of("enabled", "false", "retention.days", "30"));
    runAt(at(DAY, 11, 0));

    assertEquals(List.of(), archivedFiles("org"));
  }

  /** E.g. on a full disk: nothing of the day is kept, and it is archived on the next run. */
  @Test
  public void failingToArchiveADayLeavesNothingBehind() throws Exception {
    registerArchive();
    rawEventDatabase.createRawEvents(List.of(event("org", at(DAY, 10, 0))));
    // A directory in place of the day's file keeps it from being written
    Path blocker = archive.dayFile("org", DAY);
    Files.createDirectories(blocker);
    Files.writeString(blocker.resolve("blocker"), "");

    runAt(at(DAY.plusDays(1), 1, 0));

    assertEquals(startOf(DAY.minusDays(100)), processedUntil());
    assertEquals(List.of("blocker"), archivedFiles("org"));

    Files.delete(blocker.resolve("blocker"));
    Files.delete(blocker);
    runAt(at(DAY.plusDays(1), 2, 0));

    assertEquals(startOf(DAY.plusDays(1)), processedUntil());
    assertEquals(List.of(at(DAY, 10, 0)), timestamps("org", DAY));
  }

  @Test
  public void namesTheFileOfAnUnreadableRawEvent() throws Exception {
    Path file = archive.dayFile("org", DAY);
    Files.createDirectories(file.getParent());
    try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(file)),
        StandardCharsets.UTF_8)) {
      writer.write("{\"timestamp\":\"2026-01-15T10:00:00Z\",\"session\":1,\"itemType\":\"video\","
          + "\"itemId\":\"item-1\",\"eventType\":\"unknown\"}\n");
    }

    IOException e = assertThrows(IOException.class, () -> archive.readDay("org", DAY));

    assertTrue(e.getMessage().contains("line 1 of " + file), e.getMessage());
  }

  /** Reading one item relies on its ID being escaped the same way when writing as when looking for it. */
  @Test
  public void readsItemsWithCharactersEscapedInJson() throws Exception {
    List<String> itemIds = List.of("quote\"backslash\\", "<html>&'=", "<html>&'", "umlaut-\u00e4-\u2603");
    try (RawEventArchive.DayWriter writer = archive.writeDay(DAY)) {
      for (String itemId : itemIds) {
        writer.write(new RawEvent("org", at(DAY, 10, 0), 1L, ItemType.VIDEO, itemId, EventType.VIDEO_PLAY, null));
      }
      writer.commit();
    }

    for (String itemId : itemIds) {
      List<RawEvent> read = archive.readDay("org", DAY, ItemType.VIDEO, itemId);
      assertEquals(1, read.size(), itemId);
      assertEquals(itemId, read.get(0).getItemId());
    }
  }

  /** Otherwise, one such organization would keep all of them from being archived. */
  @Test
  public void archivesOrganizationsWhoseIdsAreNoPlainDirectoryNames() throws Exception {
    List<String> organizations = List.of("..", "../org", "a/b", "a\\b", ".hidden", "with space", "%2E", "org");
    try (RawEventArchive.DayWriter writer = archive.writeDay(DAY)) {
      for (String organization : organizations) {
        writer.write(event(organization, at(DAY, 10, 0)));
      }
      writer.commit();
    }

    for (String organization : organizations) {
      assertEquals(List.of(at(DAY, 10, 0)), timestamps(organization, DAY), organization);
      assertTrue(archive.dayFile(organization, DAY).normalize().startsWith(directory), organization);
    }
    // Each in a directory of its own, where deleting old days finds it
    try (Stream<Path> organizationDirectories = Files.list(directory)) {
      assertEquals(organizations.size(), organizationDirectories.count());
    }
    archive.deleteDaysBefore(DAY.plusDays(1));
    try (Stream<Path> files = Files.walk(directory)) {
      assertEquals(0, files.filter(Files::isRegularFile).count());
    }
  }

  private void runAt(Instant now) {
    archiver.setClockForTesting(Clock.fixed(now, ZoneOffset.UTC));
    archiver.run();
  }

  private Instant processedUntil() throws Exception {
    return rawEventDatabase.getProcessedUntil(RawEventArchiver.RAW_EVENT_CONSUMER);
  }

  private List<Instant> timestamps(String organization, LocalDate day) throws Exception {
    return archive.readDay(organization, day).stream().map(RawEvent::getTimestamp).collect(Collectors.toList());
  }

  private List<String> archivedFiles(String organization) throws Exception {
    try (Stream<Path> files = Files.walk(directory.resolve(organization))) {
      return files.filter(Files::isRegularFile).map(file -> file.getFileName().toString()).sorted()
          .collect(Collectors.toList());
    }
  }

  private static Instant at(LocalDate day, int hour, int minute) {
    return day.atTime(hour, minute).toInstant(ZoneOffset.UTC);
  }

  private static Instant startOf(LocalDate day) {
    return day.atStartOfDay(ZoneOffset.UTC).toInstant();
  }

  private static RawEvent event(String organization, Instant timestamp) {
    return new RawEvent(organization, timestamp, 1L, ItemType.VIDEO, "item-1", EventType.VIDEO_PLAY, null);
  }
}
