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

package org.opencastproject.kernel.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests the {@link NetworkList}
 */
public class NetworkListTest {

  @Test
  public void testEmptyListAllowsEverything() {
    for (String value : new String[] { null, "", "  ", " , " }) {
      final NetworkList networks = NetworkList.parse(value);
      assertTrue(networks.isUnrestricted());
      assertTrue(networks.allows("93.184.216.34"));
      assertTrue(networks.allows("2001:db8::1"));
      // Without a restriction, we do not care what the address looks like
      assertTrue(networks.allows(null));
      assertEquals("any", networks.toString());
    }
  }

  @Test
  public void testIPv4() {
    final NetworkList networks = NetworkList.parse("10.0.0.0/8, 192.168.1.17");
    assertFalse(networks.isUnrestricted());
    assertTrue(networks.allows("10.0.0.1"));
    assertTrue(networks.allows("10.255.255.255"));
    assertTrue(networks.allows("192.168.1.17"));
    assertFalse(networks.allows("192.168.1.18"));
    assertFalse(networks.allows("11.0.0.1"));
    assertFalse(networks.allows("2001:db8::1"));
    assertEquals("10.0.0.0/8, 192.168.1.17", networks.toString());
  }

  @Test
  public void testIPv6() {
    final NetworkList networks = NetworkList.parse("2001:db8:1::/48,::1");
    assertTrue(networks.allows("2001:db8:1::17"));
    assertTrue(networks.allows("2001:db8:1:ffff::1"));
    assertTrue(networks.allows("::1"));
    assertTrue(networks.allows("0:0:0:0:0:0:0:1"));
    assertFalse(networks.allows("2001:db8:2::1"));
    assertFalse(networks.allows("127.0.0.1"));
  }

  @Test
  public void testRestrictedListRejectsNonAddresses() {
    final NetworkList networks = NetworkList.parse("0.0.0.0/0, ::/0");
    assertTrue(networks.allows("93.184.216.34"));
    assertTrue(networks.allows("2001:db8::1"));
    assertFalse(networks.allows(null));
    assertFalse(networks.allows(""));
    assertFalse(networks.allows("localhost"));
    assertFalse(networks.allows("fe80::1%eth0"));
  }

  @Test
  public void testInvalidEntriesAreRejected() {
    for (String value : new String[] { "example.org", "10.0.0.0/33", "10.0.0.0/8, nonsense", "10.0.0/8", "::1/129",
        "10.0.0.0/", "10.0.0.0/8 192.168.0.0/16" }) {
      assertThrows(IllegalArgumentException.class, () -> NetworkList.parse(value), value);
    }
  }

}
