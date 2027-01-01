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
import org.opencastproject.basicstatistics.persistence.ItemTypeConverter;

import java.time.Instant;

import javax.persistence.Column;
import javax.persistence.Convert;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Index;
import javax.persistence.NamedQueries;
import javax.persistence.NamedQuery;
import javax.persistence.Table;
import javax.persistence.UniqueConstraint;

/**
 * The all-time view/watchtime total for one item, maintained alongside the daily buckets in
 * {@link AggregatedEvent} so that retrieving the total is a single-row lookup rather than a sum over
 * every day of the item's history.
 */
@Entity(name = "AggregatedTotal")
@Table(name = "oc_basic_statistics_aggregation_total", uniqueConstraints = {
    @UniqueConstraint(columnNames = { "organization", "item_type", "item_id" })
}, indexes = {
    @Index(name = "IX_oc_basic_statistics_aggregation_total_changed",
        columnList = "organization, item_type, last_changed")
})
@NamedQueries({
    @NamedQuery(
        name = "AggregatedTotal.find",
        query = "SELECT t FROM AggregatedTotal t WHERE t.organization = :organization AND t.itemType = :itemType "
            + "AND t.itemId = :itemId"
    ),
    @NamedQuery(
        name = "AggregatedTotal.findChanged",
        query = "SELECT t FROM AggregatedTotal t WHERE t.organization = :organization AND t.itemType = :itemType "
            + "AND t.lastChanged < :until "
            + "AND (t.lastChanged > :since OR (t.lastChanged = :since AND t.itemId > :after)) "
            + "ORDER BY t.lastChanged, t.itemId"
    ),
    @NamedQuery(
        name = "AggregatedTotal.sum",
        query = "SELECT SUM(t.totalViews), SUM(t.totalWatchtime) FROM AggregatedTotal t "
            + "WHERE t.organization = :organization AND t.itemType = :itemType AND t.itemId IN :itemIds"
    ),
})
public class AggregatedTotal {

  @Id
  @GeneratedValue(strategy = GenerationType.AUTO)
  @Column(name = "id")
  private long id;

  @Column(name = "organization", nullable = false, length = 128)
  private String organization;

  @Convert(converter = ItemTypeConverter.class)
  @Column(name = "item_type", nullable = false)
  private ItemType itemType;

  @Column(name = "item_id", nullable = false)
  private String itemId;

  @Column(name = "total_views", nullable = false)
  private long totalViews;

  @Column(name = "total_watchtime", nullable = false)
  private long totalWatchtime;

  /** When the views or watchtime of the item last changed, on any day. */
  @Column(name = "last_changed", nullable = false)
  private Instant lastChanged;

  public AggregatedTotal() {
  }

  public AggregatedTotal(String organization, ItemType itemType, String itemId) {
    this.organization = organization;
    this.itemType = itemType;
    this.itemId = itemId;
  }

  public long getId() {
    return id;
  }

  public String getOrganization() {
    return organization;
  }

  public void setOrganization(String organization) {
    this.organization = organization;
  }

  public ItemType getItemType() {
    return itemType;
  }

  public void setItemType(ItemType itemType) {
    this.itemType = itemType;
  }

  public String getItemId() {
    return itemId;
  }

  public void setItemId(String itemId) {
    this.itemId = itemId;
  }

  public long getTotalViews() {
    return totalViews;
  }

  public void setTotalViews(long totalViews) {
    if (totalViews < 0) {
      throw new IllegalArgumentException("totalViews must not be negative");
    }
    this.totalViews = totalViews;
  }

  public long getTotalWatchtime() {
    return totalWatchtime;
  }

  public void setTotalWatchtime(long totalWatchtime) {
    if (totalWatchtime < 0) {
      throw new IllegalArgumentException("totalWatchtime must not be negative");
    }
    this.totalWatchtime = totalWatchtime;
  }

  public Instant getLastChanged() {
    return lastChanged;
  }

  public void setLastChanged(Instant lastChanged) {
    this.lastChanged = lastChanged;
  }
}
