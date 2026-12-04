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

package org.opencastproject.userdirectory.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.Role;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

public class UserDirectoryUtilsTest {

  private static final String ORG_ADMIN_ROLE = "ROLE_TENANT1_ADMIN";

  private final JaxbOrganization org = new JaxbOrganization("tenant1", "Tenant 1", null, ORG_ADMIN_ROLE,
      "ROLE_ANONYMOUS", null);

  @Test
  public void testNoUser() {
    assertFalse(isAuthorized(null, "ROLE_USER"));
  }

  @Test
  public void testRegularRoles() {
    assertTrue(isAuthorized(user("ROLE_USER"), "ROLE_USER", "ROLE_STUDENT"));
    assertTrue(isAuthorized(user("ROLE_USER")));
  }

  @Test
  public void testGlobalAdminMayHandleAllRoles() {
    User admin = user(SecurityConstants.GLOBAL_ADMIN_ROLE);
    assertTrue(isAuthorized(admin, SecurityConstants.GLOBAL_ADMIN_ROLE));
    assertTrue(isAuthorized(admin, SecurityConstants.GLOBAL_SUDO_ROLE));
    assertTrue(isAuthorized(admin, ORG_ADMIN_ROLE));
    assertTrue(isAuthorized(admin, ORG_ADMIN_ROLE, SecurityConstants.GLOBAL_ADMIN_ROLE,
        SecurityConstants.GLOBAL_SUDO_ROLE, "ROLE_USER"));
  }

  @Test
  public void testNonAdminMayNotHandleSystemRoles() {
    User user = user("ROLE_USER", "ROLE_UI_USERS_EDIT", "ROLE_UI_GROUPS_EDIT");
    for (String systemRole : SecurityConstants.GLOBAL_SYSTEM_ROLES) {
      assertFalse(isAuthorized(user, systemRole), systemRole);
      assertFalse(isAuthorized(user, "ROLE_USER", systemRole), systemRole);
      assertFalse(isAuthorized(user, systemRole, "ROLE_USER"), systemRole);
    }
  }

  @Test
  public void testSudoUserMayNotHandleSystemRoles() {
    User sudo = user(SecurityConstants.GLOBAL_SUDO_ROLE);
    assertFalse(isAuthorized(sudo, SecurityConstants.GLOBAL_SUDO_ROLE));
    assertFalse(isAuthorized(sudo, SecurityConstants.GLOBAL_ADMIN_ROLE));
  }

  @Test
  public void testNonAdminMayNotHandleOrgAdminRole() {
    assertFalse(isAuthorized(user("ROLE_USER"), ORG_ADMIN_ROLE));
  }

  @Test
  public void testOrgAdminMayHandleOrgAdminRole() {
    assertTrue(isAuthorized(user(ORG_ADMIN_ROLE), ORG_ADMIN_ROLE, "ROLE_USER"));
  }

  @Test
  public void testOrgAdminMayNotHandleSystemRolesRegardlessOfOrder() {
    User orgAdmin = user(ORG_ADMIN_ROLE);
    for (String systemRole : SecurityConstants.GLOBAL_SYSTEM_ROLES) {
      assertFalse(isAuthorized(orgAdmin, systemRole), systemRole);
      assertFalse(isAuthorized(orgAdmin, ORG_ADMIN_ROLE, systemRole), systemRole);
      assertFalse(isAuthorized(orgAdmin, systemRole, ORG_ADMIN_ROLE), systemRole);
    }
  }

  private User user(String... roles) {
    JaxbRole[] jaxbRoles = Arrays.stream(roles).map(r -> new JaxbRole(r, org)).toArray(JaxbRole[]::new);
    return new JaxbUser("user", "test", org, jaxbRoles);
  }

  /** Check the given roles in exactly the given order. */
  private boolean isAuthorized(User currentUser, String... roles) {
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getUser()).andReturn(currentUser).anyTimes();
    EasyMock.replay(securityService);

    Set<Role> roleSet = new LinkedHashSet<>();
    for (String role : roles) {
      roleSet.add(new JaxbRole(role, org));
    }
    return UserDirectoryUtils.isCurrentUserAuthorizedHandleRoles(securityService, roleSet);
  }
}
