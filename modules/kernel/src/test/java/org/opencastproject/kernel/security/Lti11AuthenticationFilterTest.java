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

import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.service.component.ComponentContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.servlet.FilterChain;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Tests the {@link Lti11AuthenticationFilter}
 */
public class Lti11AuthenticationFilterTest {

  private static final String LAUNCH_URL = "http://localhost:8080/lti";
  private static final String CONSUMER_KEY = "moodle-key";
  private static final String CONSUMER_SECRET = "moodle-secret";
  private static final String UNKNOWN_CONSUMER_KEY = "unknown-key";

  private Lti11AuthenticationFilter filter;
  private LtiLaunchAuthenticationHandler authenticationHandler;
  private Authentication authentication;

  @BeforeEach
  public void setUp() throws Exception {
    Hashtable<String, Object> properties = new Hashtable<>();
    properties.put("oauth.consumer.name.1", "moodle");
    properties.put("oauth.consumer.key.1", CONSUMER_KEY);
    properties.put("oauth.consumer.secret.1", CONSUMER_SECRET);
    ComponentContext cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getProperties()).andReturn(properties).anyTimes();
    EasyMock.replay(cc);
    OAuthConsumerDetailsService consumerDetailsService = new OAuthConsumerDetailsService();
    consumerDetailsService.activate(cc);

    authentication = EasyMock.createNiceMock(Authentication.class);
    authenticationHandler = EasyMock.createMock(LtiLaunchAuthenticationHandler.class);

    filter = new Lti11AuthenticationFilter();
    filter.setOAuthConsumerDetailsService(consumerDetailsService);
    filter.setLtiLaunchAuthenticationHandler(authenticationHandler);

    SecurityContextHolder.clearContext();
  }

  @AfterEach
  public void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  public void testKnownConsumerWithValidSignature() throws Exception {
    Map<String, String> parameters = launchParameters(CONSUMER_KEY, "HMAC-SHA1");
    parameters.put("oauth_signature", hmacSha1Signature(parameters, CONSUMER_SECRET));
    assertAccepted(parameters);
  }

  @Test
  public void testKnownConsumerWithWrongSecret() throws Exception {
    Map<String, String> parameters = launchParameters(CONSUMER_KEY, "HMAC-SHA1");
    parameters.put("oauth_signature", hmacSha1Signature(parameters, "wrong-secret"));
    assertRejected(parameters);
  }

  @Test
  public void testKnownConsumerWithEmptySecretSignature() throws Exception {
    Map<String, String> parameters = launchParameters(CONSUMER_KEY, "HMAC-SHA1");
    parameters.put("oauth_signature", hmacSha1Signature(parameters, ""));
    assertRejected(parameters);
  }

  /** An unknown consumer must not be verified against an empty secret. */
  @Test
  public void testUnknownConsumerWithEmptySecretHmacSignature() throws Exception {
    Map<String, String> parameters = launchParameters(UNKNOWN_CONSUMER_KEY, "HMAC-SHA1");
    parameters.put("oauth_signature", hmacSha1Signature(parameters, ""));
    assertRejected(parameters);
  }

  /** With PLAINTEXT, the signature for an empty secret is just "&amp;". */
  @Test
  public void testUnknownConsumerWithEmptySecretPlaintextSignature() throws Exception {
    Map<String, String> parameters = launchParameters(UNKNOWN_CONSUMER_KEY, "PLAINTEXT");
    parameters.put("oauth_signature", "&");
    assertRejected(parameters);
  }

  @Test
  public void testMissingConsumerKey() throws Exception {
    Map<String, String> parameters = launchParameters(null, "HMAC-SHA1");
    parameters.put("oauth_signature", hmacSha1Signature(parameters, ""));
    assertRejected(parameters);

    parameters = launchParameters(null, "PLAINTEXT");
    parameters.put("oauth_signature", "&");
    assertRejected(parameters);
  }

  /** Only HMAC-SHA1 is accepted, even if the PLAINTEXT signature of a known consumer is correct. */
  @Test
  public void testKnownConsumerWithPlaintextSignature() throws Exception {
    Map<String, String> parameters = launchParameters(CONSUMER_KEY, "PLAINTEXT");
    parameters.put("oauth_signature", CONSUMER_SECRET + "&");
    assertRejected(parameters);
  }

  @Test
  public void testMissingSignatureMethod() throws Exception {
    Map<String, String> parameters = launchParameters(CONSUMER_KEY, null);
    parameters.put("oauth_signature", hmacSha1Signature(parameters, CONSUMER_SECRET));
    assertRejected(parameters);
  }

  @Test
  public void testNonLtiRequestIsPassedOn() throws Exception {
    HttpServletRequest request = request(new HashMap<>());
    HttpServletResponse response = EasyMock.createStrictMock(HttpServletResponse.class);
    FilterChain chain = EasyMock.createStrictMock(FilterChain.class);
    chain.doFilter(request, response);
    EasyMock.expectLastCall().once();
    EasyMock.replay(response, chain, authenticationHandler);

    filter.doFilter(request, response, chain);

    EasyMock.verify(response, chain, authenticationHandler);
    Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
  }

  private void assertAccepted(Map<String, String> parameters) throws Exception {
    HttpServletRequest request = request(parameters);
    HttpServletResponse response = EasyMock.createStrictMock(HttpServletResponse.class);
    FilterChain chain = EasyMock.createStrictMock(FilterChain.class);
    chain.doFilter(request, response);
    EasyMock.expectLastCall().once();
    EasyMock.expect(authenticationHandler.createAuthentication(request)).andReturn(authentication).once();
    EasyMock.replay(response, chain, authenticationHandler);

    filter.doFilter(request, response, chain);

    EasyMock.verify(response, chain, authenticationHandler);
    Assertions.assertSame(authentication, SecurityContextHolder.getContext().getAuthentication());
  }

  /** Expect a 403, no authentication and the filter chain not being continued. */
  private void assertRejected(Map<String, String> parameters) throws Exception {
    HttpServletRequest request = request(parameters);
    HttpServletResponse response = EasyMock.createStrictMock(HttpServletResponse.class);
    response.sendError(EasyMock.eq(HttpServletResponse.SC_FORBIDDEN), EasyMock.anyString());
    EasyMock.expectLastCall().once();
    FilterChain chain = EasyMock.createStrictMock(FilterChain.class);
    EasyMock.reset(authenticationHandler);
    EasyMock.replay(response, chain, authenticationHandler);

    filter.doFilter(request, response, chain);

    EasyMock.verify(response, chain, authenticationHandler);
    Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
  }

  private static Map<String, String> launchParameters(String consumerKey, String signatureMethod) {
    Map<String, String> parameters = new HashMap<>();
    parameters.put("lti_message_type", "basic-lti-launch-request");
    parameters.put("lti_version", "LTI-1p0");
    parameters.put("resource_link_id", "1");
    parameters.put("user_id", "victim-teacher");
    parameters.put("roles", "Instructor");
    parameters.put("context_id", "COURSE-PHYS101");
    parameters.put("tool_consumer_instance_guid", "lab-guid");
    parameters.put("oauth_timestamp", Long.toString(System.currentTimeMillis() / 1000));
    parameters.put("oauth_nonce", UUID.randomUUID().toString());
    parameters.put("oauth_version", "1.0");
    if (consumerKey != null) {
      parameters.put("oauth_consumer_key", consumerKey);
    }
    if (signatureMethod != null) {
      parameters.put("oauth_signature_method", signatureMethod);
    }
    return parameters;
  }

  /** Calculate the OAuth 1.0a HMAC-SHA1 signature (RFC 5849) without relying on the library under test. */
  private static String hmacSha1Signature(Map<String, String> parameters, String consumerSecret) throws Exception {
    String normalizedParameters = new TreeMap<>(parameters).entrySet().stream()
            .map(e -> percentEncode(e.getKey()) + "=" + percentEncode(e.getValue()))
            .collect(Collectors.joining("&"));
    String baseString = "POST&" + percentEncode(LAUNCH_URL) + "&" + percentEncode(normalizedParameters);
    String key = percentEncode(consumerSecret) + "&";
    Mac mac = Mac.getInstance("HmacSHA1");
    mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
    return Base64.getEncoder().encodeToString(mac.doFinal(baseString.getBytes(StandardCharsets.UTF_8)));
  }

  private static String percentEncode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8)
            .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
  }

  private static HttpServletRequest request(Map<String, String> parameters) {
    Map<String, String[]> parameterMap = parameters.entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, e -> new String[] { e.getValue() }));
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getMethod()).andReturn("POST").anyTimes();
    EasyMock.expect(request.getRequestURL()).andAnswer(() -> new StringBuffer(LAUNCH_URL)).anyTimes();
    EasyMock.expect(request.getRequestURI()).andReturn("/lti").anyTimes();
    EasyMock.expect(request.getParameterMap()).andReturn(parameterMap).anyTimes();
    EasyMock.expect(request.getParameter(EasyMock.anyString()))
            .andAnswer(() -> parameters.get((String) EasyMock.getCurrentArguments()[0])).anyTimes();
    EasyMock.replay(request);
    return request;
  }
}
