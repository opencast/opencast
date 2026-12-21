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
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.servlet.FilterChain;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Tests the {@link AuthenticationNetworkFilter}
 */
public class AuthenticationNetworkFilterTest {

  private static final String INSIDE = "10.1.2.3";

  private static final String OUTSIDE = "93.184.216.34";

  private static final String BASIC = "Basic YWRtaW46b3BlbmNhc3Q=";

  private static final String DIGEST = "Digest username=\"opencast_system_account\", realm=\"Opencast\"";

  private static final String LOGIN = "/j_spring_security_check";

  private AuthenticationNetworkFilter filter;

  @BeforeEach
  public void setUp() {
    filter = new AuthenticationNetworkFilter();
  }

  /**
   * Sends a request through the filter.
   *
   * @return the status of the response, 200 standing for the request having been passed on
   */
  private int request(String address, String uri, String authorization) throws Exception {
    final HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getRemoteAddr()).andReturn(address).anyTimes();
    EasyMock.expect(request.getRequestURI()).andReturn(uri).anyTimes();
    EasyMock.expect(request.getContextPath()).andReturn("").anyTimes();
    EasyMock.expect(request.getMethod()).andReturn("POST").anyTimes();
    EasyMock.expect(request.getHeader("Authorization")).andReturn(authorization).anyTimes();

    final int[] status = { 0 };
    final HttpServletResponse response = EasyMock.createNiceMock(HttpServletResponse.class);
    response.sendError(EasyMock.anyInt(), EasyMock.anyString());
    EasyMock.expectLastCall().andAnswer(() -> {
      status[0] = (Integer) EasyMock.getCurrentArguments()[0];
      return null;
    }).anyTimes();

    final FilterChain chain = (req, res) -> status[0] = 200;

    EasyMock.replay(request, response);
    filter.doFilter(request, response, chain);
    return status[0];
  }

  @Test
  public void testNothingIsRestrictedByDefault() throws Exception {
    assertEquals(200, request(OUTSIDE, "/info/me.json", BASIC));
    assertEquals(200, request(OUTSIDE, "/info/me.json", DIGEST));
    assertEquals(200, request(OUTSIDE, LOGIN, null));
    assertEquals(200, request(OUTSIDE, "/info/me.json", null));
  }

  @Test
  public void testEmptyValuesDoNotRestrict() throws Exception {
    filter.setBasicNetworks("");
    filter.setDigestNetworks(" ");
    filter.setFormNetworks(null);
    assertEquals(200, request(OUTSIDE, "/info/me.json", BASIC));
    assertEquals(200, request(OUTSIDE, "/info/me.json", DIGEST));
    assertEquals(200, request(OUTSIDE, LOGIN, null));
  }

  @Test
  public void testBasic() throws Exception {
    filter.setBasicNetworks("10.0.0.0/8");
    assertEquals(200, request(INSIDE, "/info/me.json", BASIC));
    assertEquals(403, request(OUTSIDE, "/info/me.json", BASIC));
    assertEquals(403, request(OUTSIDE, "/info/me.json", "basic YWRtaW46b3BlbmNhc3Q="));

    // Everything else is unaffected
    assertEquals(200, request(OUTSIDE, "/info/me.json", DIGEST));
    assertEquals(200, request(OUTSIDE, LOGIN, null));
    assertEquals(200, request(OUTSIDE, "/info/me.json", null));
    assertEquals(200, request(OUTSIDE, "/info/me.json", "Bearer abc"));
  }

  @Test
  public void testDigest() throws Exception {
    filter.setDigestNetworks("10.0.0.0/8");
    assertEquals(200, request(INSIDE, "/info/me.json", DIGEST));
    assertEquals(403, request(OUTSIDE, "/info/me.json", DIGEST));
    assertEquals(403, request(OUTSIDE, "/info/me.json", "DIGEST username=\"admin\""));

    // Everything else is unaffected
    assertEquals(200, request(OUTSIDE, "/info/me.json", BASIC));
    assertEquals(200, request(OUTSIDE, LOGIN, null));
    assertEquals(200, request(OUTSIDE, "/info/me.json", null));
  }

  @Test
  public void testForm() throws Exception {
    filter.setFormNetworks("10.0.0.0/8, 2001:db8::/32");
    assertEquals(200, request(INSIDE, LOGIN, null));
    assertEquals(200, request("2001:db8::17", LOGIN, null));
    assertEquals(403, request(OUTSIDE, LOGIN, null));
    assertEquals(403, request("2001:db9::17", LOGIN, null));

    // Spring Security treats these as a login as well
    assertEquals(403, request(OUTSIDE, LOGIN + ";jsessionid=abc", null));
    assertEquals(403, request(OUTSIDE, "/some/path" + LOGIN, null));

    // Everything else is unaffected
    assertEquals(200, request(OUTSIDE, "/info/me.json", BASIC));
    assertEquals(200, request(OUTSIDE, "/info/me.json", DIGEST));
    assertEquals(200, request(OUTSIDE, "/login.html", null));
    assertEquals(200, request(OUTSIDE, LOGIN + "/more", null));
  }

  @Test
  public void testCustomLoginProcessingUrl() throws Exception {
    filter.setFormNetworks("10.0.0.0/8");
    filter.setLoginProcessingUrl("/login");
    assertEquals(403, request(OUTSIDE, "/login", null));
    assertEquals(200, request(INSIDE, "/login", null));
    assertEquals(200, request(OUTSIDE, LOGIN, null));
    assertThrows(IllegalArgumentException.class, () -> filter.setLoginProcessingUrl(" "));
  }

  @Test
  public void testAllRestricted() throws Exception {
    filter.setBasicNetworks("10.0.0.0/8");
    filter.setDigestNetworks("10.1.0.0/16");
    filter.setFormNetworks("10.2.0.0/16");
    assertEquals(200, request("10.3.0.1", "/info/me.json", BASIC));
    assertEquals(403, request("10.3.0.1", "/info/me.json", DIGEST));
    assertEquals(200, request("10.1.0.1", "/info/me.json", DIGEST));
    assertEquals(403, request("10.1.0.1", LOGIN, null));
    assertEquals(200, request("10.2.0.1", LOGIN, null));
    assertEquals(200, request(OUTSIDE, "/info/me.json", null));
  }

  @Test
  public void testInvalidConfigurationFails() {
    assertThrows(IllegalArgumentException.class, () -> filter.setBasicNetworks("campus.example.org"));
    assertThrows(IllegalArgumentException.class, () -> filter.setDigestNetworks("10.0.0.0/40"));
    assertThrows(IllegalArgumentException.class, () -> filter.setFormNetworks("10.0.0.0/8; 192.168.0.0/16"));
  }

}
