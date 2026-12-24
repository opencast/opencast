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

package org.opencastproject.basicstatisticsaggregation.persistence;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatisticsaggregation.AggregatedEvent;
import org.opencastproject.basicstatisticsaggregation.AggregatedTotal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * API that defines persistent storage of aggregated basic statistics.
 */
public interface BasicStatisticsAggregationDatabaseService {

  /**
   * Get the hourly view/watchtime buckets for a single day, if any events were recorded for it.
   *
   * @return the matching {@link AggregatedEvent}, or {@code null} if no events were recorded that day
   */
  AggregatedEvent getAggregatedEvent(String organization, ItemType itemType, String itemId, LocalDate day)
          throws BasicStatisticsAggregationDatabaseException;

  /**
   * Get the hourly view/watchtime buckets for every day in the given (inclusive) range that had at least one event.
   */
  List<AggregatedEvent> getAggregatedEvents(String organization, ItemType itemType, String itemId,
      LocalDate from, LocalDate to) throws BasicStatisticsAggregationDatabaseException;

  /**
   * Create or overwrite the hourly view/watchtime buckets for one day, and add the given deltas to the item's
   * all-time total, creating it first if it doesn't exist yet. Both happen in a single transaction, so a failure
   * between the two can never leave the total out of sync with the day's buckets.
   *
   * @param changedAt
   *          becomes the total's last change if the day's buckets differ from the stored ones
   */
  void updateAggregatedEventAndTotal(AggregatedEvent event, long viewsDelta, long watchtimeDelta, Instant changedAt)
          throws BasicStatisticsAggregationDatabaseException;

  /**
   * Get the all-time view/watchtime total for an item. Returns a zeroed-out total if none has been recorded yet.
   */
  AggregatedTotal getTotal(String organization, ItemType itemType, String itemId)
          throws BasicStatisticsAggregationDatabaseException;

  /**
   * Get the totals of the items whose statistics changed before {@code until}, and at or after {@code since},
   * ordered by their last change and then by their id. Items that changed exactly at {@code since} are only included
   * if their id comes after {@code after}, so that a client can continue where the previous page ended.
   */
  List<AggregatedTotal> getChangedTotals(String organization, ItemType itemType, Instant since, String after,
      Instant until, int limit) throws BasicStatisticsAggregationDatabaseException;

  /**
   * Sum up the all-time totals of the given items. Items without statistics count as zero.
   */
  TotalsSum sumTotals(String organization, ItemType itemType, Collection<String> itemIds)
          throws BasicStatisticsAggregationDatabaseException;

  /** The sum of the all-time totals of several items. */
  record TotalsSum(long views, long watchtime) {
  }
}
