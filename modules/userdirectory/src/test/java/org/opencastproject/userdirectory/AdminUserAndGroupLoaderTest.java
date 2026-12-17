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

package org.opencastproject.userdirectory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.impl.jpa.JpaOrganization;
import org.opencastproject.security.impl.jpa.JpaRole;
import org.opencastproject.security.impl.jpa.JpaUser;
import org.opencastproject.security.util.SecurityUtil;
import org.opencastproject.systems.OpencastConstants;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.component.ComponentContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AdminUserAndGroupLoaderTest {

  private static final String ADMIN = "global-admin";

  private JpaOrganization org;
  private JpaUserAndRoleProvider userProvider;
  private OrganizationDirectoryService orgDirectory;
  private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

  @BeforeEach
  public void setUp() throws Exception {
    org = new JpaOrganization("org1", "org1", "localhost", 80, "ROLE_ORG1_ADMIN", "ROLE_ANONYMOUS", null);

    // The loader runs as system user, which may handle any role
    Set<JpaRole> roles = new HashSet<>();
    for (String role : SecurityConstants.GLOBAL_SYSTEM_ROLES) {
      roles.add(new JpaRole(role, org));
    }
    User systemUser = new JpaUser("system", null, org, "system", true, roles);
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();
    EasyMock.expect(securityService.getUser()).andReturn(systemUser).anyTimes();
    EasyMock.replay(securityService);

    userProvider = new JpaUserAndRoleProvider();
    userProvider.setSecurityService(securityService);
    userProvider.setEntityManagerFactory(newEntityManagerFactory(JpaUserAndRoleProvider.PERSISTENCE_UNIT));
    userProvider.setDBSessionFactory(getDbSessionFactory());
    JpaGroupRoleProvider groupProvider = EasyMock.createNiceMock(JpaGroupRoleProvider.class);
    EasyMock.replay(groupProvider);
    userProvider.setGroupRoleProvider(groupProvider);
    userProvider.activate(null);

    orgDirectory = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    EasyMock.expect(orgDirectory.getOrganizations()).andReturn(List.of(org)).anyTimes();
    EasyMock.expect(orgDirectory.getOrganization(org.getId())).andReturn(org).anyTimes();
    EasyMock.replay(orgDirectory);
  }

  /** Simulates a start of Opencast with the given admin configuration */
  private void startLoader(String password, String roles) throws Exception {
    BundleContext bundleContext = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.expect(bundleContext.getProperty(SecurityConstants.GLOBAL_ADMIN_USER_PROPERTY)).andReturn(ADMIN)
        .anyTimes();
    EasyMock.expect(bundleContext.getProperty(AdminUserAndGroupLoader.OPT_ADMIN_PASSWORD)).andReturn(password)
        .anyTimes();
    EasyMock.expect(bundleContext.getProperty(AdminUserAndGroupLoader.OPT_ADMIN_ROLES)).andReturn(roles).anyTimes();
    EasyMock.expect(bundleContext.getProperty(OpencastConstants.ADMIN_EMAIL_PROPERTY)).andReturn("admin@example.com")
        .anyTimes();
    EasyMock.expect(bundleContext.getProperty(SecurityUtil.PROPERTY_KEY_SYS_USER)).andReturn("system").anyTimes();
    ComponentContext cc = EasyMock.createNiceMock(ComponentContext.class);
    EasyMock.expect(cc.getBundleContext()).andReturn(bundleContext).anyTimes();
    EasyMock.replay(bundleContext, cc);

    JpaGroupRoleProvider groupProvider = EasyMock.createNiceMock(JpaGroupRoleProvider.class);
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.replay(groupProvider, securityService);

    AdminUserAndGroupLoader loader = new AdminUserAndGroupLoader();
    loader.setUserAndRoleProvider(userProvider);
    loader.setGroupRoleProvider(groupProvider);
    loader.setOrganizationDirectoryService(orgDirectory);
    loader.setSecurityService(securityService);
    loader.activate(cc);
  }

  private User loadAdmin() {
    return userProvider.loadUser(ADMIN, org.getId());
  }

  @Test
  public void testAdminStaysUnmanageableAfterRestart() throws Exception {
    startLoader("pass1", "ROLE_ADMIN,ROLE_OAUTH_USER");
    User admin = loadAdmin();
    assertNotNull(admin);
    assertFalse(admin.isManageable());
    String storedPassword = admin.getPassword();

    // Restart with unchanged configuration: the user must neither become manageable nor be written again
    startLoader("pass1", "ROLE_ADMIN,ROLE_OAUTH_USER");
    admin = loadAdmin();
    assertFalse(admin.isManageable());
    assertEquals(storedPassword, admin.getPassword());
  }

  @Test
  public void testAdminIsUpdatedIfConfigurationChanges() throws Exception {
    startLoader("pass1", "ROLE_ADMIN");
    String storedPassword = loadAdmin().getPassword();

    startLoader("pass2", "ROLE_ADMIN,ROLE_OAUTH_USER");
    User admin = loadAdmin();
    assertNotEquals(storedPassword, admin.getPassword());
    assertTrue(passwordEncoder.matches("pass2", admin.getPassword()));
    assertEquals(2, admin.getRoles().size());
    assertFalse(admin.isManageable());
  }

  @Test
  public void testManageableAdminBecomesUnmanageable() throws Exception {
    // The administrator as stored by older versions of Opencast after a restart
    userProvider.addUser(new JpaUser(ADMIN, "pass1", org, "Administrator", "admin@example.com",
        userProvider.getName(), true, Set.of(new JpaRole("ROLE_ADMIN", org))));

    startLoader("pass1", "ROLE_ADMIN");
    assertFalse(loadAdmin().isManageable());
  }
}
