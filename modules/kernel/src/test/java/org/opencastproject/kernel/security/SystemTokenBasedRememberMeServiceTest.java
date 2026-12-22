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
import static org.junit.jupiter.api.Assertions.assertNull;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetailsService;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;

/**
 * Tests the network restriction of the {@link SystemTokenBasedRememberMeService}
 */
public class SystemTokenBasedRememberMeServiceTest {

  private static final String COOKIE_NAME = "oc-remember-me";

  private static final String COOKIE_VALUE = "dGVzdA";

  private SystemTokenBasedRememberMeService service;

  @BeforeEach
  public void setUp() {
    service = new SystemTokenBasedRememberMeService("test key", EasyMock.createNiceMock(UserDetailsService.class));
    service.setCookieName(COOKIE_NAME);
  }

  private static HttpServletRequest request(String address) {
    final HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getRemoteAddr()).andReturn(address).anyTimes();
    EasyMock.expect(request.getCookies()).andReturn(new Cookie[] { new Cookie(COOKIE_NAME, COOKIE_VALUE) }).anyTimes();
    EasyMock.replay(request);
    return request;
  }

  @Test
  public void testCookieIsAcceptedFromEverywhereByDefault() {
    assertEquals(COOKIE_VALUE, service.extractRememberMeCookie(request("93.184.216.34")));
    service.setNetworks("");
    assertEquals(COOKIE_VALUE, service.extractRememberMeCookie(request("93.184.216.34")));
  }

  @Test
  public void testCookieIsIgnoredOutsideOfNetworks() {
    service.setNetworks("10.0.0.0/8, 2001:db8::/32");
    assertEquals(COOKIE_VALUE, service.extractRememberMeCookie(request("10.1.2.3")));
    assertEquals(COOKIE_VALUE, service.extractRememberMeCookie(request("2001:db8::17")));
    assertNull(service.extractRememberMeCookie(request("93.184.216.34")));
    assertNull(service.extractRememberMeCookie(request("2001:db9::17")));
  }

}
