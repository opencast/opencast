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

package org.opencastproject.basicstatistics;

import java.time.Instant;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

/**
 * How far a consumer of raw events, e.g. aggregation, has processed them: every raw event with a timestamp before
 * {@link #getProcessedUntil()} has been processed by it. To process the remaining ones, it may still read raw events
 * from up to {@link #LOOKBACK_DAYS} whole days before the day of that timestamp.
 *
 * Deleting raw events for retention never goes past what any consumer has not processed yet. This is stored in the
 * database rather than exchanged in memory, as the nodes deleting raw events are not necessarily the ones running the
 * consumers.
 */
@Entity(name = "RawEventConsumerProgress")
@Table(name = "oc_basic_statistics_consumer_progress")
public class RawEventConsumerProgress {

  /**
   * Aggregation recomputes every day a raw event may affect, i.e. also the day before it, and reads raw events from a
   * few hours before each day it recomputes.
   */
  public static final long LOOKBACK_DAYS = 2;

  @Id
  @Column(name = "consumer", length = 128)
  private String consumer;

  @Column(name = "processed_until", nullable = false)
  private Instant processedUntil;

  public RawEventConsumerProgress() {
  }

  public RawEventConsumerProgress(String consumer, Instant processedUntil) {
    this.consumer = consumer;
    this.processedUntil = processedUntil;
  }

  public String getConsumer() {
    return consumer;
  }

  public Instant getProcessedUntil() {
    return processedUntil;
  }

  public void setProcessedUntil(Instant processedUntil) {
    this.processedUntil = processedUntil;
  }
}
