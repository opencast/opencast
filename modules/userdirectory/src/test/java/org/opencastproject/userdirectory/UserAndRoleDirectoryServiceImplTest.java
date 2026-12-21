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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.security.api.DefaultOrganization;
import org.opencastproject.security.api.JaxbOrganization;
import org.opencastproject.security.api.JaxbRole;
import org.opencastproject.security.api.JaxbUser;
import org.opencastproject.security.api.Role;
import org.opencastproject.security.api.RoleProvider;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserProvider;

import org.apache.commons.collections4.IteratorUtils;
import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Dictionary;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.List;
import java.util.Set;

/**
 * Tests the combined user and role directory service.
 */
public class UserAndRoleDirectoryServiceImplTest {

  /** The user and role directory */
  private UserAndRoleDirectoryServiceImpl directory = null;

  /** A username */
  private String userName = null;

  /** An organization */
  private JaxbOrganization org = null;

  private JaxbRole role1;
  private JaxbRole role2;
  private JaxbRole role3;

  @BeforeEach
  public void setUp() throws Exception {
    org = new DefaultOrganization();
    userName = "sampleUser";

    role1 = new JaxbRole("role1", org);
    role2 = new JaxbRole("role2", org);
    role3 = new JaxbRole("role3", org);

    JaxbUser user1 = new JaxbUser(userName, "matterhorn", org, role1, role2);
    user1.setManageable(true);
    User user2 = new JaxbUser(userName, "secret", "test", org, role2, role3);
    User user3 = new JaxbUser("userSample", "test", org, role2, role3);

    List<User> users = new ArrayList<User>();
    users.add(user1);

    UserProvider provider1 = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(provider1.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(provider1.loadUser((String) EasyMock.anyObject())).andReturn(user1).anyTimes();
    EasyMock.expect(provider1.findUsers("%mple%", 0, 0)).andReturn(users.iterator()).once();
    EasyMock.expect(provider1.findUsers("%mple%", 0, 0)).andReturn(users.iterator()).once();
    EasyMock.expect(provider1.getUsers()).andReturn(users.iterator()).once();
    EasyMock.expect(provider1.getName()).andReturn("test").once();

    List<User> users2 = new ArrayList<User>();
    users2.add(user3);

    UserProvider provider2 = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(provider2.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(provider2.loadUser((String) EasyMock.anyObject())).andReturn(user2).anyTimes();
    EasyMock.expect(provider2.findUsers("%mple%", 0, 0)).andReturn(users2.iterator()).once();
    EasyMock.expect(provider2.findUsers("%mple%", 0, 0)).andReturn(users2.iterator()).once();
    EasyMock.expect(provider2.getUsers()).andReturn(users2.iterator()).once();
    EasyMock.expect(provider2.getName()).andReturn("matterhorn").once();

    List<Role> roles1 = new ArrayList<Role>();
    roles1.add(new JaxbRole("ROLE_ASTRO_2011", org));
    roles1.add(new JaxbRole("ROLE_ASTRO_2012", org));

    List<Role> rolesForUser1 = new ArrayList<Role>();
    rolesForUser1.add(new JaxbRole("ROLE_ASTRO_2012", org));

    List<Role> findRoles1 = new ArrayList<Role>();
    findRoles1.add(new JaxbRole("ROLE_ASTRO_2012", org));

    RoleProvider roleProvider1 = EasyMock.createNiceMock(RoleProvider.class);
    EasyMock.expect(roleProvider1.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(roleProvider1.getRolesForUser((String) EasyMock.anyObject())).andReturn(rolesForUser1).anyTimes();
    EasyMock.expect(roleProvider1.findRoles(EasyMock.eq("%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.isNull(Boolean.class))).andReturn(roles1.iterator()).anyTimes();
    EasyMock.expect(roleProvider1.findRoles(EasyMock.eq("%2012%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.isNull(Boolean.class))).andReturn(findRoles1.iterator()).once();
    // offset=1, limit=1 in the test call below becomes providerLimit = offset + limit = 2 per provider
    EasyMock.expect(roleProvider1.findRoles(EasyMock.eq("%2012%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(2), EasyMock.isNull(Boolean.class))).andReturn(findRoles1.iterator()).once();

    List<Role> roles2 = new ArrayList<Role>();
    roles2.add(new JaxbRole("ROLE_MATH_2011", org));
    roles2.add(new JaxbRole("ROLE_MATH_2012", org));

    List<Role> rolesForUser2 = new ArrayList<Role>();
    rolesForUser2.add(new JaxbRole("ROLE_MATH_2012", org));

    List<Role> findRoles2 = new ArrayList<Role>();
    findRoles2.add(new JaxbRole("ROLE_MATH_2012", org));

    RoleProvider roleProvider2 = EasyMock.createNiceMock(RoleProvider.class);
    EasyMock.expect(roleProvider2.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(roleProvider2.getRolesForUser((String) EasyMock.anyObject())).andReturn(rolesForUser2).anyTimes();
    EasyMock.expect(roleProvider2.findRoles(EasyMock.eq("%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.isNull(Boolean.class))).andReturn(roles2.iterator()).anyTimes();
    EasyMock.expect(roleProvider2.findRoles(EasyMock.eq("%2012%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.isNull(Boolean.class))).andReturn(findRoles2.iterator()).once();
    // offset=1, limit=1 in the test call below becomes providerLimit = offset + limit = 2 per provider
    EasyMock.expect(roleProvider2.findRoles(EasyMock.eq("%2012%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(2), EasyMock.isNull(Boolean.class))).andReturn(findRoles2.iterator()).once();

    RoleProvider otherOrgRoleProvider = EasyMock.createNiceMock(RoleProvider.class);
    EasyMock.expect(otherOrgRoleProvider.getOrganization()).andReturn("otherOrg").anyTimes();
    EasyMock.expect(otherOrgRoleProvider.getRolesForUser((String) EasyMock.anyObject())).andReturn(rolesForUser2)
            .anyTimes();

    EasyMock.expect(otherOrgRoleProvider.findRoles(EasyMock.eq("%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.isNull(Boolean.class)))
        .andReturn(roles2.iterator())
        .anyTimes();
    EasyMock.expect(otherOrgRoleProvider.findRoles(EasyMock.eq("%2012%"), EasyMock.eq(Role.Target.ALL),
        EasyMock.eq(0), EasyMock.eq(0), EasyMock.isNull(Boolean.class)))
        .andReturn(new ArrayList<Role>().iterator())
        .anyTimes();

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();

    EasyMock.replay(provider1, provider2, roleProvider1, roleProvider2, otherOrgRoleProvider, securityService);

    directory = new UserAndRoleDirectoryServiceImpl();
    directory.activate(null);
    directory.setSecurityService(securityService);
    directory.addUserProvider(provider1);
    directory.addUserProvider(provider2);
    directory.addRoleProvider(roleProvider1);
    directory.addRoleProvider(roleProvider2);
    directory.addRoleProvider(otherOrgRoleProvider);
  }

  @Test
  public void testUserMerge() throws Exception {
    User mergedUser = directory.loadUser(userName);
    Set<Role> roles = mergedUser.getRoles();
    assertTrue(roles.contains(role1));
    assertTrue(roles.contains(role2));
    assertTrue(roles.contains(role3));
    assertNotNull(mergedUser.getPassword());
    assertEquals(org.getId(), mergedUser.getOrganization().getId());
    assertEquals(userName, mergedUser.getUsername());
    assertEquals("matterhorn,test", mergedUser.getProvider());
    assertTrue(mergedUser.isManageable());
    assertTrue(((JaxbUser) mergedUser).isManageable());
  }

  /**
   * Every user carries the organization's anonymous role, matching the Spring authorities granted
   * in loadUserByUsername(). Without it the roles reported by a User disagree with the authorities
   * actually evaluated, which is what made ROLE_ANONYMOUS missing from /info/me.json under HTTP
   * basic auth.
   */
  @Test
  public void testUserHasAnonymousRole() throws Exception {
    User user = directory.loadUser(userName);
    Set<String> roleNames = new HashSet<>();
    for (Role role : user.getRoles()) {
      roleNames.add(role.getName());
    }
    assertTrue(roleNames.contains(org.getAnonymousRole()));
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testGetRoles() {
    List<Role> roles = directory.findRoles("%", Role.Target.ALL, 0, 0);
    Assertions.assertEquals(4, roles.size());
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testGetUsers() {
    List<User> users = directory.getUsers();
    Assertions.assertEquals(2, users.size());
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testFindUsers() {
    List<User> users = IteratorUtils.toList(directory.findUsers("%mple%", 0, 0));
    Assertions.assertEquals(2, users.size());
    Assertions.assertTrue(userName.equals(users.get(0).getUsername()) || userName.equals(users.get(1).getUsername()));
    Assertions.assertTrue("userSample".equals(users.get(0).getUsername())
            || "userSample".equals(users.get(1).getUsername()));

    // Test limit and offset
    users = IteratorUtils.toList(directory.findUsers("%mple%", 1, 1));
    Assertions.assertEquals(1, users.size());
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testFindRoles() {
    List<Role> roles = directory.findRoles("%2012%", Role.Target.ALL, 0, 0);
    Assertions.assertEquals(2, roles.size());
    Assertions.assertTrue("ROLE_MATH_2012".equals(roles.get(0).getName())
            || "ROLE_MATH_2012".equals(roles.get(1).getName()));
    Assertions.assertTrue("ROLE_ASTRO_2012".equals(roles.get(0).getName())
            || "ROLE_ASTRO_2012".equals(roles.get(1).getName()));

    // Test limit and offset
    roles = directory.findRoles("%2012%", Role.Target.ALL, 1, 1);
    Assertions.assertEquals(1, roles.size());
    Assertions.assertTrue("ROLE_ASTRO_2012".equals(roles.get(0).getName())
            || "ROLE_MATH_2012".equals(roles.get(0).getName()));
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testFindRolesFilteredByHasUser() {
    // Set up a directory with its own, dedicated mocks so that "has a user" can be precisely controlled: the
    // "linked" user account exists, everything else resolves to no user.
    JaxbUser linkedUser = new JaxbUser("linked", "test", org);

    UserProvider userProvider = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(userProvider.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(userProvider.loadUser("linked")).andReturn(linkedUser).anyTimes();
    // loadUser() for any other name is left unstubbed and returns null on this nice mock

    List<Role> allRoles = new ArrayList<Role>();
    allRoles.add(new JaxbRole(UserIdRoleProvider.getUserRolePrefix() + "linked", org));
    allRoles.add(new JaxbRole(UserIdRoleProvider.getUserRolePrefix() + "unlinked", org));
    allRoles.add(new JaxbRole("ROLE_GROUP", org));

    RoleProvider roleProvider = EasyMock.createNiceMock(RoleProvider.class);
    EasyMock.expect(roleProvider.getOrganization()).andReturn(org.getId()).anyTimes();
    // Use andAnswer (not andReturn) so each call gets a fresh iterator: findRoles() is called multiple times
    // below, and a single shared iterator would be exhausted after the first call.
    EasyMock.expect(roleProvider.findRoles(EasyMock.eq("%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.anyObject()))
        .andAnswer(allRoles::iterator).anyTimes();
    EasyMock.expect(roleProvider.getRolesForUser((String) EasyMock.anyObject()))
        .andReturn(new ArrayList<Role>()).anyTimes();

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();

    EasyMock.replay(userProvider, roleProvider, securityService);

    UserAndRoleDirectoryServiceImpl hasUserDirectory = new UserAndRoleDirectoryServiceImpl();
    hasUserDirectory.activate(null);
    hasUserDirectory.setSecurityService(securityService);
    hasUserDirectory.addUserProvider(userProvider);
    hasUserDirectory.addRoleProvider(roleProvider);

    // No filter: current behaviour is preserved
    List<Role> unfiltered = hasUserDirectory.findRoles("%", Role.Target.ALL, 0, 0, null);
    Assertions.assertEquals(3, unfiltered.size());

    // Only roles with a user account
    List<Role> withUser = hasUserDirectory.findRoles("%", Role.Target.ALL, 0, 0, true);
    Assertions.assertEquals(1, withUser.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "linked", withUser.get(0).getName());

    // Only roles without a user account
    List<Role> withoutUser = hasUserDirectory.findRoles("%", Role.Target.ALL, 0, 0, false);
    Assertions.assertEquals(2, withoutUser.size());

    // Filtering must happen before offset/limit are applied: a limit of 1 on the 2 "no user" roles must return
    // exactly 1 result, not come back short because filtering happened after pagination.
    List<Role> pagedWithoutUser = hasUserDirectory.findRoles("%", Role.Target.ALL, 0, 1, false);
    Assertions.assertEquals(1, pagedWithoutUser.size());
  }

  @Test
  public void testFindRolesSortedIgnoringCase() {
    List<Role> unsorted = new ArrayList<Role>();
    unsorted.add(new JaxbRole("ROLE_Leon", org));
    unsorted.add(new JaxbRole("ROLE_anna", org));
    unsorted.add(new JaxbRole("ROLE_b", org));
    unsorted.add(new JaxbRole("ROLE_Anna", org));

    RoleProvider roleProvider = EasyMock.createNiceMock(RoleProvider.class);
    EasyMock.expect(roleProvider.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(roleProvider.findRoles(EasyMock.eq("%"), EasyMock.eq(Role.Target.ALL), EasyMock.eq(0),
        EasyMock.eq(0), EasyMock.anyObject()))
        .andAnswer(unsorted::iterator).anyTimes();

    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();
    EasyMock.replay(roleProvider, securityService);

    UserAndRoleDirectoryServiceImpl sortDirectory = new UserAndRoleDirectoryServiceImpl();
    sortDirectory.activate(null);
    sortDirectory.setSecurityService(securityService);
    sortDirectory.addRoleProvider(roleProvider);

    // Not "ROLE_Anna, ROLE_Leon, ROLE_anna, ROLE_b", which is what ordering by character code would give
    List<Role> found = sortDirectory.findRoles("%", Role.Target.ALL, 0, 0, null);
    Assertions.assertEquals(4, found.size());
    Assertions.assertEquals("ROLE_Anna", found.get(0).getName());
    Assertions.assertEquals("ROLE_anna", found.get(1).getName());
    Assertions.assertEquals("ROLE_b", found.get(2).getName());
    Assertions.assertEquals("ROLE_Leon", found.get(3).getName());
  }

  /**
   * Sets whether the {@link UserIdRoleProvider} sanitizes user names. This is global state of that class.
   */
  private static void setSanitize(boolean sanitize) throws Exception {
    Dictionary<String, Object> properties = new Hashtable<>();
    properties.put("sanitize", Boolean.toString(sanitize));
    new UserIdRoleProvider().updated(properties);
  }

  @AfterEach
  public void resetSanitize() throws Exception {
    setSanitize(true);
  }

  private UserAndRoleDirectoryServiceImpl createDirectoryWithUsers(UserProvider... userProviders) {
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(org).anyTimes();
    EasyMock.replay(securityService);

    UserAndRoleDirectoryServiceImpl userDirectory = new UserAndRoleDirectoryServiceImpl();
    userDirectory.activate(null);
    userDirectory.setSecurityService(securityService);
    for (UserProvider userProvider : userProviders) {
      userDirectory.addUserProvider(userProvider);
    }
    return userDirectory;
  }

  private UserProvider createUserProvider(User... users) {
    UserProvider userProvider = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(userProvider.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(userProvider.findUsersByText(EasyMock.anyString(), EasyMock.eq(0), EasyMock.eq(0)))
        .andAnswer(() -> Arrays.asList(users).iterator()).anyTimes();
    for (User user : users) {
      EasyMock.expect(userProvider.loadUser(user.getUsername())).andReturn(user).anyTimes();
    }
    EasyMock.replay(userProvider);
    return userProvider;
  }

  @Test
  public void testFindUserRolesOrderedByName() throws Exception {
    setSanitize(false);

    // The usernames have nothing in common with the names that are shown for the users
    User leon = new JaxbUser("1324", null, "Leon Hart", "leon@hart.com", "opencast", org, new HashSet<>());
    User anna = new JaxbUser("zz99", null, "anna Müller", "am@example.com", "opencast", org, new HashSet<>());
    User noName = new JaxbUser("bob", null, null, null, "opencast", org, new HashSet<>());
    User system = new JaxbUser("admin", null, "Administrator", null, "system", org, new HashSet<>());

    // Leon is known to both providers
    UserAndRoleDirectoryServiceImpl userDirectory = createDirectoryWithUsers(
        createUserProvider(leon, noName),
        createUserProvider(leon, anna, system));

    // Ordered by the name shown, not by username or role name, ignoring case. A user without a name is listed
    // under their username. The digest user is not a person and is left out.
    List<Role> found = userDirectory.findRoles("%", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(3, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "zz99", found.get(0).getName());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "bob", found.get(1).getName());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "1324", found.get(2).getName());

    // Paging follows that same order
    found = userDirectory.findRoles("%", Role.Target.ACL, 1, 1, true);
    Assertions.assertEquals(1, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "bob", found.get(0).getName());
  }

  @Test
  public void testFindUserRolesMergesUserDetailsFromProviders() throws Exception {
    setSanitize(false);

    // The first provider only knows the username, the second one knows the name that is displayed for the user
    User leonWithoutName = new JaxbUser("1324", null, null, null, "opencast", org, new HashSet<>());
    User leon = new JaxbUser("1324", null, "Leon Hart", "leon@hart.com", "ldap", org, new HashSet<>());
    User anna = new JaxbUser("zz99", null, "Anna Müller", null, "ldap", org, new HashSet<>());

    UserAndRoleDirectoryServiceImpl userDirectory = createDirectoryWithUsers(
        createUserProvider(leonWithoutName),
        createUserProvider(leon, anna));

    // Sorted under the merged name "Leon Hart", not under the username "1324"
    List<Role> found = userDirectory.findRoles("%", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(2, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "zz99", found.get(0).getName());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "1324", found.get(1).getName());

    // The user is found by details that only the second provider knows, even if the first one matched on username
    found = userDirectory.findRoles("%hart.com", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(1, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "1324", found.get(0).getName());

    // Accents are ignored, as some databases do when searching
    found = userDirectory.findRoles("%muller%", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(1, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "zz99", found.get(0).getName());

    // Case is ignored for non-ASCII characters as well
    found = userDirectory.findRoles("%MÜLLER%", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(1, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "zz99", found.get(0).getName());
  }

  @Test
  public void testLike() {
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("leon hart", "%"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("", "%"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("leon hart", "leon%"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("leon hart", "%hart"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("leon hart", "%n h%"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("leon hart", "l_on%h_rt"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("abab", "%ab"));
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like("leon hart", "leon"));
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like("leon hart", "eon%"));
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like("leon", "leon_"));
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like("", "_"));
    // Regular expression characters have no special meaning
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like("leon", "le.n"));
    Assertions.assertTrue(UserAndRoleDirectoryServiceImpl.like("le.n (x)", "%.n (x)"));
  }

  @Test
  @Timeout(5)
  public void testLikeWithManyWildcardsDoesNotBlowUp() {
    String text = "a".repeat(300);
    String pattern = "%a".repeat(40) + "b";
    Assertions.assertFalse(UserAndRoleDirectoryServiceImpl.like(text, pattern));
  }

  @Test
  public void testFindUserRolesIgnoresUsersNotMatchingOrNotExisting() throws Exception {
    setSanitize(false);

    User leon = new JaxbUser("1324", null, "Leon Hart", "leon@hart.com", "opencast", org, new HashSet<>());
    User other = new JaxbUser("other", null, "Some Body", "sb@example.com", "ldap", org, new HashSet<>());
    // Providers that cannot search return users regardless of the query...
    UserProvider searchless = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(searchless.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(searchless.findUsersByText(EasyMock.anyString(), EasyMock.anyInt(), EasyMock.anyInt()))
        .andAnswer(() -> Arrays.asList(other).iterator()).anyTimes();
    EasyMock.expect(searchless.loadUser("other")).andReturn(other).anyTimes();
    EasyMock.replay(searchless);
    // ... or echo the query back as a user that does not exist
    JaxbUser echoed = new JaxbUser("%leon", "studip", org);
    UserProvider echoing = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(echoing.getOrganization()).andReturn(org.getId()).anyTimes();
    EasyMock.expect(echoing.findUsersByText(EasyMock.anyString(), EasyMock.anyInt(), EasyMock.anyInt()))
        .andAnswer(() -> Arrays.<User>asList(echoed).iterator()).anyTimes();
    EasyMock.replay(echoing);

    UserAndRoleDirectoryServiceImpl userDirectory = createDirectoryWithUsers(
        createUserProvider(leon), searchless, echoing);

    List<Role> found = userDirectory.findRoles("%leon%", Role.Target.ACL, 0, 0, true);
    Assertions.assertEquals(1, found.size());
    Assertions.assertEquals(UserIdRoleProvider.getUserRolePrefix() + "1324", found.get(0).getName());

    // Wildcards and special characters in the query work like in a SQL LIKE
    Assertions.assertEquals(1, userDirectory.findRoles("%@HART.com", Role.Target.ACL, 0, 0, true).size());
    Assertions.assertEquals(1, userDirectory.findRoles("le_n%", Role.Target.ACL, 0, 0, true).size());
    Assertions.assertEquals(0, userDirectory.findRoles("%le.n%", Role.Target.ACL, 0, 0, true).size());
  }

  @Test
  public void testFindUserRolesDoesNotSearchUserInfoWhenSanitized() throws Exception {
    setSanitize(true);

    UserProvider userProvider = EasyMock.createNiceMock(UserProvider.class);
    EasyMock.expect(userProvider.getOrganization()).andReturn(org.getId()).anyTimes();
    // Name and email must not be searchable if user info is hidden
    EasyMock.expect(userProvider.findUsersByText(EasyMock.anyString(), EasyMock.anyInt(), EasyMock.anyInt()))
        .andThrow(new AssertionError("findUsersByText() must not be called when sanitizing")).anyTimes();
    EasyMock.replay(userProvider);

    UserAndRoleDirectoryServiceImpl userDirectory = createDirectoryWithUsers(userProvider);
    userDirectory.findRoles("%leon%", Role.Target.ACL, 0, 0, true);
  }

}
