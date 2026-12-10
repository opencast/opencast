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

package org.opencastproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class OpencastHostsTest {

  @Test
  public void testMatchesHostAndPort() {
    final OpencastHosts hosts = new OpencastHosts(() -> Set.of("opencast.example.org:443", "localhost:8080"));
    assertTrue(hosts.test(new HttpHost("https", "opencast.example.org", -1)));
    assertTrue(hosts.test(new HttpHost("http", "LOCALHOST", 8080)));
    assertFalse(hosts.test(new HttpHost("http", "opencast.example.org", -1)));
    assertFalse(hosts.test(new HttpHost("http", "localhost", 8081)));
  }

  @Test
  public void testIgnoresEmptyAuthority() {
    final OpencastHosts hosts = new OpencastHosts(() -> new HashSet<>(Set.of("", "localhost:8080")));
    assertEquals(Set.of("localhost:8080"), hosts.get());
  }

  @Test
  public void testRemembersHosts() {
    final AtomicInteger lookups = new AtomicInteger();
    final AtomicLong now = new AtomicLong(1000L);
    final OpencastHosts hosts = new OpencastHosts(() -> {
      lookups.incrementAndGet();
      return Set.of("localhost:8080");
    }, now::get);

    hosts.get();
    hosts.get();
    assertEquals(1, lookups.get());

    now.addAndGet(OpencastHosts.MAX_AGE);
    hosts.get();
    assertEquals(1, lookups.get());

    now.incrementAndGet();
    hosts.get();
    assertEquals(2, lookups.get());
  }

  @Test
  public void testLoadsOnFirstUseEvenAtTimeZero() {
    final AtomicInteger lookups = new AtomicInteger();
    final OpencastHosts hosts = new OpencastHosts(() -> {
      lookups.incrementAndGet();
      return Set.of("localhost:8080");
    }, () -> 0L);
    assertTrue(hosts.test(new HttpHost("http", "localhost", 8080)));
    assertEquals(1, lookups.get());
  }

  /**
   * Hosts which could not be looked up are still Opencast's own hosts. Those known from before are kept, and looking
   * them up is tried again soon.
   */
  @Test
  public void testKeepsHostsIfIncomplete() {
    final AtomicInteger lookups = new AtomicInteger();
    final AtomicLong now = new AtomicLong(1000L);
    final OpencastHosts hosts = new OpencastHosts(found -> {
      switch (lookups.incrementAndGet()) {
        case 1:
          found.add("admin.example.org:443");
          found.add("worker.example.org:443");
          return true;
        case 2:
          // One of the lookups failed
          found.add("admin.example.org:443");
          found.add("new.example.org:443");
          return false;
        case 3:
          throw new IllegalStateException("No lookup at all");
        default:
          found.add("admin.example.org:443");
          return true;
      }
    }, now::get);

    assertEquals(Set.of("admin.example.org:443", "worker.example.org:443"), hosts.get());

    // The incomplete result adds to what is known
    now.addAndGet(OpencastHosts.MAX_AGE + 1);
    final Set<String> known = Set.of("admin.example.org:443", "worker.example.org:443", "new.example.org:443");
    assertEquals(known, hosts.get());
    assertEquals(2, lookups.get());

    // It is remembered for a short time only
    now.addAndGet(OpencastHosts.RETRY_AGE);
    assertEquals(known, hosts.get());
    assertEquals(2, lookups.get());
    now.incrementAndGet();
    assertEquals(known, hosts.get());
    assertEquals(3, lookups.get());

    // A complete result replaces what has been kept, and is remembered as long as usual
    now.addAndGet(OpencastHosts.RETRY_AGE + 1);
    assertEquals(Set.of("admin.example.org:443"), hosts.get());
    assertEquals(4, lookups.get());
    now.addAndGet(OpencastHosts.MAX_AGE);
    hosts.get();
    assertEquals(4, lookups.get());
  }

  @Test
  public void testIncompleteOnFirstUse() {
    final AtomicInteger lookups = new AtomicInteger();
    final AtomicLong now = new AtomicLong(1000L);
    final OpencastHosts hosts = new OpencastHosts(found -> {
      found.add("admin.example.org:443");
      return lookups.incrementAndGet() > 1;
    }, now::get);

    assertEquals(Set.of("admin.example.org:443"), hosts.get());
    now.addAndGet(OpencastHosts.RETRY_AGE + 1);
    assertEquals(Set.of("admin.example.org:443"), hosts.get());
    assertEquals(2, lookups.get());
  }
}
