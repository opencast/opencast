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

import org.opencastproject.basicstatistics.EventPayload;
import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.RawEvent;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Turns one item's raw events for a single day into hourly view/watchtime buckets.
 *
 * A view is a video:play event, video:watched events summing to at least
 * {@code min(30s, 70% of video length)}, and at least one file-fetch event, all sharing the same session
 * hash. A video:watched event is attributed to the closest preceding video:play event; a
 * file-fetch event may match a video:play up to 30s in the future, to tolerate clock skew. A
 * session is capped at 4 counted views per item per day.
 *
 * A session may span midnight; the caller passes events from a margin around the day too, so the play and its
 * watched/fetch events are seen together regardless of which side of midnight they fall on. The view is counted
 * on the day its play falls on, and watchtime is split by the hour it actually happened in.
 */
public final class ViewCorrelator {

  private static final Logger logger = LoggerFactory.getLogger(ViewCorrelator.class);

  /** Minimum watch time (seconds) required for a view, regardless of video length. */
  static final long MIN_VIEW_SECONDS = 30;

  /** Fraction of the video's total length that alone is enough to count as a view. */
  static final double VIEW_LENGTH_FRACTION = 0.7;

  /** How far a file-fetch event may precede its matching play event and still count (clock skew tolerance). */
  static final Duration ALLOWED_CLOCK_SKEW = Duration.ofSeconds(30);

  /** Limits how much watch time a single "video:watched" event may contribute, relative to real elapsed time. */
  static final double WATCHED_EVENT_RATE_CAP = 2.5;

  /** Maximum number of views a single session can generate for one item per day. */
  static final int MAX_VIEWS_PER_SESSION_PER_DAY = 4;

  private ViewCorrelator() {
  }

  /**
   * @param events events of the day being computed, plus enough margin on either side to see a session that
   *     spans midnight in full; only the slice of it that actually falls on {@code dayStart}'s day is counted
   *     into the returned buckets
   * @param dayStart the start (UTC) of the day being computed
   */
  public static HourlyBuckets correlate(List<RawEvent> events, Instant dayStart, String organization, String itemId,
      DurationLookup durationLookup) {
    int[] views = new int[HourlyBuckets.HOURS_PER_DAY];
    long[] watchtime = new long[HourlyBuckets.HOURS_PER_DAY];

    long viewThreshold = durationLookup.getDurationSeconds(organization, itemId)
        .map(duration -> Math.max(1, Math.min(MIN_VIEW_SECONDS, (long) (duration * VIEW_LENGTH_FRACTION))))
        .orElse(MIN_VIEW_SECONDS);

    Map<Long, List<RawEvent>> bySession = events.stream()
        .collect(Collectors.groupingBy(RawEvent::getSession));

    for (List<RawEvent> sessionEvents : bySession.values()) {
      correlateSession(sessionEvents, dayStart, viewThreshold, views, watchtime);
    }

    return new HourlyBuckets(views, watchtime);
  }

  private static void correlateSession(List<RawEvent> sessionEvents, Instant dayStart, long viewThreshold,
      int[] views, long[] watchtime) {
    // Order ascending by playTimestamp, since events are processed in chronological order.
    List<RawEvent> sorted = sessionEvents.stream()
        .sorted(Comparator.comparing(RawEvent::getTimestamp))
        .collect(Collectors.toList());

    // Two passes: a fetch may precede its play by up to ALLOWED_CLOCK_SKEW, so every group must already exist
    // before any watched/fetch event is matched against it, even one chronologically earlier than its play.
    List<PlayGroup> groups = new ArrayList<>();
    for (RawEvent event : sorted) {
      if (event.getEventType() == EventType.VIDEO_PLAY) {
        groups.add(new PlayGroup(event.getTimestamp()));
      }
    }

    for (RawEvent event : sorted) {
      if (event.getEventType() == EventType.VIDEO_WATCHED) {
        findClosestGroupAtOrBefore(groups, event.getTimestamp())
            .ifPresent(group -> applyWatched(group, event, dayStart));
      } else if (event.getEventType() == EventType.FETCH_FILE) {
        findClosestGroupAtOrBefore(groups, event.getTimestamp().plus(ALLOWED_CLOCK_SKEW))
            .ifPresent(group -> group.hasFetch = true);
      }
    }

    // A session spanning midnight is reconstructed identically by both days it touches (each queries a margin
    // past its own boundary); each one counts only its own slice, by relative hour, so nothing is counted twice.
    int countedViews = 0;
    for (PlayGroup group : groups) {
      boolean qualifiesAsView = group.hasFetch && group.watchedSeconds >= viewThreshold;
      int playHour = relativeHour(group.playTimestamp, dayStart);
      if (qualifiesAsView && isWithinDay(playHour) && countedViews < MAX_VIEWS_PER_SESSION_PER_DAY) {
        views[playHour]++;
        countedViews++;
      }
      if (group.hasFetch) {
        for (Map.Entry<Integer, Long> entry : group.watchtimeByHour.entrySet()) {
          if (isWithinDay(entry.getKey())) {
            watchtime[entry.getKey()] += entry.getValue();
          }
        }
      }
    }
  }

  private static void applyWatched(PlayGroup group, RawEvent event, Instant dayStart) {
    String storedPayload = event.getEventPayload();
    EventPayload.VideoWatched payload;
    try {
      JsonElement payloadJson = storedPayload == null ? null : JsonParser.parseString(storedPayload);
      payload = (EventPayload.VideoWatched) RawEvent.parsePayload(EventType.VIDEO_WATCHED, payloadJson)
          .orElseThrow();
    } catch (RuntimeException e) {
      // A single malformed event must not abort aggregation for every other item/day in the same tick; the
      // event is dropped as if it never happened, contributing no watch time.
      logger.warn("Skipping malformed video:watched payload, raw event {} (item {} in organization {})",
          event.getId(), event.getItemId(), event.getOrganization(), e);
      return;
    }
    // from/to are video_timestamps: milliseconds since the video's start, not seconds.
    long claimedSeconds = Math.max(0, (payload.to() - payload.from()) / 1000);

    Instant since = group.lastWatchedTimestamp != null ? group.lastWatchedTimestamp : group.playTimestamp;
    long elapsedSeconds = Math.max(0, Duration.between(since, event.getTimestamp()).getSeconds());
    long cappedSeconds = Math.min(claimedSeconds, (long) (elapsedSeconds * WATCHED_EVENT_RATE_CAP));

    group.watchedSeconds += cappedSeconds;
    group.watchtimeByHour.merge(relativeHour(event.getTimestamp(), dayStart), cappedSeconds, Long::sum);
    group.lastWatchedTimestamp = event.getTimestamp();
  }

  /**
   * The play group with the largest {@code playTimestamp <= time}, i.e. the closest preceding play. {@code groups}
   * must be sorted ascending by {@code playTimestamp}.
   */
  private static Optional<PlayGroup> findClosestGroupAtOrBefore(List<PlayGroup> groups, Instant time) {
    PlayGroup match = null;
    for (PlayGroup group : groups) {
      if (!group.playTimestamp.isAfter(time)) {
        match = group;
      } else {
        break;
      }
    }
    return Optional.ofNullable(match);
  }

  /** {@code timestamp}'s hour, relative to {@code dayStart}: 0-23 for its own day, negative or >=24 outside it. */
  private static int relativeHour(Instant timestamp, Instant dayStart) {
    return (int) Math.floorDiv(Duration.between(dayStart, timestamp).getSeconds(), 3600L);
  }

  private static boolean isWithinDay(int relativeHour) {
    return relativeHour >= 0 && relativeHour < HourlyBuckets.HOURS_PER_DAY;
  }

  private static final class PlayGroup {
    private final Instant playTimestamp;
    private long watchedSeconds;
    private Instant lastWatchedTimestamp;
    private boolean hasFetch;
    /** Keyed by hour relative to the day being computed, since a session may span into a neighboring day. */
    private final Map<Integer, Long> watchtimeByHour = new HashMap<>();

    private PlayGroup(Instant playTimestamp) {
      this.playTimestamp = playTimestamp;
    }
  }
}
