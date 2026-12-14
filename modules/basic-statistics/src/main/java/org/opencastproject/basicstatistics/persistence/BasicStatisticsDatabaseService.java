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

package org.opencastproject.basicstatistics.persistence;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.RawEventConsumerProgress;
import org.opencastproject.basicstatistics.RawEventRef;
import org.opencastproject.util.requests.SortCriterion;

import java.time.Instant;
import java.util.List;

/**
 * API that defines persistent storage of basic statistics
 */
public interface BasicStatisticsDatabaseService {

  /**
   * Get several raw events based on their order in the database
   * @param organizationId The ID of the organization whose raw events to return
   * @param limit Maximum amount of raw events to return
   * @param offset The index of the first result to return
   * @return a list of {@link RawEvent}s
   * @throws BasicStatisticsDatabaseException if there is a problem communicating with the underlying data store
   */
  List<RawEvent> getRawEvents(String organizationId, int limit, int offset, SortCriterion sortCriterion)
          throws BasicStatisticsDatabaseException;

  /**
   * Get the raw events with a timestamp in the given (inclusive/exclusive) range, without their payload. Used to
   * discover which items have new activity that needs (re-)aggregating.
   */
  List<RawEventRef> getRawEventRefs(Instant from, Instant to) throws BasicStatisticsDatabaseException;

  /**
   * Get the raw events of all organizations with a timestamp in the given (inclusive/exclusive) range, in
   * chronological order.
   */
  List<RawEvent> getRawEvents(Instant from, Instant to) throws BasicStatisticsDatabaseException;

  /**
   * @return the oldest timestamp of a raw event at or after {@code from}, or {@code null} if there is none
   */
  Instant getOldestRawEventTimestamp(Instant from) throws BasicStatisticsDatabaseException;

  /**
   * Get all raw events for one item within the given (inclusive/exclusive) time range, in chronological order.
   * Used to (re-)compute a full day's aggregate for one item from scratch.
   */
  List<RawEvent> getRawEvents(String organization, ItemType itemType, String itemId, Instant from, Instant to)
          throws BasicStatisticsDatabaseException;

  /**
   * Creates a list of new raw events
   * @param events The new raw events
   * @throws BasicStatisticsDatabaseException
   */
  void createRawEvents(List<RawEvent> events)
          throws BasicStatisticsDatabaseException;

  /**
   * Record that {@code StatisticsVersion.CURRENT_VERSION} is now active, unless the most recently recorded
   * version already matches it.
   */
  void ensureVersionRecorded() throws BasicStatisticsDatabaseException;

  /**
   * @return when statistics version 1 first became active, or {@code null} if it has never been recorded
   */
  Instant getVersion1Timestamp() throws BasicStatisticsDatabaseException;

  /**
   * Deletes all raw events older than the given cutoff, across all organizations.
   * @return how many raw events were deleted
   */
  long deleteRawEventsBefore(Instant cutoff) throws BasicStatisticsDatabaseException;

  /**
   * @return how far each consumer of raw events has processed them
   */
  List<RawEventConsumerProgress> getConsumerProgress() throws BasicStatisticsDatabaseException;

  /**
   * @return before which timestamp the given consumer has processed all raw events, or {@code null} if it has not
   *     recorded its progress yet
   */
  Instant getProcessedUntil(String consumer) throws BasicStatisticsDatabaseException;

  /**
   * Record that the given consumer has processed all raw events with a timestamp before {@code processedUntil}.
   */
  void setProcessedUntil(String consumer, Instant processedUntil) throws BasicStatisticsDatabaseException;

  /**
   * Forget the progress of the given consumer, so that raw events are no longer kept for it.
   */
  void deleteConsumerProgress(String consumer) throws BasicStatisticsDatabaseException;
}
