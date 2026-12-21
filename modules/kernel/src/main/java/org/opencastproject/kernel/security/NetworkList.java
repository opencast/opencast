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

import org.opencastproject.kernel.filter.proxy.TrustedProxies;

import org.apache.commons.lang3.StringUtils;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A list of networks a client address can be checked against.
 * <p>
 * This is used to limit login mechanisms to certain networks. An empty list means that there is no restriction at all,
 * so that a setting which was never configured does not lock anyone out.
 */
public final class NetworkList {

  /** A list which allows every address */
  public static final NetworkList UNRESTRICTED = new NetworkList(Collections.<IpAddressMatcher> emptyList(), "");

  private final List<IpAddressMatcher> matchers;

  private final String description;

  private NetworkList(List<IpAddressMatcher> matchers, String description) {
    this.matchers = matchers;
    this.description = description;
  }

  /**
   * Parses a comma separated list of IP addresses and CIDR ranges, both IPv4 and IPv6.
   *
   * @param value
   *          the configured value. <code>null</code> or a blank string yield an unrestricted list
   * @return the list of networks
   * @throws IllegalArgumentException
   *           if an entry is not an address or range. Silently dropping it could either lock out a network the
   *           administrator meant to allow or, if it was the only entry, lift the restriction altogether.
   */
  public static NetworkList parse(String value) {
    final List<IpAddressMatcher> matchers = new ArrayList<>();
    final List<String> entries = new ArrayList<>();
    for (String configuredEntry : StringUtils.split(StringUtils.trimToEmpty(value), ',')) {
      final String entry = StringUtils.trimToEmpty(configuredEntry);
      if (entry.isEmpty()) {
        continue;
      }
      // IpAddressMatcher would try to resolve anything else as a host name
      if (!TrustedProxies.isValidRange(entry)) {
        throw new IllegalArgumentException("Invalid network '" + entry + "'. Expected an IP address or a CIDR range.");
      }
      matchers.add(new IpAddressMatcher(entry));
      entries.add(entry);
    }
    if (matchers.isEmpty()) {
      return UNRESTRICTED;
    }
    return new NetworkList(Collections.unmodifiableList(matchers), String.join(", ", entries));
  }

  /**
   * @return whether this list allows every address
   */
  public boolean isUnrestricted() {
    return matchers.isEmpty();
  }

  /**
   * Checks if the given client address is in one of the networks.
   *
   * @param address
   *          the client address as reported by the request
   * @return <code>true</code> if the list is unrestricted or the address is part of it. Anything which is not an IP
   *         address literal is never part of a restricted list.
   */
  public boolean allows(String address) {
    if (matchers.isEmpty()) {
      return true;
    }
    if (!TrustedProxies.isIpLiteral(address)) {
      return false;
    }
    for (IpAddressMatcher matcher : matchers) {
      if (matcher.matches(address)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public String toString() {
    return matchers.isEmpty() ? "any" : description;
  }

}
