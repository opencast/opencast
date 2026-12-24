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

import org.opencastproject.basicstatistics.EventPayload;
import org.opencastproject.basicstatistics.EventType;
import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.User;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Covers:
 * - a normal play/watch/fetch session becomes exactly one view with matching watchtime
 * - a session replaying the same item several times in a day is capped at 4 counted views
 * - a fetch preceding its play within the allowed clock skew still counts, and one beyond it does not
 * - a session spanning midnight splits its view and watchtime correctly across both days
 * - a watched event's claimed time is capped relative to the real elapsed time since the last one
 * - watched/fetch events with no matching play are ignored rather than attributed to the wrong group
 * - a play with watched time but no fetch at all never counts as a view or contributes watchtime
 * - independent sessions on the same day are counted separately, never merged into one, and never share
 *   fetch state or their own 4-view daily cap
 * - a short video lowers the view threshold below the default 30s floor.
 */
public class ViewCorrelatorTest {

  private static final String ORGANIZATION = "mh_default_org";
  private static final String ITEM_ID = "item-1";
  private static final DurationLookup DURATION_LOOKUP = new DurationLookup(null, null, null);
  private static final Instant DAY_START = Instant.parse("2026-01-15T00:00:00Z");

  @Test
  public void normalSessionCountsAsOneView() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.FETCH_FILE, play.plusSeconds(5), null));
    // 20s claimed, 10s after play: within the 2.5x rate cap (25s), so fully counted.
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(10), watchedPayload(0, 20_000)));
    // 25s claimed, 25s after the previous watched event: within the rate cap (62s), so fully counted.
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(35), watchedPayload(20_000, 45_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    int[] expectedViews = new int[24];
    expectedViews[10] = 1;
    long[] expectedWatchtime = new long[24];
    expectedWatchtime[10] = 45;

    assertEquals(Arrays.stream(expectedViews).sum(), Arrays.stream(result.getViews()).sum());
    for (int hour = 0; hour < 24; hour++) {
      assertEquals(expectedViews[hour], result.getViews()[hour], "views[" + hour + "]");
      assertEquals(expectedWatchtime[hour], result.getWatchtime()[hour], "watchtime[" + hour + "]");
    }
  }

  /** A fetch may precede its play by up to ALLOWED_CLOCK_SKEW; it must still count toward that play's group. */
  @Test
  public void fetchPrecedingItsPlayWithinClockSkewStillCounts() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:05Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.FETCH_FILE, play.minusSeconds(5), null));
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(40), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    assertEquals(1, Arrays.stream(result.getViews()).sum());
  }

  /**
   * A play just before midnight, watched into the next day: the view belongs to the play's day, and watchtime
   * splits across both days' hours, with neither day double-counting the other's slice.
   */
  @Test
  public void sessionSpanningMidnightSplitsAcrossBothDays() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T23:58:00Z");
    Instant fetch = play.plusSeconds(2);
    // 20s before midnight, 40s after: 60s total, well past the 30s view threshold.
    Instant watchedBeforeMidnight = play.plusSeconds(20);
    Instant watchedAfterMidnight = Instant.parse("2026-01-16T00:00:40Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.FETCH_FILE, fetch, null));
    events.add(event(session, EventType.VIDEO_WATCHED, watchedBeforeMidnight, watchedPayload(0, 20_000)));
    events.add(event(session, EventType.VIDEO_WATCHED, watchedAfterMidnight, watchedPayload(20_000, 60_000)));

    HourlyBuckets day1 = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);
    HourlyBuckets day2 = ViewCorrelator.correlate(events, DAY_START.plusSeconds(24 * 3600), ORGANIZATION, ITEM_ID,
        DURATION_LOOKUP);

    // The view belongs entirely to the play's day.
    assertEquals(1, day1.getViews()[23]);
    assertEquals(0, Arrays.stream(day2.getViews()).sum());
    // Watchtime splits: 20s in day 1's last hour, 40s in day 2's first hour.
    assertEquals(20, day1.getWatchtime()[23]);
    assertEquals(40, day2.getWatchtime()[0]);
    assertEquals(0, Arrays.stream(day1.getWatchtime()).sum() - 20);
    assertEquals(0, Arrays.stream(day2.getWatchtime()).sum() - 40);
  }

  @Test
  public void sessionRewatchingSameDayIsCappedAtFourViews() {
    long session = 1L;
    List<RawEvent> events = new ArrayList<>();

    // Five separate plays of the same item, same session, same day, each independently qualifying as a view.
    for (int hour = 0; hour < 5; hour++) {
      Instant play = Instant.parse(String.format("2026-01-15T%02d:00:00Z", hour));
      events.add(event(session, EventType.VIDEO_PLAY, play, null));
      events.add(event(session, EventType.FETCH_FILE, play.plusSeconds(5), null));
      events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(40), watchedPayload(0, 35_000)));
    }

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    // Only the first four plays (chronologically) count as views ...
    assertEquals(4, Arrays.stream(result.getViews()).sum());
    assertEquals(0, result.getViews()[4]);
    // ... but watchtime keeps accumulating for the fifth, uncounted play too.
    assertEquals(35, result.getWatchtime()[4]);
    assertEquals(5 * 35L, Arrays.stream(result.getWatchtime()).sum());
  }

  /** A single watched event's claimed time is capped at WATCHED_EVENT_RATE_CAP times the real elapsed time. */
  @Test
  public void watchedTimeIsCappedRelativeToElapsedTime() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.FETCH_FILE, play.plusSeconds(5), null));
    // Claims 1000s watched, but only 10s of real time passed since play: capped at 10 * 2.5 = 25s.
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(10), watchedPayload(0, 1_000_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    assertEquals(25, result.getWatchtime()[10]);
  }

  /** A fetch preceding its play by more than ALLOWED_CLOCK_SKEW never gets attributed to that play's group. */
  @Test
  public void fetchPrecedingItsPlayBeyondClockSkewDoesNotCount() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:35Z");

    List<RawEvent> events = new ArrayList<>();
    // 35s before play: just outside the 30s allowed clock skew.
    events.add(event(session, EventType.FETCH_FILE, play.minusSeconds(35), null));
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(40), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    // Without a matching fetch, the group counts neither as a view nor contributes any watchtime.
    assertEquals(0, Arrays.stream(result.getViews()).sum());
    assertEquals(0, Arrays.stream(result.getWatchtime()).sum());
  }

  /** Watched/fetch events with no play in the processed range (e.g. the play fell outside the margin) are ignored. */
  @Test
  public void watchedAndFetchEventsWithNoPlayAreIgnored() {
    long session = 1L;
    Instant timestamp = Instant.parse("2026-01-15T10:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.FETCH_FILE, timestamp, null));
    events.add(event(session, EventType.VIDEO_WATCHED, timestamp.plusSeconds(5), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    assertEquals(0, Arrays.stream(result.getViews()).sum());
    assertEquals(0, Arrays.stream(result.getWatchtime()).sum());
  }

  /** Two unrelated sessions on the same day must each be counted on their own, not merged together. */
  @Test
  public void differentSessionsAreCountedIndependently() {
    Instant play1 = Instant.parse("2026-01-15T09:00:00Z");
    Instant play2 = Instant.parse("2026-01-15T14:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(1L, EventType.VIDEO_PLAY, play1, null));
    events.add(event(1L, EventType.FETCH_FILE, play1.plusSeconds(5), null));
    events.add(event(1L, EventType.VIDEO_WATCHED, play1.plusSeconds(40), watchedPayload(0, 35_000)));

    events.add(event(2L, EventType.VIDEO_PLAY, play2, null));
    events.add(event(2L, EventType.FETCH_FILE, play2.plusSeconds(5), null));
    events.add(event(2L, EventType.VIDEO_WATCHED, play2.plusSeconds(40), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    assertEquals(2, Arrays.stream(result.getViews()).sum());
    assertEquals(1, result.getViews()[9]);
    assertEquals(1, result.getViews()[14]);
  }

  /** A play with watched time but no fetch at all must not count as a view or contribute any watchtime. */
  @Test
  public void sessionWithoutAnyFetchIsIgnored() {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(40), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    assertEquals(0, Arrays.stream(result.getViews()).sum());
    assertEquals(0, Arrays.stream(result.getWatchtime()).sum());
  }

  /** Each session's fetch state and 4-view daily cap is its own; neither ever leaks into another session's. */
  @Test
  public void sessionsDoNotShareFetchStateOrTheirDailyViewCap() {
    List<RawEvent> events = new ArrayList<>();

    // Session 1: five qualifying plays in one day, capped at its own 4 counted views.
    for (int hour = 0; hour < 5; hour++) {
      Instant play = Instant.parse(String.format("2026-01-15T%02d:00:00Z", hour));
      events.add(event(1L, EventType.VIDEO_PLAY, play, null));
      events.add(event(1L, EventType.FETCH_FILE, play.plusSeconds(5), null));
      events.add(event(1L, EventType.VIDEO_WATCHED, play.plusSeconds(40), watchedPayload(0, 35_000)));
    }

    // Session 2: a single play, deliberately with no fetch of its own.
    Instant session2Play = Instant.parse("2026-01-15T20:00:00Z");
    events.add(event(2L, EventType.VIDEO_PLAY, session2Play, null));
    events.add(event(2L, EventType.VIDEO_WATCHED, session2Play.plusSeconds(40), watchedPayload(0, 35_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, DURATION_LOOKUP);

    // Session 1's cap stays at 4, and session 1's fetches never leak over to count for session 2's fetch-less play.
    assertEquals(4, Arrays.stream(result.getViews()).sum());
    assertEquals(0, result.getViews()[20]);
  }

  /** A short video's "70% of length" rule can push the view threshold below the default 30s floor. */
  @Test
  public void shortVideoUsesLowerViewThreshold() throws Exception {
    long session = 1L;
    Instant play = Instant.parse("2026-01-15T10:00:00Z");
    // 20s video: 70% of it (14s) is below the 30s floor, so 14s becomes the threshold.
    DurationLookup shortVideoDurationLookup = durationLookup(20_000);

    List<RawEvent> events = new ArrayList<>();
    events.add(event(session, EventType.VIDEO_PLAY, play, null));
    events.add(event(session, EventType.FETCH_FILE, play.plusSeconds(5), null));
    // 15s claimed: below the default 30s floor, but above this short video's 14s threshold.
    events.add(event(session, EventType.VIDEO_WATCHED, play.plusSeconds(10), watchedPayload(0, 15_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, shortVideoDurationLookup);

    assertEquals(1, Arrays.stream(result.getViews()).sum());
  }

  /** Even for a video so short that 70% of it rounds down to 0s, a view needs at least a second watched. */
  @Test
  public void veryShortVideoStillNeedsWatchtimeForAView() throws Exception {
    Instant play = Instant.parse("2026-01-15T10:00:00Z");

    List<RawEvent> events = new ArrayList<>();
    events.add(event(1L, EventType.VIDEO_PLAY, play, null));
    events.add(event(1L, EventType.FETCH_FILE, play.plusSeconds(1), null));
    events.add(event(2L, EventType.VIDEO_PLAY, play, null));
    events.add(event(2L, EventType.FETCH_FILE, play.plusSeconds(1), null));
    events.add(event(2L, EventType.VIDEO_WATCHED, play.plusSeconds(2), watchedPayload(0, 1_000)));

    HourlyBuckets result = ViewCorrelator.correlate(events, DAY_START, ORGANIZATION, ITEM_ID, durationLookup(1_000));

    // Only session 2, which watched the video, counts.
    assertEquals(1, Arrays.stream(result.getViews()).sum());
  }

  private static DurationLookup durationLookup(long durationMillis) throws Exception {
    OrganizationDirectoryService organizationDirectoryService =
        EasyMock.createMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizationDirectoryService.getOrganization(ORGANIZATION)).andReturn(new DefaultOrganization());
    OpenSearchIndex index = EasyMock.createMock(OpenSearchIndex.class);
    Event video = new Event(ITEM_ID, ORGANIZATION);
    video.setDuration(durationMillis);
    EasyMock.expect(index.getEvent(EasyMock.eq(ITEM_ID), EasyMock.anyObject(Organization.class),
        EasyMock.anyObject(User.class))).andReturn(Optional.of(video));
    EasyMock.replay(organizationDirectoryService, index);
    return new DurationLookup(index, organizationDirectoryService, "system-user");
  }

  private static RawEvent event(long session, EventType eventType, Instant timestamp, String payload) {
    return new RawEvent(ORGANIZATION, timestamp, session, ItemType.VIDEO, ITEM_ID, eventType, payload);
  }

  private static String watchedPayload(long fromMillis, long toMillis) {
    return RawEvent.serializePayload(new EventPayload.VideoWatched(fromMillis, toMillis));
  }
}
