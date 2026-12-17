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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.opencastproject.security.api.Role;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.security.api.User;
import org.opencastproject.security.impl.jpa.JpaOrganization;
import org.opencastproject.security.impl.jpa.JpaRole;
import org.opencastproject.security.impl.jpa.JpaUser;
import org.opencastproject.util.NotFoundException;

import org.apache.commons.collections4.IteratorUtils;
import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class JpaUserProviderTest {

  private JpaUserAndRoleProvider provider = null;
  private JpaOrganization org1 = null;
  private JpaOrganization org2 = null;
  private BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

  @BeforeEach
  public void setUp() throws Exception {
    org1 = new JpaOrganization("org1", "org1", "localhost", 80, "admin", "anon", null);
    org2 = new JpaOrganization("org2", "org2", "127.0.0.1", 80, "admin", "anon", null);

    SecurityService securityService = mockSecurityServiceWithUser(
            createUserWithRoles(org1, "admin", SecurityConstants.GLOBAL_SYSTEM_ROLES));

    JpaGroupRoleProvider groupRoleProvider = EasyMock.createNiceMock(JpaGroupRoleProvider.class);

    provider = new JpaUserAndRoleProvider();
    provider.setSecurityService(securityService);
    provider.setEntityManagerFactory(newEntityManagerFactory(JpaUserAndRoleProvider.PERSISTENCE_UNIT));
    provider.setDBSessionFactory(getDbSessionFactory());
    provider.setGroupRoleProvider(groupRoleProvider);
    provider.activate(null);
  }

  @Test
  public void testAddAndGetUser() throws Exception {
    JpaUser user = createUserWithRoles(org1, "user1", "ROLE_ASTRO_101_SPRING_2011_STUDENT");
    provider.addUser(user);

    User loadUser = provider.loadUser("user1");
    assertNotNull(loadUser);

    assertEquals(user.getUsername(), loadUser.getUsername());
    assertTrue(passwordEncoder.matches(user.getPassword(), loadUser.getPassword()));
    assertEquals(user.getOrganization(), loadUser.getOrganization());
    assertEquals(user.getRoles(), loadUser.getRoles());

    assertNull(provider.loadUser("does not exist"), "Loading 'does not exist' should return null");
    assertNull(provider.loadUser("user1", org2.getId()), "Loading 'does not exist' should return null");

    loadUser = provider.loadUser("user1", org1.getId());
    assertNotNull(loadUser);

    assertEquals(user.getUsername(), loadUser.getUsername());
    assertTrue(passwordEncoder.matches(user.getPassword(), loadUser.getPassword()));
    assertEquals(user.getOrganization(), loadUser.getOrganization());
    assertEquals(user.getRoles(), loadUser.getRoles());
  }

  @Test
  public void testAddUserWithGlobalAdminRole() throws Exception {
    JpaUser adminUser = createUserWithRoles(org1, "admin1", SecurityConstants.GLOBAL_ADMIN_ROLE);
    provider.addUser(adminUser);
    User loadedUser = provider.loadUser(adminUser.getUsername());
    assertNotNull(loadedUser, "The currently added user isn't loaded as expected");
    assertEquals(adminUser.getUsername(), loadedUser.getUsername());
    assertEquals(adminUser.getRoles(), loadedUser.getRoles());
  }

  @Test
  public void testAddUserWithOrgAdminRoleAsGlobalAdmin() throws Exception {
    JpaUser newUser = createUserWithRoles(org1, "org_admin2", org1.getAdminRole());
    provider.addUser(newUser);
    User loadedUser = provider.loadUser(newUser.getUsername());
    assertNotNull(loadedUser, "The currently added user isn't loaded as expected");
    assertEquals(newUser.getUsername(), loadedUser.getUsername());
    assertEquals(newUser.getRoles(), loadedUser.getRoles());
  }

  @Test
  public void testAddUserWithOrgAdminRoleAsOrgAdmin() throws Exception {
    provider.setSecurityService(mockSecurityServiceWithUser(
            createUserWithRoles(org1, "org_admin", org1.getAdminRole())));
    JpaUser newUser = createUserWithRoles(org1, "org_admin2", org1.getAdminRole());
    provider.addUser(newUser);
    User loadedUser = provider.loadUser(newUser.getUsername());
    assertNotNull(loadedUser, "The currently added user isn't loaded as expected");
    assertEquals(newUser.getUsername(), loadedUser.getUsername());
    assertEquals(newUser.getRoles(), loadedUser.getRoles());
  }

  @Test
  public void testAddUserWithGlobalAdminRoleNotAllowedAsNonAdminUser() throws Exception {
    assertThrows(UnauthorizedException.class, () -> {
      provider.setSecurityService(mockSecurityServiceWithUser(
          createUserWithRoles(org1, "user1", "ROLE_USER")));
      JpaUser newUser = createUserWithRoles(org1, "admin2", SecurityConstants.GLOBAL_ADMIN_ROLE);
      provider.addUser(newUser);
      fail("The current user shouldn't able to create an global admin user.");
    });
  }

  @Test
  public void testAddUserWithGlobalAdminRoleNotAllowedAsOrgAdmin() throws Exception {
    assertThrows(UnauthorizedException.class, () -> {
      provider.setSecurityService(mockSecurityServiceWithUser(
          createUserWithRoles(org1, "org1_admin", org1.getAdminRole())));
      JpaUser newUser = createUserWithRoles(org1, "admin2", SecurityConstants.GLOBAL_ADMIN_ROLE);
      provider.addUser(newUser);
      fail("The current user shouldn't able to create an global admin user.");
    });
  }

  @Test
  public void testAddUserWithOrgAdminRoleNotAllowedAsNonAdminUser() throws Exception {
    assertThrows(UnauthorizedException.class, () -> {
      provider.setSecurityService(mockSecurityServiceWithUser(
          createUserWithRoles(org1, "user1", "ROLE_USER")));
      JpaUser newUser = createUserWithRoles(org1, "org_admin2", org1.getAdminRole());
      provider.addUser(newUser);
      fail("The current user shouldn't able to create an global admin user.");
    });
  }

  @Test
  public void testAddUserWithSudoRoleAsGlobalAdmin() throws Exception {
    JpaUser newUser = createUserWithRoles(org1, "sudo1", SecurityConstants.GLOBAL_SUDO_ROLE);
    provider.addUser(newUser);
    User loadedUser = provider.loadUser(newUser.getUsername());
    assertNotNull(loadedUser, "The currently added user isn't loaded as expected");
    assertEquals(newUser.getRoles(), loadedUser.getRoles());
  }

  @Test
  public void testAddUserWithSudoRoleNotAllowedAsNonAdminUser() {
    assertThrows(UnauthorizedException.class, () -> {
      provider.setSecurityService(mockSecurityServiceWithUser(
              createUserWithRoles(org1, "user1", "ROLE_USER", "ROLE_UI_USERS_EDIT")));
      JpaUser newUser = createUserWithRoles(org1, "sudo2", SecurityConstants.GLOBAL_SUDO_ROLE);
      provider.addUser(newUser);
      fail("The current user shouldn't be able to create a user with the sudo role.");
    });
  }

  @Test
  public void testAddUserWithSudoRoleNotAllowedAsOrgAdmin() {
    assertThrows(UnauthorizedException.class, () -> {
      provider.setSecurityService(mockSecurityServiceWithUser(
              createUserWithRoles(org1, "org1_admin", org1.getAdminRole())));
      JpaUser newUser = createUserWithRoles(org1, "sudo2", org1.getAdminRole(), SecurityConstants.GLOBAL_SUDO_ROLE);
      provider.addUser(newUser);
      fail("An organization admin shouldn't be able to create a user with the sudo role.");
    });
  }

  @Test
  public void testUserManagerCannotGrantItselfSudoRole() throws Exception {
    JpaUser userManager = createUserWithRoles(org1, "manager", "ROLE_USER", "ROLE_UI_USERS_EDIT");
    provider.addUser(userManager);

    provider.setSecurityService(mockSecurityServiceWithUser(userManager));
    JpaUser escalated = createUserWithRoles(org1, "manager", "ROLE_USER", "ROLE_UI_USERS_EDIT",
            SecurityConstants.GLOBAL_SUDO_ROLE);
    try {
      provider.updateUser(escalated);
      fail("A user manager shouldn't be able to grant itself the sudo role.");
    } catch (UnauthorizedException e) {
      // expected
    }

    Set<String> roles = provider.loadUser("manager").getRoles().stream()
            .map(Role::getName)
            .collect(Collectors.toSet());
    assertTrue(roles.contains("ROLE_UI_USERS_EDIT"));
    assertFalse(roles.contains(SecurityConstants.GLOBAL_SUDO_ROLE), "The sudo role must not have been persisted");
  }

  @Test
  public void testDeleteUser() throws Exception {
    JpaUser user1 = createUserWithRoles(org1, "user1", "ROLE_ASTRO_101_SPRING_2011_STUDENT");
    JpaUser user2 = createUserWithRoles(org1, "user2", "ROLE_ASTRO_101_SPRING_2011_STUDENT");
    JpaUser user3 = createUserWithRoles(org1, "user3", "ROLE_ASTRO_101_SPRING_2011_STUDENT");
    JpaUser user4 = createUserWithRoles(org1, "user4", "ROLE_ASTRO_101_SPRING_2011_STUDENT");
    provider.addUser(user1);
    provider.addUser(user2);
    provider.addUser(user3);
    provider.addUser(user4);

    User loadUser = provider.loadUser("user1");

    assertNotNull(loadUser);

    provider.deleteUser("user1", user1.getOrganization().getId());
    provider.deleteUser("user2", user1.getOrganization().getId());
    provider.deleteUser("user3", user1.getOrganization().getId());

    assertNull(provider.loadUser("user1", org1.getId()));
    assertNull(provider.loadUser("user2", org1.getId()));
    assertNull(provider.loadUser("user3", org1.getId()));
    assertNotNull(provider.loadUser("user4", org1.getId()));

    try {
      provider.deleteUser("user1", user1.getOrganization().getId());
      fail("Should throw a NotFoundException");
    } catch (NotFoundException e) {
      assertTrue(true, "User not found.");
    }
  }

  @Test
  public void testDeleteUserNotAllowedAsNonAdmin() throws Exception {
    assertThrows(UnauthorizedException.class, () -> {
      JpaUser adminUser = createUserWithRoles(org1, "admin", "ROLE_ADMIN");
      JpaUser nonAdminUser = createUserWithRoles(org1, "user1", "ROLE_USER");
      try {
        provider.addUser(adminUser);
        provider.addUser(nonAdminUser);
      } catch (UnauthorizedException ex) {
        fail("The user shuld be created");
      }

      provider.setSecurityService(mockSecurityServiceWithUser(nonAdminUser));
      provider.deleteUser(adminUser.getUsername(), org1.getId());
      fail("An non admin user may not delete an admin user");
    });
  }

  @Test
  public void testUpdateUser() throws Exception {
    Set<JpaRole> authorities = new HashSet<JpaRole>();
    authorities.add(new JpaRole("ROLE_ASTRO_101_SPRING_2011_STUDENT", org1));

    JpaUser user = new JpaUser("user1", "pass1", org1, provider.getName(), true, authorities);
    provider.addUser(user);

    User loadUser = provider.loadUser("user1");

    assertNotNull(loadUser);

    authorities.add(new JpaRole("ROLE_ASTRO_101_SPRING_2013_STUDENT", org1));
    String newPassword = "newPassword";
    JpaUser updateUser = new JpaUser(user.getUsername(), newPassword, org1, provider.getName(), true, authorities);

    User loadUpdatedUser = provider.updateUser(updateUser);
    // User loadUpdatedUser = provider.loadUser(user.getUsername());

    assertNotNull(loadUpdatedUser);
    assertEquals(user.getUsername(), loadUpdatedUser.getUsername());
    assertTrue(passwordEncoder.matches(newPassword, loadUpdatedUser.getPassword()));
    assertEquals(authorities.size(), loadUpdatedUser.getRoles().size());
    updateUser = new JpaUser("unknown", newPassword, org1, provider.getName(), true, authorities);

    try {
      provider.updateUser(updateUser);
      fail("Should throw a NotFoundException");
    } catch (NotFoundException e) {
      assertTrue(true, "User not found.");
    }

  }

  @Test
  public void testUpdateUserForbiddenForNonAdminUsers() throws Exception {
    JpaUser adminUser = createUserWithRoles(org1, "admin", SecurityConstants.GLOBAL_ADMIN_ROLE);
    JpaUser user = createUserWithRoles(org1, "user", "ROLE_USER");

    provider.addUser(adminUser);
    provider.addUser(user);
    provider.setSecurityService(mockSecurityServiceWithUser(user));

    // try to add ROLE_USER
    Set<JpaRole> updatedRoles = Set.of(
            new JpaRole("ROLE_USER", org1),
            new JpaRole(SecurityConstants.GLOBAL_ADMIN_ROLE, org1));

    try {
      provider.updateUser(new JpaUser(adminUser.getUsername(), adminUser.getPassword(), org1,
              adminUser.getName(), true, updatedRoles));
      fail("The current user may not edit an admin user");
    } catch (UnauthorizedException e) {
      // pass
    }

    // try to remove ROLE_ADMIN
    updatedRoles = Set.of(new JpaRole("ROLE_USER", org1));
    try {
      provider.updateUser(new JpaUser(adminUser.getUsername(), adminUser.getPassword(), org1,
              adminUser.getName(), true, updatedRoles));
      fail("The current user may not remove the admin role on other user");
    } catch (UnauthorizedException e) {
      // pass
    }
  }

  @Test
  public void testUpdateUserKeepsManageableFlag() throws Exception {
    provider.addUser(createUserWithRoles(org1, "user1", "ROLE_USER"));

    // The flag passed with the update must not change the stored flag
    provider.updateUser(new JpaUser("user1", "pass2", org1, provider.getName(), false,
        Set.of(new JpaRole("ROLE_USER", org1))));

    assertTrue(provider.loadUser("user1", org1.getId()).isManageable());
  }

  @Test
  public void testUpdateUserNotAllowedIfNotManageable() throws Exception {
    provider.addUser(createConfiguredUser("pass1", "ROLE_USER"));
    String storedPassword = provider.loadUser("configured", org1.getId()).getPassword();

    assertThrows(UnauthorizedException.class, () -> provider.updateUser(new JpaUser("configured", "pass2", org1,
        provider.getName(), true, Set.of(new JpaRole("ROLE_USER", org1)))));

    User loadUser = provider.loadUser("configured", org1.getId());
    assertFalse(loadUser.isManageable());
    assertEquals(storedPassword, loadUser.getPassword());
  }

  @Test
  public void testDeleteUserNotAllowedIfNotManageable() throws Exception {
    provider.addUser(createConfiguredUser("pass1", "ROLE_USER"));

    assertThrows(UnauthorizedException.class, () -> provider.deleteUser("configured", org1.getId()));
    assertNotNull(provider.loadUser("configured", org1.getId()));
  }

  @Test
  public void testUpdateConfiguredUser() throws Exception {
    provider.addUser(createConfiguredUser("pass1", "ROLE_USER"));
    String storedPassword = provider.loadUser("configured", org1.getId()).getPassword();

    // Nothing changed: the user must not be written again
    assertFalse(provider.updateConfiguredUser(createConfiguredUser("pass1", "ROLE_USER")));
    assertEquals(storedPassword, provider.loadUser("configured", org1.getId()).getPassword());

    // Changed password
    assertTrue(provider.updateConfiguredUser(createConfiguredUser("pass2", "ROLE_USER")));
    User loadUser = provider.loadUser("configured", org1.getId());
    assertTrue(passwordEncoder.matches("pass2", loadUser.getPassword()));
    assertFalse(loadUser.isManageable());

    // Changed roles
    assertTrue(provider.updateConfiguredUser(createConfiguredUser("pass2", "ROLE_USER", "ROLE_OTHER")));
    loadUser = provider.loadUser("configured", org1.getId());
    assertEquals(Set.of("ROLE_USER", "ROLE_OTHER"),
        loadUser.getRoles().stream().map(Role::getName).collect(Collectors.toSet()));
    assertFalse(loadUser.isManageable());
    assertFalse(provider.updateConfiguredUser(createConfiguredUser("pass2", "ROLE_USER", "ROLE_OTHER")));

    // Unknown user
    assertThrows(NotFoundException.class, () -> provider.updateConfiguredUser(
        new JpaUser("unknown", "pass1", org1, "Unknown", null, provider.getName(), false, new HashSet<>())));
  }

  @Test
  public void testUpdateConfiguredUserMakesManageableUserUnmanageable() throws Exception {
    // A configured user stored as manageable, e.g. by older versions of Opencast
    provider.addUser(new JpaUser("configured", "pass1", org1, "Configured", "configured@example.com",
        provider.getName(), true, Set.of(new JpaRole("ROLE_USER", org1))));

    assertTrue(provider.updateConfiguredUser(createConfiguredUser("pass1", "ROLE_USER")));
    assertFalse(provider.loadUser("configured", org1.getId()).isManageable());
  }

  @Test
  public void testRoles() throws Exception {
    JpaUser userOne = createUserWithRoles(org1, "user1", "ROLE_ONE");
    provider.addUser(userOne);

    Set<JpaRole> authoritiesTwo = new HashSet<JpaRole>();
    authoritiesTwo.add(new JpaRole("ROLE_ONE", org1));
    authoritiesTwo.add(new JpaRole("ROLE_TWO", org1));
    JpaUser userTwo = createUserWithRoles(org1, "user2", "ROLE_ONE", "ROLE_TWO");
    provider.addUser(userTwo);

    // The provider is not authoritative for these roles
    assertEquals(
        0,
        IteratorUtils.toList(provider.findRoles("%", Role.Target.ALL, 0, 0)).size(),
        "There should be no roles"
    );
  }

  @Test
  public void testUsers() throws Exception {
    Set<JpaRole> authorities = new HashSet<JpaRole>();
    authorities.add(new JpaRole("ROLE_COOL_ONE", org1));

    JpaUser userOne = createUserWithRoles(org1, "user_test_1", "ROLE_COOL_ONE");
    JpaUser userTwo = createUserWithRoles(org1, "user2", "ROLE_CCOL_ONE");
    JpaUser userThree = createUserWithRoles(org1, "user3", "ROLE_COOL_ONE");
    JpaUser userFour = createUserWithRoles(org1, "user_test_4", "ROLE_COOL_ONE");
    provider.addUser(userOne);
    provider.addUser(userTwo);
    provider.addUser(userThree);
    provider.addUser(userFour);

    assertEquals(4, IteratorUtils.toList(provider.getUsers()).size(), "There should be two roles");
  }

  @Test
  public void testDuplicateUser() {
    Set.of(new JpaRole("ROLE_COOL_ONE", org1));
    Set.of(new JpaRole("ROLE_COOL_ONE", org2));
    try {
      provider.addUser(createUserWithRoles(org1, "user1", "ROLE_COOL_ONE"));
      provider.addUser(createUserWithRoles(org1, "user2", "ROLE_COOL_ONE"));
      provider.addUser(createUserWithRoles(org2, "user1", "ROLE_COOL_ONE"));
    } catch (UnauthorizedException e) {
      fail("User should be created");
    }
    try {
      provider.addUser(createUserWithRoles(org1, "user1", "ROLE_COOL_ONE"));
      fail("Duplicate user");
    } catch (Exception ignore) {
    }
  }

  @Test
  public void testRolesForUser() {
    JpaRole astroRole = new JpaRole("ROLE_ASTRO_105_SPRING_2013_STUDENT", org1, "Astro role");

    provider.addRole(astroRole);

    JpaUser userOne = createUserWithRoles(org1, "user1", "ROLE_ONE", "ROLE_TWO");
    try {
      provider.addUser(userOne);
    } catch (UnauthorizedException e) {
      fail("User should be created");
    }

    // Provider not authoritative for these roles
    assertEquals(
        0,
        IteratorUtils.toList(provider.findRoles("%", Role.Target.ALL, 0, 0)).size(),
        "There should be zero roles"
    );

    List<String> rolesForUser = provider.getRolesForUser("user1").stream()
            .map(Role::getName)
            .sorted()
            .collect(Collectors.toList());
    assertEquals(2, rolesForUser.size(), "There should be two roles");
    assertEquals("ROLE_ONE", rolesForUser.get(0));
    assertEquals("ROLE_TWO", rolesForUser.get(1));
  }

  @Test
  public void testFindUsers() throws UnauthorizedException {
    JpaUser userOne = createUserWithRoles(org1, "user_test_1", "ROLE_COOL_ONE");
    JpaUser userTwo = createUserWithRoles(org1, "user2", "ROLE_COOL_ONE");
    JpaUser userThree = createUserWithRoles(org1, "user3", "ROLE_COOL_ONE");
    JpaUser userFour = createUserWithRoles(org1, "user_test_4", "ROLE_COOL_ONE");
    provider.addUser(userOne);
    provider.addUser(userTwo);
    provider.addUser(userThree);
    provider.addUser(userFour);

    assertEquals(2, IteratorUtils.toList(provider.findUsers("%tEsT%", 0, 0)).size());
    assertEquals(1, IteratorUtils.toList(provider.findUsers("%tEsT%", 0, 1)).size());
    User user = provider.findUsers("%tEsT%", 1, 1).next();
    assertEquals(userFour, user);
  }

  @Test
  public void testFindRoles() throws UnauthorizedException {
    JpaRole astroRole = new JpaRole("ROLE_ASTRO_105_SPRING_2013_STUDENT", org1, "Astro role");

    provider.addRole(astroRole);

    JpaUser userOne = createUserWithRoles(org1, "user1", "ROLE_COOL_ONE", "ROLE_COOL_TWO");
    provider.addUser(userOne);

    // We expect findRoles() for this provider to return an empty set,
    // as it is not authoritative for roles that it persists.
    assertEquals(0, IteratorUtils.toList(provider.findRoles("%coOL%", Role.Target.ALL, 0, 0)).size());
    assertEquals(0, IteratorUtils.toList(provider.findRoles("%cOoL%", Role.Target.ALL, 0, 1)).size());

    assertEquals(0, IteratorUtils.toList(provider.findRoles("%oLe%", Role.Target.ALL, 0, 0)).size());
    assertEquals(0, IteratorUtils.toList(provider.findRoles("%olE%", Role.Target.ALL, 1, 2)).size());
  }

  private static SecurityService mockSecurityServiceWithUser(User currentUser) {
    // Set the security sevice
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(currentUser.getOrganization()).anyTimes();
    EasyMock.expect(securityService.getUser()).andReturn(currentUser).anyTimes();
    EasyMock.replay(securityService);
    return securityService;
  }

  private static JpaUser createUserWithRoles(JpaOrganization org, String username, String... roles) {
    Set<JpaRole> userRoles = new HashSet<>();
    for (String adminRole : roles) {
      userRoles.add(new JpaRole(adminRole, org));
    }
    return new JpaUser(username, "pass1", org, "opencast", true, userRoles);
  }

  private JpaUser createConfiguredUser(String password, String... roles) {
    Set<JpaRole> userRoles = new HashSet<>();
    for (String role : roles) {
      userRoles.add(new JpaRole(role, org1));
    }
    return new JpaUser("configured", password, org1, "Configured", "configured@example.com", provider.getName(), false,
        userRoles);
  }
}
