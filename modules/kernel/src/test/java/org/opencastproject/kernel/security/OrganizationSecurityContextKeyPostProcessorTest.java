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

import static org.easymock.EasyMock.anyBoolean;
import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.expect;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericXmlApplicationContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

public class OrganizationSecurityContextKeyPostProcessorTest {

  private static final String ORG = "org1";
  private static final String OTHER_ORG = "org2";

  private GenericXmlApplicationContext context;
  private OrganizationSecurityContextKeyPostProcessor postProcessor;

  @BeforeEach
  public void setUp() {
    context = new GenericXmlApplicationContext();
    postProcessor = OrganizationSecurityContextKeyPostProcessor.register(context, ORG);
    context.load("classpath:security/session-binding-test.xml");
    context.refresh();
  }

  @AfterEach
  public void tearDown() {
    context.close();
  }

  /** Loads the security context from a session holding the given attributes */
  private SecurityContext loadContext(HttpSessionSecurityContextRepository repository, Map<String, Object> attributes) {
    HttpSession session = EasyMock.createNiceMock(HttpSession.class);
    expect(session.getAttribute(anyString()))
        .andAnswer(() -> attributes.get((String) EasyMock.getCurrentArguments()[0])).anyTimes();
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    expect(request.getSession(anyBoolean())).andReturn(session).anyTimes();
    expect(request.getSession()).andReturn(session).anyTimes();
    HttpServletResponse response = EasyMock.createNiceMock(HttpServletResponse.class);
    EasyMock.replay(session, request, response);
    return repository.loadContext(new HttpRequestResponseHolder(request, response));
  }

  private static SecurityContext authenticatedContext() {
    SecurityContext securityContext = new SecurityContextImpl();
    securityContext.setAuthentication(new UsernamePasswordAuthenticationToken("user", null,
        Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER"))));
    return securityContext;
  }

  private Map<String, HttpSessionSecurityContextRepository> repositories() {
    Map<String, HttpSessionSecurityContextRepository> repositories = context
        .getBeansOfType(HttpSessionSecurityContextRepository.class);
    assertFalse(repositories.isEmpty(), "Security namespace created no session security context repository bean");
    return repositories;
  }

  @Test
  public void testNamespaceRepositoriesAreBound() {
    assertEquals(repositories().size(), postProcessor.getScopedRepositories());
    assertTrue(postProcessor.getUnsupportedRepositories().isEmpty());
  }

  @Test
  public void testContextOfOwnOrganizationIsLoaded() {
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(OrganizationSecurityContextKeyPostProcessor.securityContextKey(ORG), authenticatedContext());
    for (HttpSessionSecurityContextRepository repository : repositories().values()) {
      assertNotNull(loadContext(repository, attributes).getAuthentication());
    }
  }

  @Test
  public void testContextOfOtherOrganizationIsIgnored() {
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(OrganizationSecurityContextKeyPostProcessor.securityContextKey(OTHER_ORG), authenticatedContext());
    for (HttpSessionSecurityContextRepository repository : repositories().values()) {
      assertNull(loadContext(repository, attributes).getAuthentication());
    }
  }

  @Test
  public void testUnboundContextIsIgnored() {
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, authenticatedContext());
    for (HttpSessionSecurityContextRepository repository : repositories().values()) {
      assertNull(loadContext(repository, attributes).getAuthentication());
    }
  }

  @Test
  public void testUnsupportedRepositoriesAreReported() {
    OrganizationSecurityContextKeyPostProcessor processor = new OrganizationSecurityContextKeyPostProcessor(ORG);
    processor.postProcessBeforeInitialization(new NullSecurityContextRepository(), "null");
    assertTrue(processor.getUnsupportedRepositories().isEmpty());

    SecurityContextRepository custom = EasyMock.createNiceMock(SecurityContextRepository.class);
    processor.postProcessBeforeInitialization(custom, "custom");
    assertEquals(1, processor.getUnsupportedRepositories().size());
    assertEquals(0, processor.getScopedRepositories());
  }

  @Test
  public void testEmptyOrganizationIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> new OrganizationSecurityContextKeyPostProcessor(""));
  }

}
