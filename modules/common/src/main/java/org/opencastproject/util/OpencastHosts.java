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

import org.apache.hc.core5.http.HttpHost;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 *
 * <p>If they cannot be determined completely, for example while the database of the service registry is not
 * available, the hosts known so far are kept and determining them is tried again soon. Forgetting them would refuse
 * requests to Opencast's own hosts and accept locations there as if they were elsewhere, for as long as an incomplete
 * result is remembered.
 *
 * <p>The same goes for the locations below these hosts which Opencast serves its files from, so they may be remembered
 * using this class as well, see {@link #get()}.
 */
public final class OpencastHosts implements Predicate<HttpHost> {

  private static final Logger logger = LoggerFactory.getLogger(OpencastHosts.class);

  /** How long the hosts are remembered, in milliseconds */
  public static final long MAX_AGE = 60000L;

  /** How long the hosts are remembered if they could not be determined completely, in milliseconds */
  public static final long RETRY_AGE = 5000L;

  /** Determines Opencast's own hosts. */
  @FunctionalInterface
  public interface Source {
    /**
     * Add the hosts to the given set.
     *
     * @return whether all of them could be determined. If not, the hosts known from before are kept.
     */
    boolean collect(Set<String> hosts);
  }

  private final Source source;
  private final LongSupplier clock;

  private volatile Set<String> authorities = Collections.emptySet();
  private volatile long refreshed;
  private volatile long maxAge = MAX_AGE;
  private volatile boolean loaded = false;

  /**
   * @param source
   *          determines the host and port of Opencast's own hosts, see
   *          {@link UrlFetchGuard#addOpencastAuthorities}
   */
  public OpencastHosts(Source source) {
    this(source, System::currentTimeMillis);
  }

  /**
   * @param source
   *          determines the host and port of Opencast's own hosts, which is taken to be all of them
   */
  public OpencastHosts(Supplier<Set<String>> source) {
    this(source, System::currentTimeMillis);
  }

  OpencastHosts(Supplier<Set<String>> source, LongSupplier clock) {
    this(hosts -> {
      hosts.addAll(source.get());
      return true;
    }, clock);
  }

  OpencastHosts(Source source, LongSupplier clock) {
    this.source = source;
    this.clock = clock;
  }

  /** Whether the target of a request is one of Opencast's own hosts. */
  @Override
  public boolean test(HttpHost target) {
    return get().contains(UrlFetchGuard.getAuthority(target));
  }

  /** Host and port of Opencast's own hosts, or whatever else the source determines. */
  public Set<String> get() {
    final long now = clock.getAsLong();
    if (!loaded || now - refreshed > maxAge) {
      final Set<String> hosts = new HashSet<>();
      boolean complete;
      try {
        complete = source.collect(hosts);
      } catch (RuntimeException e) {
        logger.warn("Unable to determine the Opencast hosts", e);
        complete = false;
      }
      if (!complete) {
        // Keep what has been known so far rather than forgetting hosts because they could not be looked up
        hosts.addAll(authorities);
      }
      // What is left of something which is not a URL
      hosts.remove("");
      hosts.remove(null);
      authorities = Collections.unmodifiableSet(hosts);
      maxAge = complete ? MAX_AGE : RETRY_AGE;
      refreshed = now;
      loaded = true;
    }
    return authorities;
  }
}
