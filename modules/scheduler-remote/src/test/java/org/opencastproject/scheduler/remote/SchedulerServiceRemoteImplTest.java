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

package org.opencastproject.scheduler.remote;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.apache.hc.core5.http.HttpStatus.SC_CREATED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;

import net.fortuna.ical4j.model.Period;
import net.fortuna.ical4j.model.property.RRule;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;

public class SchedulerServiceRemoteImplTest {

  /** Not UTC, so a test can tell whether periods come back in the requested time zone */
  private static final TimeZone TIME_ZONE = TimeZone.getTimeZone("Europe/Berlin");

  /**
   * Returns a fixed response instead of sending the request, so the proxy's response handling can be tested without
   * a remote service registry or any HTTP traffic. Records the request it was asked to send, so tests can check
   * the proxy actually hit the right endpoint.
   */
  private static final class CannedResponseSchedulerServiceRemoteImpl extends SchedulerServiceRemoteImpl {
    private int responseStatus = SC_CREATED;
    private String responseBody = "[]";
    private ClassicHttpRequest capturedRequest;

    @Override
    protected ClassicHttpResponse getResponse(ClassicHttpRequest httpRequest, Integer... expectedHttpStatus) {
      capturedRequest = httpRequest;
      BasicClassicHttpResponse response = new BasicClassicHttpResponse(responseStatus);
      response.setEntity(new StringEntity(responseBody, UTF_8));
      return response;
    }

    @Override
    protected void closeConnection(ClassicHttpResponse response) {
    }
  }

  private Map<String, Period<ZonedDateTime>> addTwoDailyEvents(CannedResponseSchedulerServiceRemoteImpl service)
          throws Exception {
    return service.addMultipleEvents(
            new RRule<>("FREQ=DAILY;COUNT=2"),
            new Date(),
            new Date(),
            60000L,
            TIME_ZONE,
            "Device A",
            Collections.<String>emptySet(),
            emptyMediaPackage(),
            Collections.<String, String>emptyMap(),
            Collections.<String, String>emptyMap(),
            Optional.empty());
  }

  @Test
  public void testAddMultipleEventsPostsToTheMultipleEventsEndpoint() throws Exception {
    CannedResponseSchedulerServiceRemoteImpl service = new CannedResponseSchedulerServiceRemoteImpl();

    addTwoDailyEvents(service);

    assertEquals("POST", service.capturedRequest.getMethod());
    assertEquals("/multiple", service.capturedRequest.getPath());
  }

  @Test
  public void testAddMultipleEventsReturnsEventIdsAndPeriodsFromResponseBody() throws Exception {
    CannedResponseSchedulerServiceRemoteImpl service = new CannedResponseSchedulerServiceRemoteImpl();
    service.responseBody = "["
            + "{\"id\": \"event-1\", \"start\": \"2024-01-01T10:00:00Z\", \"end\": \"2024-01-01T11:00:00Z\"},"
            + "{\"id\": \"event-2\", \"start\": \"2024-01-02T10:00:00Z\", \"end\": \"2024-01-02T11:00:00Z\"}"
            + "]";

    Map<String, Period<ZonedDateTime>> scheduled = addTwoDailyEvents(service);

    assertEquals(Set.of("event-1", "event-2"), scheduled.keySet());
    assertEquals(Instant.parse("2024-01-01T10:00:00Z"), scheduled.get("event-1").getStart().toInstant());
    assertEquals(Instant.parse("2024-01-01T11:00:00Z"), scheduled.get("event-1").getEnd().toInstant());
    assertEquals(Instant.parse("2024-01-02T10:00:00Z"), scheduled.get("event-2").getStart().toInstant());
    assertEquals(Instant.parse("2024-01-02T11:00:00Z"), scheduled.get("event-2").getEnd().toInstant());
    assertEquals(TIME_ZONE.toZoneId(), scheduled.get("event-1").getStart().getZone());
    assertEquals(TIME_ZONE.toZoneId(), scheduled.get("event-1").getEnd().getZone());
  }

  @Test
  public void testAddMultipleEventsWithNoEventsReturnsEmptyMap() throws Exception {
    CannedResponseSchedulerServiceRemoteImpl service = new CannedResponseSchedulerServiceRemoteImpl();
    service.responseBody = "[]";

    Map<String, Period<ZonedDateTime>> scheduled = addTwoDailyEvents(service);

    assertTrue(scheduled.isEmpty());
  }

  /**
   * Can happen during a rolling upgrade: this request reaches a scheduler node still running a version that
   * does not return the created events in its response body. The events were created either way, so this must
   * not be reported as a failure.
   */
  @Test
  public void testAddMultipleEventsWithUnparseableBodyReturnsEmptyMapInsteadOfFailing() throws Exception {
    CannedResponseSchedulerServiceRemoteImpl service = new CannedResponseSchedulerServiceRemoteImpl();
    service.responseBody = "";

    Map<String, Period<ZonedDateTime>> scheduled = addTwoDailyEvents(service);

    assertTrue(scheduled.isEmpty());
  }

  @Test
  public void testAddMultipleEventsSkipsEventsWithoutAnId() throws Exception {
    CannedResponseSchedulerServiceRemoteImpl service = new CannedResponseSchedulerServiceRemoteImpl();
    service.responseBody = "["
            + "{\"start\": \"2024-01-01T10:00:00Z\", \"end\": \"2024-01-01T11:00:00Z\"},"
            + "{\"id\": \"event-2\", \"start\": \"2024-01-02T10:00:00Z\", \"end\": \"2024-01-02T11:00:00Z\"}"
            + "]";

    Map<String, Period<ZonedDateTime>> scheduled = addTwoDailyEvents(service);

    assertEquals(Set.of("event-2"), scheduled.keySet());
  }

  private MediaPackage emptyMediaPackage() throws Exception {
    return MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew();
  }
}
