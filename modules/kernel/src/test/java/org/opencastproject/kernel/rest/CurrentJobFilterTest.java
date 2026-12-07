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

package org.opencastproject.kernel.rest;

import org.opencastproject.job.api.Job;
import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.util.SecurityUtil;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.NotFoundException;

import org.easymock.Capture;
import org.easymock.CaptureType;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import javax.servlet.FilterChain;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Tests the {@link CurrentJobFilter}
 */
public class CurrentJobFilterTest {

  private static final long JOB_ID = 42L;

  private final JaxbOrganization organization = new DefaultOrganization();

  private CurrentJobFilter filter;
  private ServiceRegistry serviceRegistry;
  private HttpServletResponse response;
  private FilterChain chain;
  private Job job;

  /** All jobs handed to {@link ServiceRegistry#setCurrentJob(Job)}, in order */
  private Capture<Job> currentJobs;

  @BeforeEach
  public void setUp() throws Exception {
    job = EasyMock.createNiceMock(Job.class);
    EasyMock.expect(job.getId()).andReturn(JOB_ID).anyTimes();
    EasyMock.replay(job);

    currentJobs = Capture.newInstance(CaptureType.ALL);
    serviceRegistry = EasyMock.createMock(ServiceRegistry.class);
    EasyMock.expect(serviceRegistry.getJob(JOB_ID)).andReturn(job).anyTimes();
    EasyMock.expect(serviceRegistry.getJob(EasyMock.anyLong())).andThrow(new NotFoundException()).anyTimes();
    serviceRegistry.setCurrentJob(EasyMock.capture(currentJobs));
    EasyMock.expectLastCall().anyTimes();
    EasyMock.replay(serviceRegistry);

    // A strict mock without expectations: any error response fails the test
    response = EasyMock.createStrictMock(HttpServletResponse.class);
    chain = EasyMock.createMock(FilterChain.class);
    chain.doFilter(EasyMock.anyObject(), EasyMock.anyObject());
    EasyMock.expectLastCall().once();
    EasyMock.replay(response, chain);

    filter = new CurrentJobFilter();
    filter.setServiceRegistry(serviceRegistry);
  }

  private void runFilter(User user, String header) throws Exception {
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getUser()).andReturn(user).anyTimes();
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    HttpServletRequest request = EasyMock.createNiceMock(HttpServletRequest.class);
    EasyMock.expect(request.getHeader(CurrentJobFilter.CURRENT_JOB_HEADER)).andReturn(header).anyTimes();
    EasyMock.replay(securityService, request);

    filter.setSecurityService(securityService);
    filter.doFilter(request, response, chain);

    // The request was passed on, and no error response was sent
    EasyMock.verify(chain, response);
  }

  private User user(String name, String role) {
    return new JaxbUser(name, "test", organization, new JaxbRole(role, organization));
  }

  /** Asserts that the given job was set during the request and that the current job was reset afterwards. */
  private void assertJobSet(Job expected) {
    List<Job> values = currentJobs.getValues();
    Assertions.assertEquals(2, values.size());
    Assertions.assertSame(expected, values.get(0));
    Assertions.assertNull(values.get(1));
  }

  /** Asserts that no job was set during the request and that the current job was reset afterwards. */
  private void assertNoJobSet() {
    List<Job> values = currentJobs.getValues();
    Assertions.assertEquals(1, values.size());
    Assertions.assertNull(values.get(0));
  }

  @Test
  public void testGlobalAdminSetsCurrentJob() throws Exception {
    runFilter(user("admin", SecurityConstants.GLOBAL_ADMIN_ROLE), Long.toString(JOB_ID));
    assertJobSet(job);
  }

  @Test
  public void testSystemUserSetsCurrentJob() throws Exception {
    runFilter(SecurityUtil.createSystemUser("opencast_system_account", organization), Long.toString(JOB_ID));
    assertJobSet(job);
  }

  @Test
  public void testUserWithoutAdminRoleIsIgnored() throws Exception {
    runFilter(user("studio", "ROLE_STUDIO"), Long.toString(JOB_ID));
    assertNoJobSet();
  }

  @Test
  public void testAnonymousIsIgnored() throws Exception {
    runFilter(SecurityUtil.createAnonymousUser(organization), Long.toString(JOB_ID));
    assertNoJobSet();
  }

  @Test
  public void testMissingSecurityContextIsIgnored() throws Exception {
    runFilter(null, Long.toString(JOB_ID));
    assertNoJobSet();
  }

  @Test
  public void testNoHeader() throws Exception {
    runFilter(user("admin", SecurityConstants.GLOBAL_ADMIN_ROLE), null);
    assertNoJobSet();
  }

  @Test
  public void testInvalidHeaderIsIgnored() throws Exception {
    runFilter(user("admin", SecurityConstants.GLOBAL_ADMIN_ROLE), "notanumber");
    assertNoJobSet();
  }

  @Test
  public void testUnknownJobIsIgnored() throws Exception {
    runFilter(user("admin", SecurityConstants.GLOBAL_ADMIN_ROLE), "4711");
    assertNoJobSet();
  }

}
