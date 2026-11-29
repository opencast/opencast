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

import org.apache.http.HttpHost;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class OpencastHostsTest {

  @Test
  public void testMatchesHostAndPort() {
    final OpencastHosts hosts = new OpencastHosts(() -> Set.of("opencast.example.org:443", "localhost:8080"));
    assertTrue(hosts.test(new HttpHost("opencast.example.org", -1, "https")));
    assertTrue(hosts.test(new HttpHost("LOCALHOST", 8080, "http")));
    assertFalse(hosts.test(new HttpHost("opencast.example.org", -1, "http")));
    assertFalse(hosts.test(new HttpHost("localhost", 8081, "http")));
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
    assertTrue(hosts.test(new HttpHost("localhost", 8080, "http")));
    assertEquals(1, lookups.get());
  }
}
