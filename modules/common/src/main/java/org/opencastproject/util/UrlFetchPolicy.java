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

import com.google.common.net.InetAddresses;

import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.BundleContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Decides whether a network address may be contacted when fetching a URL supplied by a user.
 *
 * <p>The policy consists of a list of blocked networks and a list of networks which are exempt from that block. Both
 * are given in CIDR notation; a plain address is treated as a single host. An address is allowed if it is not covered
 * by any blocked network, or if it is covered by one of the exempt networks.
 *
 * <p>An IPv6 address which embeds an IPv4 address (IPv4 mapped and IPv4 compatible addresses, NAT64 and 6to4) is
 * matched in both forms, since contacting it reaches the embedded IPv4 address.
 *
 * <p>The default block list covers the address ranges which are not reachable from the internet and which therefore
 * can only ever refer to the Opencast host itself or to machines on its local networks. Fetching those is what turns
 * a URL parameter into a server side request forgery.
 */
public final class UrlFetchPolicy {

  private static final Logger logger = LoggerFactory.getLogger(UrlFetchPolicy.class);

  /** Configuration key for the networks which may not be contacted when fetching a URL supplied by a user */
  public static final String BLOCKED_NETWORKS_KEY = "org.opencastproject.security.fetch.blocked.networks";

  /** Configuration key for the networks which may be contacted even though {@link #BLOCKED_NETWORKS_KEY} covers them */
  public static final String EXEMPT_NETWORKS_KEY = "org.opencastproject.security.fetch.exempt.networks";

  /** Networks which are blocked unless an administrator says otherwise. */
  public static final String DEFAULT_BLOCKED_NETWORKS = String.join(", ",
      "127.0.0.0/8",     // IPv4 loopback
      "::1/128",         // IPv6 loopback
      "0.0.0.0/8",       // "this host on this network"
      "::/128",          // unspecified address
      "169.254.0.0/16",  // IPv4 link local, includes the cloud metadata services
      "fe80::/10",       // IPv6 link local
      "10.0.0.0/8",      // private use
      "172.16.0.0/12",   // private use
      "192.168.0.0/16",  // private use
      "fc00::/7",        // IPv6 unique local addresses
      "100.64.0.0/10",   // carrier grade NAT
      "192.0.0.0/24",    // IETF protocol assignments
      "198.18.0.0/15",   // benchmarking
      "224.0.0.0/4",     // IPv4 multicast
      "240.0.0.0/4",     // reserved, includes the broadcast address
      "ff00::/8",        // IPv6 multicast
      "fec0::/10",       // IPv6 site local addresses (deprecated)
      "64:ff9b:1::/48"); // NAT64 with a locally chosen translation, reaches local IPv4 networks only

  private final List<Network> blocked;
  private final List<Network> exempt;

  private UrlFetchPolicy(List<Network> blocked, List<Network> exempt) {
    this.blocked = Collections.unmodifiableList(blocked);
    this.exempt = Collections.unmodifiableList(exempt);
  }

  /**
   * Create a policy from two configuration values.
   *
   * @param blockedNetworks
   *          comma or whitespace separated list of networks in CIDR notation which may not be contacted
   * @param exemptNetworks
   *          comma or whitespace separated list of networks in CIDR notation which may be contacted even though they
   *          are covered by {@code blockedNetworks}
   * @throws IllegalArgumentException
   *           if one of the lists contains something which is not a network
   */
  public static UrlFetchPolicy create(String blockedNetworks, String exemptNetworks) {
    return new UrlFetchPolicy(parse(blockedNetworks), parse(exemptNetworks));
  }

  /**
   * Create the policy Opencast has been configured with, which is the same for every service fetching URLs.
   *
   * <p>An absent option means the defaults apply. An explicitly empty list of blocked networks disables the check,
   * which an administrator may well want on a host which cannot reach anything sensitive, so it is not treated as
   * "unset". An invalid value is reported and answered with the defaults rather than with fetching anything.
   *
   * @param bundleContext
   *          the bundle context to read the configuration from, or {@code null} to get the defaults
   */
  public static UrlFetchPolicy fromConfiguration(BundleContext bundleContext) {
    final String blockedNetworks = bundleContext == null ? null : bundleContext.getProperty(BLOCKED_NETWORKS_KEY);
    final String exemptNetworks = bundleContext == null ? null : bundleContext.getProperty(EXEMPT_NETWORKS_KEY);
    final String blocked = blockedNetworks == null
        ? DEFAULT_BLOCKED_NETWORKS
        : StringUtils.trimToEmpty(blockedNetworks);
    try {
      final UrlFetchPolicy policy = create(blocked, exemptNetworks);
      if (blocked.isEmpty()) {
        logger.warn("No networks are blocked, Opencast will fetch URLs pointing at any address it can reach. "
            + "Set {} to restrict this.", BLOCKED_NETWORKS_KEY);
      }
      return policy;
    } catch (IllegalArgumentException e) {
      logger.error("Invalid value for {} or {}, using the default settings: {}",
          BLOCKED_NETWORKS_KEY, EXEMPT_NETWORKS_KEY, e.getMessage());
      return create(DEFAULT_BLOCKED_NETWORKS, "");
    }
  }

  /** Whether the given address may be contacted. */
  public boolean isAllowed(InetAddress address) {
    final List<byte[]> forms = new ArrayList<>();
    forms.add(address.getAddress());
    final byte[] embedded = embeddedIpv4(address.getAddress());
    if (embedded != null) {
      forms.add(embedded);
    }
    for (byte[] form : forms) {
      for (Network network : exempt) {
        if (network.contains(form)) {
          return true;
        }
      }
    }
    for (byte[] form : forms) {
      for (Network network : blocked) {
        if (network.contains(form)) {
          return false;
        }
      }
    }
    return true;
  }

  private static List<Network> parse(String networks) {
    final List<Network> result = new ArrayList<>();
    if (networks == null) {
      return result;
    }
    for (String entry : networks.split("[,\\s]+")) {
      if (!entry.isEmpty()) {
        result.add(Network.parse(entry));
      }
    }
    return result;
  }

  /**
   * Return the IPv4 address embedded in an IPv6 address, or {@code null} if there is none. Such an address must be
   * matched against the IPv4 networks of the policy as well, or it would slip past them. This covers:
   * <ul>
   * <li>IPv4 mapped addresses (::ffff:a.b.c.d)</li>
   * <li>IPv4 compatible addresses (::a.b.c.d)</li>
   * <li>NAT64 addresses with the well-known prefix (64:ff9b::a.b.c.d)</li>
   * <li>6to4 addresses (2002:AABB:CCDD::/48)</li>
   * </ul>
   */
  private static byte[] embeddedIpv4(byte[] address) {
    if (address.length != 16) {
      return null;
    }
    // 6to4
    if (address[0] == 0x20 && address[1] == 0x02) {
      return new byte[] { address[2], address[3], address[4], address[5] };
    }
    final boolean nat64 = address[0] == 0 && address[1] == 0x64 && address[2] == (byte) 0xff
        && address[3] == (byte) 0x9b;
    for (int i = nat64 ? 4 : 0; i < 10; i++) {
      if (address[i] != 0) {
        return null;
      }
    }
    final boolean mapped = address[10] == (byte) 0xff && address[11] == (byte) 0xff;
    // ::a.b.c.d, but neither the unspecified address (::) nor the loopback address (::1), which are matched as IPv6
    final boolean compatible = address[10] == 0 && address[11] == 0
        && (address[12] != 0 || address[13] != 0 || address[14] != 0);
    if (nat64 ? address[10] == 0 && address[11] == 0 : mapped || compatible) {
      return new byte[] { address[12], address[13], address[14], address[15] };
    }
    return null;
  }

  /** A network, given as a base address and a prefix length. */
  private static final class Network {

    private final byte[] address;
    private final int prefixLength;

    private Network(byte[] address, int prefixLength) {
      this.address = address;
      this.prefixLength = prefixLength;
    }

    static Network parse(String entry) {
      final String[] parts = entry.split("/", -1);
      if (parts.length > 2) {
        throw new IllegalArgumentException("Not a network: " + entry);
      }
      final byte[] address;
      try {
        // Parses IP literals only and never performs a name lookup
        address = InetAddresses.forString(parts[0]).getAddress();
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("Not a network: " + entry, e);
      }
      int prefixLength = address.length * 8;
      if (parts.length == 2) {
        try {
          prefixLength = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
          throw new IllegalArgumentException("Not a prefix length: " + entry, e);
        }
        if (prefixLength < 0 || prefixLength > address.length * 8) {
          throw new IllegalArgumentException("Prefix length out of range: " + entry);
        }
      }
      return new Network(address, prefixLength);
    }

    boolean contains(byte[] candidate) {
      if (candidate.length != address.length) {
        return false;
      }
      final int fullBytes = prefixLength / 8;
      for (int i = 0; i < fullBytes; i++) {
        if (candidate[i] != address[i]) {
          return false;
        }
      }
      final int remainingBits = prefixLength % 8;
      if (remainingBits > 0) {
        final int mask = (0xff << (8 - remainingBits)) & 0xff;
        return ((candidate[fullBytes] ^ address[fullBytes]) & mask) == 0;
      }
      return true;
    }
  }
}
