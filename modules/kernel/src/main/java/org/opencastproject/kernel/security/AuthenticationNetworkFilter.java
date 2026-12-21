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

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Limits the networks from which clients may log in using HTTP Basic authentication, HTTP Digest authentication or
 * the login form.
 * <p>
 * The filter needs to run before the filters handling these logins. A login attempt from an address outside of the
 * networks configured for its mechanism is rejected with <code>403 Forbidden</code> before the credentials are looked
 * at. Requests which do not try to log in using one of the mechanisms are passed on untouched. In particular, this
 * does not affect sessions which already exist.
 * <p>
 * Each mechanism has its own list of networks. A mechanism without one is not restricted.
 * <p>
 * The client address is taken from the request, which means that it is only meaningful if the
 * {@link org.opencastproject.kernel.filter.proxy.TrustedProxies trusted proxies} are configured properly.
 */
public class AuthenticationNetworkFilter implements Filter {

  private static final Logger logger = LoggerFactory.getLogger(AuthenticationNetworkFilter.class);

  private static final String AUTHORIZATION = "Authorization";

  private static final String BASIC_PREFIX = "Basic ";

  private static final String DIGEST_PREFIX = "Digest ";

  /** The URL Spring Security's form login listens on unless configured otherwise */
  public static final String DEFAULT_LOGIN_PROCESSING_URL = "/j_spring_security_check";

  private NetworkList basicNetworks = NetworkList.UNRESTRICTED;

  private NetworkList digestNetworks = NetworkList.UNRESTRICTED;

  private NetworkList formNetworks = NetworkList.UNRESTRICTED;

  private String loginProcessingUrl = DEFAULT_LOGIN_PROCESSING_URL;

  @Override
  public void init(FilterConfig filterConfig) throws ServletException {
  }

  @Override
  public void destroy() {
  }

  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
          throws IOException, ServletException {
    final HttpServletRequest httpRequest = (HttpServletRequest) request;
    final String address = httpRequest.getRemoteAddr();

    String rejected = null;
    final String authorization = httpRequest.getHeader(AUTHORIZATION);
    if (startsWithIgnoreCase(authorization, BASIC_PREFIX) && !basicNetworks.allows(address)) {
      rejected = "HTTP Basic";
    } else if (startsWithIgnoreCase(authorization, DIGEST_PREFIX) && !digestNetworks.allows(address)) {
      rejected = "HTTP Digest";
    } else if (isFormLogin(httpRequest) && !formNetworks.allows(address)) {
      rejected = "form";
    }

    if (rejected != null) {
      logger.info("Rejecting {} login from '{}' since the address is not in the networks allowed for this kind of "
              + "login", rejected, address);
      ((HttpServletResponse) response).sendError(HttpServletResponse.SC_FORBIDDEN,
              "Logging in this way is not allowed from your network");
      return;
    }

    chain.doFilter(request, response);
  }

  /**
   * Checks if the form login filter would handle this request. This deliberately uses the very same matching as
   * Spring Security's <code>AbstractAuthenticationProcessingFilter</code>, and like that one it does not look at the
   * request method.
   */
  private boolean isFormLogin(HttpServletRequest request) {
    String uri = request.getRequestURI();
    if (uri == null) {
      return false;
    }
    final int pathParameter = uri.indexOf(';');
    if (pathParameter > 0) {
      uri = uri.substring(0, pathParameter);
    }
    return uri.endsWith(StringUtils.defaultString(request.getContextPath()) + loginProcessingUrl);
  }

  private static boolean startsWithIgnoreCase(String value, String prefix) {
    return value != null && value.regionMatches(true, 0, prefix, 0, prefix.length());
  }

  /**
   * @param networks
   *          comma separated list of IP addresses and CIDR ranges allowed to use HTTP Basic authentication. An empty
   *          value allows all networks.
   */
  public void setBasicNetworks(String networks) {
    this.basicNetworks = NetworkList.parse(networks);
    logger.info("Networks allowed to use HTTP Basic authentication: {}", basicNetworks);
  }

  /**
   * @param networks
   *          comma separated list of IP addresses and CIDR ranges allowed to use HTTP Digest authentication. An empty
   *          value allows all networks.
   */
  public void setDigestNetworks(String networks) {
    this.digestNetworks = NetworkList.parse(networks);
    logger.info("Networks allowed to use HTTP Digest authentication: {}", digestNetworks);
  }

  /**
   * @param networks
   *          comma separated list of IP addresses and CIDR ranges allowed to use the login form. An empty value allows
   *          all networks.
   */
  public void setFormNetworks(String networks) {
    this.formNetworks = NetworkList.parse(networks);
    logger.info("Networks allowed to use the login form: {}", formNetworks);
  }

  /**
   * @param loginProcessingUrl
   *          the URL the login form is submitted to. Only needs to be set if the form login is not using the default.
   */
  public void setLoginProcessingUrl(String loginProcessingUrl) {
    if (StringUtils.isBlank(loginProcessingUrl)) {
      throw new IllegalArgumentException("The login processing URL must not be empty");
    }
    this.loginProcessingUrl = loginProcessingUrl;
  }

}
