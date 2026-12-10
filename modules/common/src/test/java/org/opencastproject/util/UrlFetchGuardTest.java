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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.serviceregistry.api.HostRegistration;
import org.opencastproject.serviceregistry.api.HostRegistrationInMemory;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;

import com.google.common.net.InetAddresses;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.routing.RoutingSupport;
import org.apache.hc.core5.http.HttpHost;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class UrlFetchGuardTest {

  private static final UrlFetchPolicy DEFAULTS
      = UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS, "");

  private UrlFetchGuard guard(String address) {
    return new UrlFetchGuard(DEFAULTS, host -> new InetAddress[] { InetAddresses.forString(address) },
        host -> "localhost:8080".equals(UrlFetchGuard.getAuthority(host)));
  }

  @Test
  public void testAuthority() {
    assertEquals("example.org:80", UrlFetchGuard.getAuthority("http://Example.org"));
    assertEquals("example.org:443", UrlFetchGuard.getAuthority("https://example.org/path"));
    assertEquals("example.org:8080", UrlFetchGuard.getAuthority("http://example.org:8080"));
    assertEquals("example.org:80", UrlFetchGuard.getAuthority("example.org"));
    assertEquals("example.org:8080", UrlFetchGuard.getAuthority("example.org:8080"));
    assertEquals("media_server:8080", UrlFetchGuard.getAuthority("http://media_server:8080/file"));
    assertEquals("example.org:443", UrlFetchGuard.getAuthority(new HttpHost("https", "example.org", -1)));
    assertEquals("", UrlFetchGuard.getAuthority((String) null));
    assertEquals("", UrlFetchGuard.getAuthority("http://exa mple.org"));
  }

  @Test
  public void testOpencastAuthorities() throws Exception {
    final HostRegistration node = new HostRegistrationInMemory("https://admin.example.org", "10.0.0.1", "admin",
        4.0f, 2, 4194304);
    final ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    EasyMock.expect(serviceRegistry.getHostRegistrations()).andReturn(List.of(node)).anyTimes();
    final Organization organization = EasyMock.createNiceMock(Organization.class);
    EasyMock.expect(organization.getServers()).andReturn(Collections.singletonMap("tenant.example.org", 8443))
        .anyTimes();
    final OrganizationDirectoryService organizations = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizations.getOrganizations()).andReturn(List.of(organization)).anyTimes();
    EasyMock.replay(serviceRegistry, organization, organizations);

    assertEquals(Set.of("admin.example.org:443", "tenant.example.org:8443"),
        UrlFetchGuard.getOpencastAuthorities(serviceRegistry, organizations));
    assertTrue(UrlFetchGuard.getOpencastAuthorities(null, null).isEmpty());
  }

  /** The service registry and the organization directory are asked independently of each other. */
  @Test
  public void testOpencastAuthoritiesIfLookupFails() throws Exception {
    final HostRegistration node = new HostRegistrationInMemory("https://admin.example.org", "10.0.0.1", "admin",
        4.0f, 2, 4194304);
    final ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    EasyMock.expect(serviceRegistry.getHostRegistrations()).andReturn(List.of(node)).anyTimes();
    final ServiceRegistry failingRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    EasyMock.expect(failingRegistry.getHostRegistrations())
        .andThrow(new ServiceRegistryException("No database")).anyTimes();
    final Organization organization = EasyMock.createNiceMock(Organization.class);
    EasyMock.expect(organization.getServers()).andReturn(Collections.singletonMap("tenant.example.org", 8443))
        .anyTimes();
    final OrganizationDirectoryService organizations = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizations.getOrganizations()).andReturn(List.of(organization)).anyTimes();
    final OrganizationDirectoryService failingOrganizations
        = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(failingOrganizations.getOrganizations())
        .andThrow(new IllegalStateException("No organizations")).anyTimes();
    EasyMock.replay(serviceRegistry, failingRegistry, organization, organizations, failingOrganizations);

    Set<String> authorities = new HashSet<>();
    assertTrue(UrlFetchGuard.addOpencastAuthorities(authorities, serviceRegistry, organizations));
    assertEquals(Set.of("admin.example.org:443", "tenant.example.org:8443"), authorities);

    authorities = new HashSet<>();
    assertFalse(UrlFetchGuard.addOpencastAuthorities(authorities, failingRegistry, organizations));
    assertEquals(Set.of("tenant.example.org:8443"), authorities);

    authorities = new HashSet<>();
    assertFalse(UrlFetchGuard.addOpencastAuthorities(authorities, serviceRegistry, failingOrganizations));
    assertEquals(Set.of("admin.example.org:443"), authorities);

    assertTrue(UrlFetchGuard.addOpencastAuthorities(new HashSet<>(), null, null));
  }

  private static Organization organization(Map<String, String> properties) {
    final Organization organization = EasyMock.createNiceMock(Organization.class);
    EasyMock.expect(organization.getServers()).andReturn(Collections.emptyMap()).anyTimes();
    EasyMock.expect(organization.getProperties()).andReturn(properties).anyTimes();
    EasyMock.replay(organization);
    return organization;
  }

  /**
   * The files of an organization may be served from URLs of its own. Those of all organizations are Opencast's own,
   * whatever the organization of the current request.
   */
  @Test
  public void testOrganizationFileUrls() throws Exception {
    final OrganizationDirectoryService organizations = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(organizations.getOrganizations()).andReturn(List.of(
        organization(Map.of(
            "org.opencastproject.file.repo.url", "http://a-files.example.org:8080",
            "org.opencastproject.admin.ui.url", "https://a-admin.example.org")),
        organization(Map.of(
            "org.opencastproject.file.repo.url", " http://b-files.example.org ",
            "org.opencastproject.assetmanager.url", "https://b-assets.example.org",
            "org.opencastproject.admin.ui.url", "https://b-admin.example.org")),
        organization(Map.of("org.opencastproject.assetmanager.url", " ")),
        organization(null))).anyTimes();
    EasyMock.replay(organizations);

    assertEquals(Set.of("http://a-files.example.org:8080", "http://b-files.example.org"),
        UrlFetchGuard.getWorkingFileRepositoryUrls(organizations));
    // The URL of the admin interface is used only if the asset manager has none of its own
    assertEquals(Set.of("https://a-admin.example.org", "https://b-assets.example.org"),
        UrlFetchGuard.getAssetManagerUrls(organizations));
    assertEquals(Set.of("a-files.example.org:8080", "b-files.example.org:80", "a-admin.example.org:443",
        "b-assets.example.org:443"), UrlFetchGuard.getOpencastAuthorities(null, organizations));

    assertTrue(UrlFetchGuard.getWorkingFileRepositoryUrls(null).isEmpty());
    assertTrue(UrlFetchGuard.getAssetManagerUrls(null).isEmpty());
  }

  @Test
  public void testCheck() throws Exception {
    // A public address is allowed, and the resolver yields what has been checked
    final DnsResolver resolver = guard("93.184.216.34").check(URI.create("http://www.example.org/file"));
    assertEquals(InetAddresses.forString("93.184.216.34"), resolver.resolve("www.example.org")[0]);

    // An exempt host is not checked
    assertNotNull(guard("127.0.0.1").check(URI.create("http://localhost:8080/files/file")));

    final String[] refused = new String[] {
        "http://www.example.org/file",
        "http://localhost:9200/index",
        "http://media_server/file",
        "http:///file",
    };
    for (String uri : refused) {
      try {
        guard("127.0.0.1").check(URI.create(uri));
        fail("Allowed " + uri);
      } catch (IOException e) {
        assertTrue(e.getMessage().startsWith("Refusing to fetch"), e.getMessage());
      }
    }
  }

  /**
   * The resolver must answer the host name the HTTP client asks it for. That name keeps the brackets of an IPv6 address
   * and may contain characters java.net.URI does not accept.
   */
  @Test
  public void testCheckAnswersHostOfHttpClient() throws Exception {
    final UrlFetchGuard guard = new UrlFetchGuard(DEFAULTS, InetAddress::getAllByName, host -> false);
    final URI ipv6 = URI.create("http://[2001:db8::1]:8080/file");
    final String ipv6Host = RoutingSupport.determineHost(new HttpGet(ipv6)).getHostName();
    assertEquals(InetAddresses.forString("2001:db8::1"), guard.check(ipv6).resolve(ipv6Host)[0]);
    assertEquals(ipv6Host, UrlFetchGuard.getTarget(ipv6).getHostName());

    final URI underscore = URI.create("http://media_server:8080/file");
    assertEquals("media_server", RoutingSupport.determineHost(new HttpGet(underscore)).getHostName());
    assertEquals("media_server", UrlFetchGuard.getTarget(underscore).getHostName());
    assertEquals(8080, UrlFetchGuard.getTarget(underscore).getPort());
  }

  @Test
  public void testRequireHttp() throws Exception {
    UrlFetchGuard.requireHttp(URI.create("http://example.org/file"));
    UrlFetchGuard.requireHttp(URI.create("HTTPS://example.org/file"));
    for (String uri : new String[] { "file:///etc/passwd", "FILE:///etc/passwd", "ftp://example.org/file",
        "jar:http://example.org/a.jar!/b.xml", "http:example.org/file", "/file" }) {
      try {
        UrlFetchGuard.requireHttp(URI.create(uri));
        fail("Allowed " + uri);
      } catch (IOException e) {
        assertTrue(e.getMessage().startsWith("Refusing to fetch"), e.getMessage());
      }
    }
  }

  @Test
  public void testPlainPath() {
    assertTrue(UrlFetchGuard.hasPlainPath(URI.create("http://localhost:8080/files/mediapackage/mp/el/file.mp4")));
    assertTrue(UrlFetchGuard.hasPlainPath(URI.create("http://localhost:8080/files/mediapackage/mp/el/a%20b.mp4")));
    assertTrue(UrlFetchGuard.hasPlainPath(URI.create("http://localhost:8080/files/file.mp4?token=abc")));
    assertTrue(UrlFetchGuard.hasPlainPath(URI.create("http://localhost:8080/files/file..mp4")));

    for (String url : new String[] {
        "http://localhost:8080",
        "http://localhost:8080/files/../admin-ng/users/users.json",
        "http://localhost:8080/files/./mediapackage/mp",
        "http://localhost:8080/files/mediapackage/..",
        "http://localhost:8080/files/%2e%2e/admin-ng/users/users.json",
        "http://localhost:8080/files/%2E%2E/admin-ng/users/users.json",
        "http://localhost:8080/files/..%2fadmin-ng/users/users.json",
        "http://localhost:8080/files/%252e%252e/admin-ng",
        "http://localhost:8080/files/..;/admin-ng/users/users.json",
        "http://localhost:8080/files;x=y/mediapackage/mp",
        "http://localhost:8080/files//admin-ng",
        "http://localhost:8080/files/%5c..%5cadmin-ng",
        "http://localhost:8080/files/a%3bb",
        "http://localhost:8080/files/a%00b",
    }) {
      assertFalse(UrlFetchGuard.hasPlainPath(URI.create(url)), url);
    }
  }
}
