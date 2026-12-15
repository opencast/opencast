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

import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.URLEncoder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Raw events archived on disk, so that they can be kept for much longer than in the database.
 *
 * There is one file per organization and day, {@code <organization>/<year>/<yyyy-mm-dd>.jsonl.gz}. Each line is one
 * raw event as a JSON object, with the same field names and values as the push endpoints use, plus its session:
 * {@code timestamp}, {@code session}, {@code itemType}, {@code itemId}, {@code eventType} and, if it has one,
 * {@code eventPayload}.
 */
class RawEventArchive {

  private static final String SUFFIX = ".jsonl.gz";

  private static final Gson gson = new Gson();

  private final Path root;

  RawEventArchive(Path root) {
    this.root = root;
  }

  Path getRoot() {
    return root;
  }

  /** The file holding the raw events of the given organization and day. */
  Path dayFile(String organization, LocalDate day) {
    return root.resolve(directoryName(organization)).resolve(String.valueOf(day.getYear())).resolve(day + SUFFIX);
  }

  /** The organization's id, with what cannot be used in a directory name encoded. Usual ids stay unchanged. */
  private static String directoryName(String organization) {
    if (organization.isEmpty()) {
      throw new IllegalArgumentException("Organization id is empty");
    }
    String name = URLEncoder.encode(organization, StandardCharsets.UTF_8);
    return name.startsWith(".") ? "%2E" + name.substring(1) : name;
  }

  /**
   * Starts writing a day's raw events. Nothing is replaced until {@link DayWriter#commit()}, so a day is never half
   * archived.
   */
  DayWriter writeDay(LocalDate day) {
    return new DayWriter(day);
  }

  /** Writes the raw events of one day, of all organizations. */
  final class DayWriter implements AutoCloseable {

    private final LocalDate day;
    private final Map<String, Writer> writers = new HashMap<>();
    private final Map<String, Path> temporaryFiles = new HashMap<>();
    private boolean committed = false;

    private DayWriter(LocalDate day) {
      this.day = day;
    }

    /** Adds a raw event. A file is only created for organizations with raw events on that day. */
    void write(RawEvent event) throws IOException {
      Writer writer = writers.get(event.getOrganization());
      if (writer == null) {
        Path file = dayFile(event.getOrganization(), day);
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling("." + file.getFileName() + ".tmp");
        temporaryFiles.put(event.getOrganization(), temporary);
        writer = new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(temporary)),
            StandardCharsets.UTF_8);
        writers.put(event.getOrganization(), writer);
      }
      writer.write(toJson(event));
      writer.write('\n');
    }

    /**
     * Replaces what was archived for the day before with the raw events written. Once this returns, they are on disk,
     * even after a power loss, so the database may delete its copy.
     */
    void commit() throws IOException {
      for (Writer writer : writers.values()) {
        writer.close();
      }
      for (Path temporary : temporaryFiles.values()) {
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
          channel.force(true);
        }
      }
      for (Map.Entry<String, Path> temporary : temporaryFiles.entrySet()) {
        Path file = dayFile(temporary.getKey(), day);
        try {
          Files.move(temporary.getValue(), file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
          Files.move(temporary.getValue(), file, StandardCopyOption.REPLACE_EXISTING);
        }
        forceDirectory(file.getParent());
      }
      committed = true;
    }

    /** Discards what was written, unless it has been committed. */
    @Override
    public void close() throws IOException {
      if (committed) {
        return;
      }
      for (Writer writer : writers.values()) {
        try {
          writer.close();
        } catch (IOException e) {
          // Discarded anyway
        }
      }
      for (Path temporary : temporaryFiles.values()) {
        Files.deleteIfExists(temporary);
      }
    }
  }

  /** Reads the raw events archived for the given organization and day, or none if nothing is archived for it. */
  List<RawEvent> readDay(String organization, LocalDate day) throws IOException {
    return readDay(organization, day, null, null);
  }

  /**
   * Reads the raw events of one item archived for the given organization and day, or none if nothing is archived for
   * it. With {@code itemType} and {@code itemId} being {@code null}, reads the raw events of all items.
   */
  List<RawEvent> readDay(String organization, LocalDate day, ItemType itemType, String itemId)
          throws IOException {
    Path file = dayFile(organization, day);
    List<RawEvent> events = new ArrayList<>();
    if (!Files.exists(file)) {
      return events;
    }
    // Cheaper than parsing every line, as a day holds the raw events of all items
    String itemIdJson = itemId == null ? null : "\"itemId\":" + gson.toJson(itemId);
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
        new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
      String line;
      for (int number = 1; (line = reader.readLine()) != null; number++) {
        if (itemIdJson != null && !line.contains(itemIdJson)) {
          continue;
        }
        RawEvent event;
        try {
          event = fromJson(organization, line);
        } catch (RuntimeException e) {
          throw new IOException("Cannot read raw event in line " + number + " of " + file, e);
        }
        if (itemId == null || (event.getItemType() == itemType && event.getItemId().equals(itemId))) {
          events.add(event);
        }
      }
    }
    return events;
  }

  /** The days archived for the given organization. */
  NavigableSet<LocalDate> days(String organization) throws IOException {
    Path directory = dayFile(organization, LocalDate.EPOCH).getParent().getParent();
    NavigableSet<LocalDate> days = new TreeSet<>();
    if (!Files.isDirectory(directory)) {
      return days;
    }
    try (DirectoryStream<Path> years = Files.newDirectoryStream(directory, Files::isDirectory)) {
      for (Path year : years) {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(year, "*" + SUFFIX)) {
          for (Path file : files) {
            LocalDate day = parseDay(file);
            if (day != null) {
              days.add(day);
            }
          }
        }
      }
    }
    return days;
  }

  /**
   * Deletes the archived days before the given one, of all organizations.
   *
   * @return the number of files deleted
   */
  int deleteDaysBefore(LocalDate day) throws IOException {
    int deleted = 0;
    if (!Files.isDirectory(root)) {
      return deleted;
    }
    try (DirectoryStream<Path> organizations = Files.newDirectoryStream(root, Files::isDirectory)) {
      for (Path organization : organizations) {
        try (DirectoryStream<Path> years = Files.newDirectoryStream(organization, Files::isDirectory)) {
          for (Path year : years) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(year, "*" + SUFFIX)) {
              for (Path file : files) {
                LocalDate fileDay = parseDay(file);
                if (fileDay != null && fileDay.isBefore(day)) {
                  Files.delete(file);
                  deleted++;
                }
              }
            }
          }
        }
      }
    }
    return deleted;
  }

  /** Writes a directory's entries to disk, i.e. a file moved into it. */
  private static void forceDirectory(Path directory) throws IOException {
    try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
      channel.force(true);
    } catch (AccessDeniedException e) {
      // Directories cannot be opened on Windows
    }
  }

  private static LocalDate parseDay(Path file) {
    String name = file.getFileName().toString();
    try {
      return LocalDate.parse(name.substring(0, name.length() - SUFFIX.length()));
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static String toJson(RawEvent event) {
    JsonObject json = new JsonObject();
    json.addProperty("timestamp", event.getTimestamp().toString());
    json.addProperty("session", event.getSession());
    json.addProperty("itemType", event.getItemType().getApiName());
    json.addProperty("itemId", event.getItemId());
    json.addProperty("eventType", event.getEventType().getApiName());
    if (event.getEventPayload() != null) {
      json.add("eventPayload", JsonParser.parseString(event.getEventPayload()));
    }
    return gson.toJson(json);
  }

  private static RawEvent fromJson(String organization, String line) {
    JsonObject json = JsonParser.parseString(line).getAsJsonObject();
    String itemType = json.get("itemType").getAsString();
    String eventType = json.get("eventType").getAsString();
    return new RawEvent(organization,
        Instant.parse(json.get("timestamp").getAsString()),
        json.get("session").getAsLong(),
        ItemType.fromApiName(itemType).orElseThrow(() -> new IllegalStateException("Unknown item type " + itemType)),
        json.get("itemId").getAsString(),
        EventType.fromApiName(eventType).orElseThrow(() -> new IllegalStateException("Unknown event type "
            + eventType)),
        json.has("eventPayload") ? json.get("eventPayload").toString() : null);
  }
}
