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
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.NotFoundException;

import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ServiceScope;
import org.osgi.service.component.propertytypes.ServiceRanking;
import org.osgi.service.http.whiteboard.propertytypes.HttpWhiteboardContextSelect;
import org.osgi.service.http.whiteboard.propertytypes.HttpWhiteboardFilterName;
import org.osgi.service.http.whiteboard.propertytypes.HttpWhiteboardFilterPattern;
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
 * Inspects request current job header and sets the current job for the request.
 * <p>
 * The header is meant for requests Opencast sends to itself, e.g. between the nodes of a cluster. Those requests are
 * authenticated as the system user. The header is therefore honored only if the request has the global admin role
 * and is ignored otherwise.
 */
@Component(
    service = Filter.class,
    scope = ServiceScope.PROTOTYPE,
    property = {
        "service.description=Current Job Filter",
    }
)
@ServiceRanking(9)
@HttpWhiteboardFilterName("CurrentJobFilter")
@HttpWhiteboardFilterPattern("/*")
@HttpWhiteboardContextSelect("(osgi.http.whiteboard.context.name=opencast)")
public class CurrentJobFilter implements Filter {

  public static final String CURRENT_JOB_HEADER = "X-Opencast-Matterhorn-Current-Job-Id";

  /** The logger */
  private static final Logger logger = LoggerFactory.getLogger(CurrentJobFilter.class);

  /** The service registry */
  private ServiceRegistry serviceRegistry = null;

  /** The security service */
  private SecurityService securityService = null;

  /**
   * Sets the service registry.
   *
   * @param serviceRegistry
   *          the serviceRegistry to set
   */
  @Reference
  public void setServiceRegistry(ServiceRegistry serviceRegistry) {
    this.serviceRegistry = serviceRegistry;
  }

  /**
   * Sets the security service.
   *
   * @param securityService
   *          the securityService to set
   */
  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  /**
   * {@inheritDoc}
   *
   * @see javax.servlet.Filter#init(javax.servlet.FilterConfig)
   */
  @Override
  public void init(FilterConfig filterConfig) throws ServletException {
  }

  /**
   * {@inheritDoc}
   *
   * @see javax.servlet.Filter#doFilter(javax.servlet.ServletRequest, javax.servlet.ServletResponse,
   *      javax.servlet.FilterChain)
   */
  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException,
          ServletException {
    HttpServletRequest httpRequest = (HttpServletRequest) request;
    HttpServletResponse httpResponse = (HttpServletResponse) response;
    try {
      setCurrentJob(httpRequest, httpResponse);
      chain.doFilter(httpRequest, httpResponse);
    } finally {
      serviceRegistry.setCurrentJob(null);
    }
  }

  /**
   * Sets the current job on the new thread if the request is allowed to do so.
   *
   * @param httpRequest
   *          the HTTP request
   * @param httpResponse
   *          the HTTP response
   * @throws IOException
   *           if the error response was not able to be sent
   */
  private void setCurrentJob(HttpServletRequest httpRequest, HttpServletResponse httpResponse) throws IOException {
    String currentJobId = httpRequest.getHeader(CURRENT_JOB_HEADER);
    if (StringUtils.isBlank(currentJobId)) {
      return;
    }
    if (!isAllowedToSetCurrentJob()) {
      logger.debug("Ignoring current job header of a request without the global admin role");
      return;
    }
    try {
      Job currentJob = serviceRegistry.getJob(Long.parseLong(currentJobId.trim()));
      serviceRegistry.setCurrentJob(currentJob);
    } catch (NumberFormatException e) {
      logger.debug("Ignoring invalid current job header");
    } catch (NotFoundException e) {
      logger.debug("Unable to set non-existing current job {}", currentJobId, e);
    } catch (Exception e) {
      logger.error("Unable to set the current job {}", currentJobId, e);
      httpResponse.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
              "Was not able to set the current job id {} to the service registry" + currentJobId);
    }
  }

  /**
   * Checks if the current request may set the current job. Only requests with the global admin role are allowed to,
   * which includes the system user Opencast uses for its internal requests.
   *
   * @return <code>true</code> if the user of the request has the global admin role
   */
  private boolean isAllowedToSetCurrentJob() {
    try {
      User user = securityService.getUser();
      return user != null && user.hasRole(SecurityConstants.GLOBAL_ADMIN_ROLE);
    } catch (IllegalStateException e) {
      // No security context available for this request
      return false;
    }
  }

  /**
   * {@inheritDoc}
   *
   * @see javax.servlet.Filter#destroy()
   */
  @Override
  public void destroy() {
  }

}
