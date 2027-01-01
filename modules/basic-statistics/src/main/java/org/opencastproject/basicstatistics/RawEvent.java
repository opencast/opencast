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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonSyntaxException;

import java.time.Instant;
import java.util.Optional;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Index;
import javax.persistence.NamedQueries;
import javax.persistence.NamedQuery;
import javax.persistence.Table;
import javax.persistence.Transient;

/**
 * Entity object for low-level events relevant to statistics. Everything starts as a raw event, as this is the only
 * entry point for statistical data.
 */
@Entity(name = "RawEvent")
@Table(name = "oc_basic_statistics_raw_event", indexes = {
    // Range queries for timestamp alone, e.g. for deleting events older than a cutoff
    @Index(name = "IX_oc_basic_statistics_raw_event_timestamp", columnList = "timestamp"),
    // Lookup by item ID (together with item type, and the organization all queries are limited to), and range queries
    // for timestamp within that
    @Index(name = "IX_oc_basic_statistics_raw_event_item_timestamp",
        columnList = "organization, item_type, item_id, timestamp"),
})
@NamedQueries({
    @NamedQuery(
        name = "RawEvent.findById",
        query = "SELECT p FROM RawEvent p WHERE p.id = :id and p.organization = :organizationId"
    ),
    @NamedQuery(
        name = "RawEvent.findRefsBetween",
        query = "SELECT NEW org.opencastproject.basicstatistics.RawEventRef(p.id, p.organization, p.itemType, "
            + "p.itemId, p.timestamp) FROM RawEvent p WHERE p.timestamp >= :from AND p.timestamp < :to"
    ),
    @NamedQuery(
        name = "RawEvent.findBetween",
        query = "SELECT p FROM RawEvent p WHERE p.timestamp >= :from AND p.timestamp < :to ORDER BY p.timestamp ASC"
    ),
    @NamedQuery(
        name = "RawEvent.findTimestampsFrom",
        query = "SELECT p.timestamp FROM RawEvent p WHERE p.timestamp >= :from ORDER BY p.timestamp ASC"
    ),
    @NamedQuery(
        name = "RawEvent.findByItemDay",
        query = "SELECT p FROM RawEvent p WHERE p.organization = :organization AND p.itemType = :itemType "
            + "AND p.itemId = :itemId AND p.timestamp >= :dayStart AND p.timestamp < :dayEnd ORDER BY p.timestamp ASC"
    ),
})
public class RawEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.AUTO)
  @Column(name = "id")
  private long id;

  @Column(name = "organization", nullable = false, length = 128)
  private String organization;

  /** When the event happened (or started happening) */
  @Column(name = "timestamp", nullable = false)
  private Instant timestamp;

  /** session hash, see {@link BasicStatisticsService#generateSessionHash} */
  @Column(name = "session", nullable = false)
  private Long session;

  /** type of item this applies to, like "video", "series" or "playlist" */
  @Column(name = "item_type", nullable = false)
  private ItemType itemType;

  /** the ID of the item this applies to, e.g. video UUID */
  @Column(name = "item_id", nullable = false)
  private String itemId;

  /** the type of event that happened (e.g. play, pause, seek, …) **/
  @Column(name = "event_type", nullable = false)
  private EventType eventType;

  /** a JSON payload that depends on the event type, null for events without one */
  @Column(name = "event_payload", columnDefinition = "TEXT")
  private String eventPayload;

  @Transient
  private static final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

  public RawEvent() {

  }

  public RawEvent(String organization, Instant timestamp, Long session, ItemType itemType, String itemId,
      EventType eventType, String eventPayload) {
    this.organization = organization;
    this.timestamp = timestamp;
    this.session = session;
    this.itemType = itemType;
    this.itemId = itemId;
    this.eventType = eventType;
    this.eventPayload = eventPayload;
  }

  /**
   * Serialize a payload for storing it in an event. The result only contains the fields of the payload, not anything
   * else that was in the data it was parsed from.
   *
   * @param payload the payload, may be null if the event has none
   * @return the JSON text of the payload, or null if there is none
   */
  public static String serializePayload(EventPayload payload) {
    return payload == null ? null : gson.toJson(payload);
  }

  /**
   * Parse and validate the payload of an event.
   *
   * @param eventType the type of the event the payload belongs to
   * @param eventPayload the payload, i.e. a JSON object or null. JSON null counts as null.
   * @return the payload, or empty if the event type has no payload
   * @throws IllegalArgumentException if the payload is not valid for the event type
   */
  public static Optional<EventPayload> parsePayload(EventType eventType, JsonElement eventPayload) {
    boolean absent = eventPayload == null || eventPayload.isJsonNull();
    if (!absent && !eventPayload.isJsonObject()) {
      throw new IllegalArgumentException("must be a JSON object or null");
    }

    Class<? extends EventPayload> type = eventType.getPayloadType().orElse(null);
    if (type == null) {
      if (!absent) {
        throw new IllegalArgumentException("unexpected payload");
      }
      return Optional.empty();
    }

    try {
      EventPayload payload = gson.fromJson(eventPayload, type);
      if (payload == null) {
        throw new IllegalArgumentException("missing payload");
      }
      return Optional.of(payload);
    } catch (JsonSyntaxException e) {
      throw new IllegalArgumentException("not a valid JSON object", e);
    } catch (RuntimeException e) {
      // Gson wraps exceptions thrown by the record constructors
      if (e.getCause() instanceof IllegalArgumentException cause) {
        throw cause;
      }
      throw e;
    }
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

  public Instant getTimestamp() {
    return timestamp;
  }

  public void setTimestamp(Instant timestamp) {
    this.timestamp = timestamp;
  }

  public Long getSession() {
    return session;
  }

  public void setSession(Long session) {
    this.session = session;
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

  public EventType getEventType() {
    return eventType;
  }

  public void setEventType(EventType eventType) {
    this.eventType = eventType;
  }

  public String getEventPayload() {
    return eventPayload;
  }

  public void setEventPayload(String eventPayload) {
    this.eventPayload = eventPayload;
  }
}
