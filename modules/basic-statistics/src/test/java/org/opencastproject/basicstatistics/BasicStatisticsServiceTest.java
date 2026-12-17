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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseException;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseService;
import org.opencastproject.basicstatisticssecret.api.BasicStatisticsSecretService;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.SecurityService;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.servlet.http.HttpServletRequest;

/**
 * Test class for the basic statistics service
 */
public class BasicStatisticsServiceTest {

  private static final byte[] SECRET = "secret".getBytes(StandardCharsets.UTF_8);

  /** Path of a file of the media package "mp" and element "element", as the file server sees it */
  private static final String PATH = "/mh_default_org/engage-player/mp/element/video.mp4";

  /** Same media package, but a different element, so it cannot be merged with fetches of {@link #PATH}. */
  private static final String PATH2 = "/mh_default_org/engage-player/mp/other-element/video.mp4";

  private BasicStatisticsService service;
  private InetAddress ip;

  @BeforeEach
  public void setUp() throws Exception {
    service = new BasicStatisticsService();
    ip = InetAddress.getByAddress(new byte[]{1, 2, 3, 4});
  }

  @Test
  public void testSessionHashIsTruncatedHmac() throws Exception {
    // first 8 bytes of HMAC-SHA256(secret, itemId || ip bytes || user agent), as big-endian number
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET, "HmacSHA256"));
    mac.update("item".getBytes(StandardCharsets.UTF_8));
    mac.update(ip.getAddress());
    mac.update("ua".getBytes(StandardCharsets.UTF_8));
    long expected = ByteBuffer.wrap(mac.doFinal()).getLong();

    long hash = service.generateSessionHash(SECRET, "item", ip, "ua");

    assertEquals(expected, hash);
    // fixed value, so that the definition of the hash cannot change by accident: a session must keep its hash
    // within a day
    assertEquals(-5311488531004393648L, hash);
  }

  @Test
  public void testSessionHashIsStableAndSeparatesSessions() throws Exception {
    long hash = service.generateSessionHash(SECRET, "item", ip, "ua");

    assertEquals(hash, service.generateSessionHash(SECRET, "item", ip, "ua"));

    assertNotEquals(hash, service.generateSessionHash(SECRET, "other-item", ip, "ua"));
    assertNotEquals(hash, service.generateSessionHash(SECRET, "item", InetAddress.getByName("1.2.3.5"), "ua"));
    assertNotEquals(hash, service.generateSessionHash(SECRET, "item", ip, "other-ua"));
    // the secret changes every day, which is what makes the sessions of different days unrelated
    assertNotEquals(hash,
        service.generateSessionHash("other".getBytes(StandardCharsets.UTF_8), "item", ip, "ua"));
  }

  @Test
  public void testSessionHashWithIpv6() throws Exception {
    long v6 = service.generateSessionHash(SECRET, "item", InetAddress.getByName("2001:db8::1"), "ua");
    assertNotEquals(v6, service.generateSessionHash(SECRET, "item", ip, "ua"));
  }

  /** The file server must not have to wait for the secret service, which can be slow or not reachable */
  @Test
  @Timeout(10)
  public void testFileFetchedDoesNotWaitForSecretService() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    BasicStatisticsSecretService secrets = EasyMock.createNiceMock(BasicStatisticsSecretService.class);
    EasyMock.expect(secrets.getCurrentSecret()).andAnswer(() -> {
      release.await();
      return SECRET;
    }).anyTimes();
    Organization organization = new DefaultOrganization();
    SecurityService security = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(security.getOrganization()).andReturn(organization).anyTimes();
    // Events are stored by another thread than the one of the request, which has to be put in the organization
    security.setOrganization(organization);
    EasyMock.expectLastCall().atLeastOnce();
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getHeader("User-Agent")).andReturn("ua").anyTimes();
    EasyMock.expect(request.getRemoteAddr()).andReturn("1.2.3.4").anyTimes();
    EasyMock.replay(secrets, security, request);

    List<RawEvent> stored = Collections.synchronizedList(new ArrayList<>());
    BasicStatisticsService recording = new BasicStatisticsService() {
      @Override
      public void create(List<RawEvent> events) {
        stored.addAll(events);
      }
    };
    recording.setSecurityService(security);
    recording.setBasicStatisticsSecretService(secrets);
    recording.setPersistence(EasyMock.createNiceMock(BasicStatisticsDatabaseService.class));
    recording.activate(Map.of());
    Instant timestamp = Instant.parse("2026-10-20T10:00:00Z");

    // Two different elements, so that merging connecting byte ranges (tested separately) does not collapse them.
    // these calls return although nothing could be processed yet
    recording.fileFetched(PATH, "video/mp4", timestamp, 0, null, request);
    recording.fileFetched(PATH2, "video/mp4", timestamp, 0, null, request);
    assertEquals(0, stored.size());

    release.countDown();
    recording.deactivate();
    assertEquals(2, stored.size());
    EasyMock.verify(security);
  }

  @Test
  public void testFileFetchedRecordsNothingWhenDisabled() throws Exception {
    service.setPersistence(EasyMock.createNiceMock(BasicStatisticsDatabaseService.class));
    service.modified(Map.of("enabled", "false"));
    // Any call on the request would fail, as nothing is expected
    HttpServletRequest request = EasyMock.createStrictMock(HttpServletRequest.class);
    EasyMock.replay(request);

    service.fileFetched(PATH, "video/mp4", Instant.now(), 0, null, request);
    EasyMock.verify(request);
  }

  @Test
  public void testVersionIsOnlyRecordedWhenEnabled() throws Exception {
    BasicStatisticsDatabaseService persistence = EasyMock.createStrictMock(BasicStatisticsDatabaseService.class);
    persistence.ensureVersionRecorded();
    EasyMock.expectLastCall().once();
    EasyMock.replay(persistence);
    service.setPersistence(persistence);

    service.modified(Map.of("enabled", "false"));
    assertFalse(service.isEnabled());
    service.modified(Map.of());
    assertTrue(service.isEnabled());
    EasyMock.verify(persistence);
  }

  private static Instant startOfDaysAgo(long days) {
    return LocalDate.now(ZoneOffset.UTC).minusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant();
  }

  /** Runs one retention sweep with the default retention, with consumers reporting the given progress */
  private void sweep(BasicStatisticsDatabaseService persistence) {
    EasyMock.replay(persistence);
    service.setPersistence(persistence);
    service.sweepRawEventRetention();
    EasyMock.verify(persistence);
  }

  @Test
  public void testSweepDeletesWholeDaysOlderThanRetention() throws Exception {
    BasicStatisticsDatabaseService persistence = EasyMock.createMock(BasicStatisticsDatabaseService.class);
    EasyMock.expect(persistence.getConsumerProgress()).andReturn(List.of());
    EasyMock.expect(persistence.deleteRawEventsBefore(startOfDaysAgo(7))).andReturn(0L);
    sweep(persistence);
  }

  @Test
  public void testSweepKeepsWhatConsumersStillNeed() throws Exception {
    BasicStatisticsDatabaseService persistence = EasyMock.createMock(BasicStatisticsDatabaseService.class);
    EasyMock.expect(persistence.getConsumerProgress()).andReturn(List.of(
        new RawEventConsumerProgress("up-to-date", Instant.now()),
        new RawEventConsumerProgress("behind", startOfDaysAgo(10).plusSeconds(13 * 3600))));
    EasyMock.expect(persistence.deleteRawEventsBefore(startOfDaysAgo(10 + RawEventConsumerProgress.LOOKBACK_DAYS)))
        .andReturn(0L);
    sweep(persistence);
  }

  @Test
  public void testSweepDeletesNothingIfConsumerProgressIsUnknown() throws Exception {
    BasicStatisticsDatabaseService persistence = EasyMock.createMock(BasicStatisticsDatabaseService.class);
    EasyMock.expect(persistence.getConsumerProgress()).andThrow(new BasicStatisticsDatabaseException("down"));
    sweep(persistence);
  }
}
