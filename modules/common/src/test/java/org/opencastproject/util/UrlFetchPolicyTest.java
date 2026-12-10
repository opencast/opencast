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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.common.net.InetAddresses;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;

public class UrlFetchPolicyTest {

  private static final UrlFetchPolicy DEFAULTS
      = UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS, "");

  private void assertBlocked(UrlFetchPolicy policy, String... addresses) {
    for (String address : addresses) {
      assertFalse(policy.isAllowed(InetAddresses.forString(address)), "should be blocked: " + address);
    }
  }

  private void assertAllowed(UrlFetchPolicy policy, String... addresses) {
    for (String address : addresses) {
      assertTrue(policy.isAllowed(InetAddresses.forString(address)), "should be allowed: " + address);
    }
  }

  @Test
  public void testLoopbackIsBlocked() {
    assertBlocked(DEFAULTS, "127.0.0.1", "127.1.2.3", "127.255.255.255", "::1");
  }

  @Test
  public void testLinkLocalIsBlocked() {
    // 169.254.169.254 is the cloud metadata service
    assertBlocked(DEFAULTS, "169.254.0.1", "169.254.169.254", "fe80::1", "febf::1");
  }

  @Test
  public void testPrivateNetworksAreBlocked() {
    assertBlocked(DEFAULTS,
        "10.0.0.1", "10.255.255.255",
        "172.16.0.1", "172.31.255.255",
        "192.168.0.1", "192.168.255.255",
        "fc00::1", "fdff::1");
  }

  @Test
  public void testFurtherUnroutableRangesAreBlocked() {
    assertBlocked(DEFAULTS, "0.0.0.0", "::", "100.64.0.1", "224.0.0.1", "ff02::1");
  }

  @Test
  public void testPublicAddressesAreAllowed() {
    assertAllowed(DEFAULTS,
        "93.184.216.34",         // example.org
        "8.8.8.8",
        "172.15.255.255",        // just below the private range
        "172.32.0.0",            // just above the private range
        "126.255.255.255",       // just below the loopback range
        "128.0.0.1",             // just above the loopback range
        "169.253.255.255",       // just below the link local range
        "169.255.0.0",           // just above the link local range
        "2001:4860:4860::8888",
        "fe00::1",               // just below fe80::/10
        "2002:5db8:d822::1",     // 6to4 for 93.184.216.34
        "64:ff9b::5db8:d822");   // NAT64 for 93.184.216.34
  }

  @Test
  public void testExemptNetworkOverridesBlock() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS,
        "10.1.2.0/24, 127.0.0.1");
    assertAllowed(policy, "10.1.2.3", "10.1.2.255", "127.0.0.1");
    // everything else stays blocked
    assertBlocked(policy, "10.1.3.1", "127.0.0.2", "192.168.0.1");
  }

  @Test
  public void testIpv4MappedAndCompatibleAddressesAreMatchedAsIpv4() {
    // ::ffff:127.0.0.1 and ::127.0.0.1 must not slip past the IPv4 loopback network
    assertBlocked(DEFAULTS, "::ffff:127.0.0.1", "::ffff:169.254.169.254", "::ffff:10.0.0.1", "::127.0.0.1");
    assertAllowed(DEFAULTS, "::ffff:93.184.216.34");
  }

  @Test
  public void testReservedRangesAreBlocked() {
    assertBlocked(DEFAULTS, "192.0.0.1", "198.18.0.1", "198.19.255.255", "240.0.0.1", "255.255.255.255", "fec0::1");
  }

  @Test
  public void testTranslatedAddressesAreMatchedAsIpv4() {
    // NAT64 and 6to4 addresses reach the IPv4 address they embed
    assertBlocked(DEFAULTS,
        "64:ff9b::a00:5",        // NAT64 for 10.0.0.5
        "64:ff9b::7f00:1",       // NAT64 for 127.0.0.1
        "64:ff9b::a9fe:a9fe",    // NAT64 for 169.254.169.254
        "64:ff9b:1::a00:5",      // NAT64 with a local translation
        "2002:a00:5::1",         // 6to4 for 10.0.0.5
        "2002:7f00:1::1");       // 6to4 for 127.0.0.1
  }

  @Test
  public void testTranslatedAddressesFollowTheConfiguration() {
    // An exempt IPv4 network is reachable through its translated form as well
    assertAllowed(UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS, "10.0.0.0/24"), "64:ff9b::a00:5");
    // The translation prefix itself can be blocked
    assertBlocked(UrlFetchPolicy.create("64:ff9b::/96", ""), "64:ff9b::5db8:d822");
  }

  @Test
  public void testEmptyPolicyAllowsEverything() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create("", "");
    assertAllowed(policy, "127.0.0.1", "10.0.0.1", "::1");
  }

  @Test
  public void testSeparatorsAndWhitespace() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create("  10.0.0.0/8 ,,\n 192.168.0.0/16  ", "");
    assertBlocked(policy, "10.0.0.1", "192.168.0.1");
    assertAllowed(policy, "127.0.0.1");
  }

  @Test
  public void testSingleAddressWithoutPrefix() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create("192.0.2.1, 2001:db8::1", "");
    assertBlocked(policy, "192.0.2.1", "2001:db8::1");
    assertAllowed(policy, "192.0.2.2", "2001:db8::2");
  }

  @Test
  public void testInvalidConfigurationIsRejected() {
    final String[] invalid = new String[] {
        "not-an-address",
        "example.org",        // host names are not networks, they must not be resolved
        "10.0.0.0/33",
        "::1/129",
        "10.0.0.0/-1",
        "10.0.0.0/eight",
        "10.0.0.0/8/8",
        "10.0.0.256/8",
    };
    for (String entry : invalid) {
      try {
        UrlFetchPolicy.create(entry, "");
        fail("Accepted invalid network: " + entry);
      } catch (IllegalArgumentException e) {
        // expected
      }
    }
  }

  private BundleContext configuration(String blocked, String exempt) {
    final BundleContext bundleContext = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bundleContext.getProperty(UrlFetchPolicy.BLOCKED_NETWORKS_KEY)).andReturn(blocked).anyTimes();
    EasyMock.expect(bundleContext.getProperty(UrlFetchPolicy.EXEMPT_NETWORKS_KEY)).andReturn(exempt).anyTimes();
    EasyMock.replay(bundleContext);
    return bundleContext;
  }

  @Test
  public void testConfiguration() {
    // Nothing configured: the defaults apply
    assertBlocked(UrlFetchPolicy.fromConfiguration(null), "127.0.0.1", "10.0.0.1");
    assertBlocked(UrlFetchPolicy.fromConfiguration(configuration(null, null)), "127.0.0.1", "10.0.0.1");

    // Configured networks replace the defaults
    final UrlFetchPolicy policy = UrlFetchPolicy.fromConfiguration(
        configuration("127.0.0.0/8, 10.0.0.0/8", "10.1.2.0/24"));
    assertBlocked(policy, "127.0.0.1", "10.0.0.1");
    assertAllowed(policy, "192.168.0.1", "10.1.2.3");

    // An explicitly empty list turns the check off
    assertAllowed(UrlFetchPolicy.fromConfiguration(configuration(" ", null)), "127.0.0.1", "10.0.0.1");

    // A mistake must not turn the check off
    assertBlocked(UrlFetchPolicy.fromConfiguration(configuration("10.0.0.0/33", null)), "127.0.0.1", "10.0.0.1");
    assertBlocked(UrlFetchPolicy.fromConfiguration(configuration(null, "not-a-network")), "127.0.0.1", "10.0.0.1");
  }

  @Test
  public void testPrefixLengthIsAppliedBitwise() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create("192.0.2.0/25", "");
    assertBlocked(policy, "192.0.2.0", "192.0.2.127");
    assertAllowed(policy, "192.0.2.128", "192.0.2.255");
  }

  @Test
  public void testIpv4NetworkDoesNotMatchIpv6Address() {
    final UrlFetchPolicy policy = UrlFetchPolicy.create("10.0.0.0/8", "");
    assertAllowed(policy, "2001:db8::1");
  }
}
