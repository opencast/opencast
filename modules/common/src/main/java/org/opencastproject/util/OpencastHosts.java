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

import org.apache.http.HttpHost;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Opencast's own hosts, given as host and port (see {@link UrlFetchGuard#getAuthority(HttpHost)}).
 *
 * <p>Determining these hosts means asking the service registry and the organization directory, which may be a request
 * to another node. They are hence remembered for a while rather than determined for every request.
 */
public final class OpencastHosts implements Predicate<HttpHost> {

  /** How long the hosts are remembered, in milliseconds */
  public static final long MAX_AGE = 60000L;

  private final Supplier<Set<String>> source;
  private final LongSupplier clock;

  private volatile Set<String> authorities = Collections.emptySet();
  private volatile long refreshed;
  private volatile boolean loaded = false;

  /**
   * @param source
   *          determines the host and port of Opencast's own hosts, see
   *          {@link UrlFetchGuard#getOpencastAuthorities}
   */
  public OpencastHosts(Supplier<Set<String>> source) {
    this(source, System::currentTimeMillis);
  }

  OpencastHosts(Supplier<Set<String>> source, LongSupplier clock) {
    this.source = source;
    this.clock = clock;
  }

  /** Whether the target of a request is one of Opencast's own hosts. */
  @Override
  public boolean test(HttpHost target) {
    return get().contains(UrlFetchGuard.getAuthority(target));
  }

  /** Host and port of Opencast's own hosts. */
  public Set<String> get() {
    final long now = clock.getAsLong();
    if (!loaded || now - refreshed > MAX_AGE) {
      final Set<String> hosts = new HashSet<>(source.get());
      // What is left of something which is not a URL
      hosts.remove("");
      authorities = Collections.unmodifiableSet(hosts);
      refreshed = now;
      loaded = true;
    }
    return authorities;
  }
}
