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

import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.serviceregistry.api.HostRegistration;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.systems.OpencastConstants;

import org.apache.commons.lang3.StringUtils;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.routing.RoutingSupport;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.Method;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Guards the fetching of URLs which may have been supplied by a user, so that they cannot be used to make Opencast
 * read from its own host or from machines on its local networks (server side request forgery).
 *
 * <p>Fetching such a URL safely takes three things, which this class provides the pieces for:
 * <ol>
 * <li>Only http and https are fetched, see {@link #requireHttp(URI)}.</li>
 * <li>The host is resolved and its addresses are checked against a {@link UrlFetchPolicy}. The connection is then
 * made to the checked addresses only, since the name could resolve to something else when asked again. See
 * {@link #check(URI)}, whose result is meant to be passed to
 * {@link org.opencastproject.security.api.TrustedHttpClient#executeWithoutRedirects}.</li>
 * <li>Redirects are followed by the caller, which repeats the steps above for every hop. See
 * {@link #getRedirectTarget(URI, HttpResponse)}.</li>
 * </ol>
 */
public final class UrlFetchGuard {

  private static final Logger logger = LoggerFactory.getLogger(UrlFetchGuard.class);

  /** The maximum number of redirects to follow when fetching a URL supplied by a user */
  public static final int MAX_REDIRECTS = 5;

  /** Resolves a host name to its addresses. */
  @FunctionalInterface
  public interface HostResolver {
    InetAddress[] resolve(String host) throws UnknownHostException;
  }

  private final UrlFetchPolicy policy;
  private final HostResolver hostResolver;
  private final Predicate<HttpHost> exemptHost;

  /**
   * @param policy
   *          decides which addresses may be contacted
   * @param hostResolver
   *          resolves host names, usually {@code InetAddress::getAllByName}
   * @param exemptHost
   *          hosts which are not subject to the policy, usually Opencast's own
   */
  public UrlFetchGuard(UrlFetchPolicy policy, HostResolver hostResolver, Predicate<HttpHost> exemptHost) {
    this.policy = policy;
    this.hostResolver = hostResolver;
    this.exemptHost = exemptHost;
  }

  /**
   * Verify that a URL only uses a scheme which is fetched over the network. Note that the scheme is compared case
   * insensitively and that opaque URIs (e.g. "jar:http://host/a.jar!/b.xml") are rejected: both would otherwise slip
   * past a check while still being resolved by java.net.URL.
   *
   * @throws IOException
   *           if the URL is not an http(s) URL
   */
  public static void requireHttp(URI uri) throws IOException {
    final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (uri.isOpaque() || !("http".equals(scheme) || "https".equals(scheme))) {
      throw new IOException("Refusing to fetch content from URI with scheme '" + scheme + "'");
    }
  }

  /**
   * Verify that a URL may be fetched, ie that it does not point at an address the fetch policy blocks.
   *
   * @return the resolver to use for fetching the URL, which yields the addresses that have been checked and nothing
   *         else
   * @throws IOException
   *           if the host cannot be resolved or any of its addresses is blocked
   */
  public DnsResolver check(URI uri) throws IOException {
    // Determine the host the same way the HTTP client does, so that the host which is checked is the host which is
    // contacted. This also covers host names java.net.URI does not accept, eg those containing an underscore.
    final HttpHost target = getTarget(uri);
    if (target == null || StringUtils.isBlank(target.getHostName())) {
      throw new IOException("Refusing to fetch " + uri + ": the URL has no host");
    }
    final String host = target.getHostName();
    if (exemptHost.test(target)) {
      logger.debug("Not checking {} against the fetch policy since its host is exempt", uri);
      return SystemDefaultDnsResolver.INSTANCE;
    }

    final InetAddress[] addresses;
    try {
      addresses = hostResolver.resolve(host);
    } catch (UnknownHostException e) {
      throw new IOException("Refusing to fetch " + uri + ": unable to resolve " + host, e);
    }

    // A host is rejected if any of its addresses is blocked, so that a name resolving to both an allowed and a
    // blocked address cannot be used to reach the latter.
    for (InetAddress address : addresses) {
      if (!policy.isAllowed(address)) {
        logger.warn("Refusing to fetch {}: {} resolves to {}, which is in a network blocked by {}",
            uri, host, address.getHostAddress(), UrlFetchPolicy.BLOCKED_NETWORKS_KEY);
        throw new IOException("Refusing to fetch " + uri + ": the host resolves to a blocked address");
      }
    }

    return new DnsResolver() {
      @Override
      public InetAddress[] resolve(String name) throws UnknownHostException {
        requireCheckedHost(name);
        return addresses.clone();
      }

      @Override
      public String resolveCanonicalHostname(String name) throws UnknownHostException {
        // Answered without asking the name service, whose answer would not have been checked
        requireCheckedHost(name);
        return host;
      }

      private void requireCheckedHost(String name) throws UnknownHostException {
        if (!host.equalsIgnoreCase(name)) {
          throw new UnknownHostException("Refusing to resolve " + name + " while fetching " + uri);
        }
      }
    };
  }

  /**
   * The host a request for a URL is sent to, determined the same way the HTTP client does. This also covers host names
   * java.net.URI does not accept, eg those containing an underscore. Note that the host name of an IPv6 address keeps
   * its brackets, as it does for the HTTP client.
   *
   * @return the host, or {@code null} if the URL does not name one
   */
  public static HttpHost getTarget(URI uri) {
    if (uri == null) {
      return null;
    }
    try {
      return RoutingSupport.determineHost(new BasicHttpRequest(Method.GET, uri));
    } catch (HttpException | IllegalArgumentException e) {
      logger.debug("{} does not name a host", uri, e);
      return null;
    }
  }

  /**
   * Whether the path of a URL means the same to every server, so that it can be compared as a string. This is not the
   * case if it contains dot segments, empty segments, path parameters, backslashes or encoded characters which
   * servers commonly decode before matching the path, such as an encoded slash or dot. A server may then match the
   * path against something other than what has been compared, eg {@code /files/../admin-ng/users/users.json} against
   * {@code /admin-ng/users/users.json}.
   */
  public static boolean hasPlainPath(URI uri) {
    final String path = uri.getRawPath();
    if (StringUtils.isEmpty(path) || !path.startsWith("/")) {
      return false;
    }
    if (StringUtils.containsAny(path, ';', '\\') || path.contains("//")) {
      return false;
    }
    final String lower = path.toLowerCase(Locale.ROOT);
    if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c") || lower.contains("%25")
        || lower.contains("%3b") || lower.contains("%00")) {
      return false;
    }
    for (String segment : path.substring(1).split("/", -1)) {
      if (".".equals(segment) || "..".equals(segment)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Return the URL a response redirects to, or {@code null} if it is not a redirect.
   *
   * @throws IOException
   *           if the response is a redirect which must not be followed
   */
  public static URI getRedirectTarget(URI requested, HttpResponse response) throws IOException {
    final int status = response.getCode();
    if (status != HttpStatus.SC_MOVED_PERMANENTLY && status != HttpStatus.SC_MOVED_TEMPORARILY
        && status != HttpStatus.SC_SEE_OTHER && status != HttpStatus.SC_TEMPORARY_REDIRECT
        && status != HttpStatus.SC_PERMANENT_REDIRECT) {
      return null;
    }

    final Header location = response.getFirstHeader("Location");
    if (location == null || StringUtils.isBlank(location.getValue())) {
      throw new IOException(requested + " returns http " + status + " without a location to redirect to");
    }

    final URI target;
    try {
      target = requested.resolve(StringUtils.trim(location.getValue()));
    } catch (IllegalArgumentException e) {
      throw new IOException(requested + " redirects to an invalid location: " + location.getValue(), e);
    }

    final String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(Locale.ROOT);
    if (target.isOpaque() || !("http".equals(scheme) || "https".equals(scheme))) {
      throw new IOException("Refusing to follow redirect from " + requested + " to URI with scheme '" + scheme + "'");
    }
    return target;
  }

  /**
   * Host and port of Opencast's own hosts, which are the nodes registered in the service registry, the servers of the
   * organizations and the hosts the organizations serve their files from. These include the hosts the trusted HTTP
   * client regards as Opencast. Compare them to {@link #getAuthority(HttpHost)}.
   *
   * <p>Hosts which could not be determined are left out, see {@link #addOpencastAuthorities} to learn about that.
   *
   * @param serviceRegistry
   *          the service registry, may be {@code null}
   * @param organizationDirectoryService
   *          the organization directory, may be {@code null}
   */
  public static Set<String> getOpencastAuthorities(ServiceRegistry serviceRegistry,
          OrganizationDirectoryService organizationDirectoryService) {
    final Set<String> authorities = new HashSet<>();
    addOpencastAuthorities(authorities, serviceRegistry, organizationDirectoryService);
    return authorities;
  }

  /**
   * Add host and port of Opencast's own hosts to a set, see {@link #getOpencastAuthorities}.
   *
   * <p>The service registry and the organization directory are asked independently, so that one of them failing does
   * not leave out the hosts the other one knows.
   *
   * @return whether all hosts could be determined. If not, those which could not are left out rather than exempting
   *         hosts which could not be verified, and the caller should try again soon, see {@link OpencastHosts}.
   */
  public static boolean addOpencastAuthorities(Set<String> authorities, ServiceRegistry serviceRegistry,
          OrganizationDirectoryService organizationDirectoryService) {
    boolean complete = true;
    if (serviceRegistry != null) {
      try {
        for (HostRegistration host : serviceRegistry.getHostRegistrations()) {
          authorities.add(getAuthority(host.getBaseUrl()));
        }
      } catch (Exception e) {
        logger.warn("Unable to determine the nodes of the Opencast cluster", e);
        complete = false;
      }
    }
    if (organizationDirectoryService != null) {
      try {
        for (Organization organization : organizationDirectoryService.getOrganizations()) {
          for (Map.Entry<String, Integer> server : organization.getServers().entrySet()) {
            // The name of a server is a host name, which the default organization prefixes with a scheme
            final String name = StringUtils.contains(server.getKey(), "://")
                ? StringUtils.substringAfter(server.getKey(), "://")
                : server.getKey();
            if (server.getValue() != null) {
              authorities.add(getAuthority(null, name, server.getValue()));
            }
          }
        }
        // The hosts the organizations serve their files from, which may have been given a name of their own
        for (String url : getWorkingFileRepositoryUrls(organizationDirectoryService)) {
          authorities.add(getAuthority(url));
        }
        for (String url : getAssetManagerUrls(organizationDirectoryService)) {
          authorities.add(getAuthority(url));
        }
      } catch (Exception e) {
        logger.warn("Unable to determine the hosts of the organizations", e);
        complete = false;
      }
    }
    // What is left of something which is not a URL
    authorities.remove("");
    return complete;
  }

  /**
   * The URLs the organizations have been configured to serve the working file repository from, without the path of
   * the service. Organizations without a URL of their own use the one of the node, which is not part of the result.
   *
   * <p>These are the URLs of all organizations rather than the current one, so that the result may be remembered and
   * used whatever the organization a request is made for.
   */
  public static Set<String> getWorkingFileRepositoryUrls(OrganizationDirectoryService organizationDirectoryService) {
    final Set<String> urls = new HashSet<>();
    for (Organization organization : getOrganizations(organizationDirectoryService)) {
      addUrl(urls, organization, OpencastConstants.WFR_URL_ORG_PROPERTY);
    }
    return urls;
  }

  /**
   * The URLs the organizations have been configured to serve the files of the asset manager from, without the path of
   * the service. This is the URL of the asset manager of an organization or else the one of its admin interface, as
   * that is what the location of a file of the asset manager is built from. Organizations with neither use the URL of
   * the node, which is not part of the result.
   *
   * <p>These are the URLs of all organizations rather than the current one, so that the result may be remembered and
   * used whatever the organization a request is made for.
   */
  public static Set<String> getAssetManagerUrls(OrganizationDirectoryService organizationDirectoryService) {
    final Set<String> urls = new HashSet<>();
    for (Organization organization : getOrganizations(organizationDirectoryService)) {
      if (!addUrl(urls, organization, OpencastConstants.ASSET_MANAGER_URL_ORG_PROPERTY)) {
        addUrl(urls, organization, OpencastConstants.ADMIN_URL_ORG_PROPERTY);
      }
    }
    return urls;
  }

  private static List<Organization> getOrganizations(OrganizationDirectoryService organizationDirectoryService) {
    if (organizationDirectoryService == null) {
      return Collections.emptyList();
    }
    final List<Organization> organizations = organizationDirectoryService.getOrganizations();
    return organizations == null ? Collections.emptyList() : organizations;
  }

  /** Add the URL an organization has been given by a property, if any. */
  private static boolean addUrl(Set<String> urls, Organization organization, String property) {
    final Map<String, String> properties = organization.getProperties();
    final String url = properties == null ? null : StringUtils.trimToNull(properties.get(property));
    if (url == null) {
      return false;
    }
    urls.add(url);
    return true;
  }

  /** Host and port of the target of a request. */
  public static String getAuthority(HttpHost target) {
    return getAuthority(target.getSchemeName(), target.getHostName(), target.getPort());
  }

  /**
   * Host and port of a URL, which may also be given as a host name or as host and port without a scheme. Returns the
   * empty string if this is not a URL.
   */
  public static String getAuthority(String url) {
    if (StringUtils.isBlank(url)) {
      return "";
    }
    final String withScheme = StringUtils.contains(url, "://") ? url : "http://" + StringUtils.trim(url);
    try {
      final HttpHost host = getTarget(new URI(withScheme));
      return host == null ? "" : getAuthority(host);
    } catch (URISyntaxException e) {
      logger.debug("{} is not a valid URL", url, e);
      return "";
    }
  }

  /** Host and port of a URL, with the port of the scheme filled in if the URL does not name one. */
  private static String getAuthority(String scheme, String host, int port) {
    int effectivePort = port;
    if (effectivePort < 0) {
      effectivePort = "https".equalsIgnoreCase(scheme) ? 443 : 80;
    }
    return StringUtils.lowerCase(StringUtils.trimToEmpty(host), Locale.ROOT) + ":" + effectivePort;
  }
}
