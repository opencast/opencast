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

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Binds the security context stored in the HTTP session to the organization whose security configuration created it.
 *
 * <p>
 * The organization of a request is derived from the request URL, while the HTTP session is shared between all
 * organizations served by an Opencast instance. Spring Security stores the authentication of a session under a fixed
 * session attribute. Without further measures, a session authenticated for one organization would therefore be
 * accepted by every other organization, together with the roles granted in the original organization.
 *
 * <p>
 * This post processor gives every {@link HttpSessionSecurityContextRepository} of an organization's Spring Security
 * configuration an organization-specific session attribute name. A session authenticated for one organization then
 * carries no security context for any other organization and is treated as anonymous there.
 *
 * <p>
 * Security context repositories of unknown types cannot be scoped. They are recorded so that the security configuration
 * can be rejected instead of silently being shared across organizations.
 */
public final class OrganizationSecurityContextKeyPostProcessor implements BeanPostProcessor {

  /** The organization identifier */
  private final String orgId;

  /** Number of repositories which have been bound to the organization */
  private int scopedRepositories = 0;

  /** Descriptions of security context repositories which could not be bound to the organization */
  private final List<String> unsupportedRepositories = new ArrayList<>();

  /**
   * Creates a post processor binding session security contexts to the given organization.
   *
   * @param orgId
   *          the organization identifier
   */
  public OrganizationSecurityContextKeyPostProcessor(String orgId) {
    if (orgId == null || orgId.isEmpty()) {
      throw new IllegalArgumentException("Organization identifier must not be empty");
    }
    this.orgId = orgId;
  }

  /**
   * Registers a new post processor for the given organization with an application context. This must happen before the
   * application context is refreshed.
   *
   * @param context
   *          the organization's Spring Security application context
   * @param orgId
   *          the organization identifier
   * @return the registered post processor
   */
  public static OrganizationSecurityContextKeyPostProcessor register(AbstractApplicationContext context,
          String orgId) {
    OrganizationSecurityContextKeyPostProcessor postProcessor = new OrganizationSecurityContextKeyPostProcessor(orgId);
    context.addBeanFactoryPostProcessor(beanFactory -> beanFactory.addBeanPostProcessor(postProcessor));
    return postProcessor;
  }

  /**
   * Returns the name of the session attribute holding the security context of the given organization.
   *
   * @param orgId
   *          the organization identifier
   * @return the session attribute name
   */
  public static String securityContextKey(String orgId) {
    return HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY + "_" + orgId;
  }

  @Override
  public Object postProcessBeforeInitialization(Object bean, String beanName) {
    if (bean instanceof HttpSessionSecurityContextRepository) {
      ((HttpSessionSecurityContextRepository) bean).setSpringSecurityContextKey(securityContextKey(orgId));
      scopedRepositories++;
    } else if (bean instanceof SecurityContextRepository && !(bean instanceof NullSecurityContextRepository)) {
      unsupportedRepositories.add(beanName + " (" + bean.getClass().getName() + ")");
    }
    return bean;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String beanName) {
    return bean;
  }

  /**
   * @return the number of security context repositories bound to the organization
   */
  public int getScopedRepositories() {
    return scopedRepositories;
  }

  /**
   * @return descriptions of security context repositories which could not be bound to the organization
   */
  public List<String> getUnsupportedRepositories() {
    return Collections.unmodifiableList(unsupportedRepositories);
  }

}
