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

package org.opencastproject.assetmanager.impl;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.opencastproject.assetmanager.impl.AssetManagerImpl.READ_ACTION;
import static org.opencastproject.assetmanager.impl.AssetManagerImpl.WRITE_ACTION;
import static org.opencastproject.util.data.Tuple.tuple;

import org.opencastproject.assetmanager.api.Availability;
import org.opencastproject.assetmanager.api.Property;
import org.opencastproject.assetmanager.api.PropertyId;
import org.opencastproject.assetmanager.api.Snapshot;
import org.opencastproject.assetmanager.api.Value;
import org.opencastproject.assetmanager.impl.util.TestOrganization;
import org.opencastproject.assetmanager.impl.util.TestUser;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.security.api.AccessControlEntry;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AclScope;
import org.opencastproject.security.api.AuthorizationService;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.Role;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.security.api.User;

import org.easymock.EasyMock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashSet;
import java.util.Optional;
import java.util.function.Supplier;

public class AssetManagerSecurityTest extends AssetManagerTestBase {
  public static final String ROLE_TEACHER = "ROLE_TEACHER";
  public static final String ROLE_USER = "ROLE_USER";
  public static final String ROLE_STUDENT = "ROLE_STUDENT";
  public static final String ROLE_ANONYMOUS = "ROLE_ANONYMOUS";
  public static final String ROLE_ORG_ADMIN = "ROLE_ORG_ADMIN";

  private SecurityService securityService;

  // Yikes, mutable state! Watch out...
  private User currentUser = TestUser.mk(TestOrganization.mkDefault(), new HashSet<Role>());
  private AccessControlList currentMediaPackageAcl = acl();

  @Override
  public AssetManagerImpl makeAssetManager() throws Exception {
    final AuthorizationService authSvc = EasyMock.createMock(AuthorizationService.class);
    EasyMock.expect(authSvc.getActiveAcl(EasyMock.anyObject(MediaPackage.class))).andAnswer(
        () -> tuple(currentMediaPackageAcl, AclScope.Episode)).anyTimes();
    // TODO: mocking "hasPermission" like this is just a quick way to fix the tests. Either do proper
    //   auth testing or none at all.
    EasyMock.expect(authSvc.hasPermission((MediaPackage) EasyMock.anyObject(), (String) EasyMock.anyObject()))
        .andReturn(true).anyTimes();
    EasyMock.replay(authSvc);

    securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getUser()).andAnswer(() -> currentUser).anyTimes();
    EasyMock.expect(securityService.getOrganization()).andAnswer(() -> currentUser.getOrganization()).anyTimes();
    EasyMock.replay(securityService);

    AssetManagerImpl am = super.makeAssetManager();
    am.setSecurityService(securityService);
    am.setAuthorizationService(authSvc);
    return am;
  }

  /**
   * Evaluate product <code>p</code> in a given security context.
   *
   * @param user
   *     the user under whose roles and organization <code>p</code> shall be evaluated
   * @param assertAccess
   *     if true assert that the current user is authorized to evaluate <code>p</code>,
   *     if false assert that the current user is prohibited to evaluate <code>p</code>
   * @param p
   *     the product that contains the calls to the asset manager
   * @return the result of the evaluation of <code>p</code>
   */
  private <A> A runWith(User user, boolean assertAccess, Supplier<A> p) {
    final User stashedUser = currentUser;
    currentUser = user;
    A result = null;
    try {
      result = p.get();
      if (!assertAccess) {
        fail("Access should be prohibited");
      }
    } catch (Exception e) {
      Throwable cause = e;
      while (cause.getCause() != null && !(cause instanceof UnauthorizedException)) {
        cause = cause.getCause();
      }
      if (cause instanceof UnauthorizedException && assertAccess) {
        fail("Access should be granted");
      } else if (!(cause instanceof UnauthorizedException)) {
        throw new RuntimeException(e);
      }
    } finally {
      currentUser = stashedUser;
    }
    return result;
  }

  /* -------------------------------------------------------------------------------------------------------------- */

  @ParameterizedTest
  @MethodSource("parametersForTestTakeSnapshot")
  public void testTakeSnapshot(final AccessControlList acl, User user,
      final boolean assertAccess) throws Exception {
    createSnapshot(acl, user, assertAccess);
  }

  private static Object[] parametersForTestTakeSnapshot() {
    final Organization org = TestOrganization.mkDefault();
    return arrayOf(arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_USER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_USER, ROLE_TEACHER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org),
            true),
        arrayOf(acl(),
            TestUser.mk(org, SecurityConstants.GLOBAL_ADMIN_ROLE),
            true));
  }

  /* -------------------------------------------------------------------------------------------------------------- */

  /**
   * Media package is created under the admin of the default organization.
   */
  @ParameterizedTest
  @MethodSource("parametersForTestSetAvailabilityAndSetProperty")
  public void testSetAvailabilityAndSetProperty(
      final AccessControlList acl,
      User user,
      boolean assertGrant) throws Exception {

    final Snapshot snapshot = createSnapshot(acl);

    runWith(user, assertGrant, new Supplier<Void>() {
      @Override
      public Void get() {
        // set availability
        am.setAvailability(
            snapshot.getVersion(),
            snapshot.getMediaPackage().getIdentifier().toString(),
            Availability.OFFLINE);

        // set a property
        assertTrue(am.setProperty(Property.mk(
            PropertyId.mk(
                snapshot.getMediaPackage().getIdentifier().toString(),
                "namespace",
                "property-name"),
            Value.mk("value"))));

        return null;
      }
    });
  }

  private static Object[] parametersForTestSetAvailabilityAndSetProperty() {
    final Organization org = TestOrganization.mkDefault();
    return arrayOf(arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_USER),
            false),
        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_USER, ROLE_STUDENT),
            false),
        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_USER, ROLE_TEACHER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_TEACHER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION)),
            TestUser.mk(org, ROLE_TEACHER),
            false),
        arrayOf(acl(),
            TestUser.mk(org, SecurityConstants.GLOBAL_ADMIN_ROLE),
            true),
        arrayOf(acl(),
            TestUser.mk(org, org.getAdminRole()),
            true));
  }

  /* -------------------------------------------------------------------------------------------------------------- */

  /**
   * Media package is created under the admin of the default organization.
   */
  @ParameterizedTest
  @MethodSource("parametersForTestGetAsset")
  public void testGetAsset(final AccessControlList acl, User user, boolean assertAccess) throws Exception {
    final Snapshot snapshot = createSnapshot(acl);
    // get an asset of the snapshot
    runWith(user, assertAccess, new Supplier<Void>() {
      @Override
      public Void get() {
        logger.info(user.toString());
        logger.info(acl.toString());
        logger.info(Boolean.toString(assertAccess));
        assertTrue(am.getAsset(
            snapshot.getVersion(),
            snapshot.getMediaPackage().getIdentifier().toString(),
            snapshot.getMediaPackage().getElements()[0].getIdentifier()).isPresent());
        return null;
      }
    });
  }

  private static Object[] parametersForTestGetAsset() {
    final Organization org = TestOrganization.mkDefault();
    return arrayOf(arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
            TestUser.mk(org, ROLE_TEACHER),
            false),
        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION)),
            TestUser.mk(org, ROLE_USER, ROLE_STUDENT),
            false),
        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION)),
            TestUser.mk(org, ROLE_USER, ROLE_TEACHER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION)),
            TestUser.mk(org, ROLE_TEACHER),
            true),
        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION)),
            mkGlobalAdmin(org),
            true),
        arrayOf(acl(),
            mkOrgAdmin(org),
            true),
        arrayOf(acl(),
            mkDefaultOrgGlobalAdmin(),
            true));
  }


  /* -------------------------------------------------------------------------------------------------------------- */
  //
  //  @Test
  //  @Parameters
  //  public void testQuery(
  //      AccessControlList acl,
  //      User writeUser, User queryUser,
  //      final boolean assertReadAccess, final boolean assertWriteAccess)
  //      throws Exception {
  //    // create a snapshot -> should always work (set assertAccess to true)
  //    Snapshot snapshot = createSnapshot(acl, writeUser, true);
  //
  //    // Set assertAccess to true since querying does not yield a security exception.
  //    // Restricted records are simply filtered out.
  //    runWith(queryUser, true, new Supplier<Unit>() {
  //      @Override
  //      public Unit get() {
  //        // if read access is granted the result contains one record
  //        assertEquals("Snapshot should be retrieved: " + assertReadAccess,
  //            assertReadAccess,
  //            am.getSnapshotsById(snapshot.getMediaPackage().getIdentifier().toString()).size() == 1);
  //        return Unit.unit;
  //      }
  //    });
  //
  //    runWith(queryUser, true, new Supplier<Unit>() {
  //      @Override
  //      public Unit get() {
  //        // if write access is granted one snapshot should be deleted
  //        assertEquals("Snapshots should be deleted: " + assertWriteAccess,
  //            assertWriteAccess,
  //            am.deleteSnapshots(snapshot.getMediaPackage().getIdentifier().toString()) == 1);
  //        return Unit.unit;
  //      }
  //    });
  //  }
  //
  //  private Object parametersForTestQuery() {
  //    final Organization org1 = TestOrganization.mk("org1", ROLE_ANONYMOUS, ROLE_ORG_ADMIN);
  //    final Organization org2 = TestOrganization.mk("org2", ROLE_ANONYMOUS, ROLE_ORG_ADMIN);
  //    return arrayOf(
  //        // make sure that a role with read rights can access its episodes
  //        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION), ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           true,
  //           true),
  //        // make sure that roles without read rights cannot read
  //        arrayOf(acl(ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           false,
  //           true),
  //        // make sure that a different role cannot read
  //        arrayOf(acl(ace(ROLE_USER, READ_ACTION), ace(ROLE_USER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_USER),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           false,
  //           false),
  //        // make sure that the organization's admin can always read the episodes of her organization
  //        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION), ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org1, org1.getAdminRole()),
  //           true,
  //           true),
  //        // make sure that the global admin is always allowed to read
  //        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION), ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org1, SecurityConstants.GLOBAL_ADMIN_ROLE),
  //           true,
  //           true),
  //        // make sure that the global admin is always allowed to read, no matter what organization she is from
  //        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION), ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org2, SecurityConstants.GLOBAL_ADMIN_ROLE),
  //           true,
  //           true),
  //        // make sure that even if the admin roles are named the same, an admin from one organization
  //        // cannot read the episodes from a another one.
  //        arrayOf(acl(ace(ROLE_TEACHER, READ_ACTION), ace(ROLE_TEACHER, WRITE_ACTION)),
  //           TestUser.mk(org1, ROLE_TEACHER),
  //           TestUser.mk(org2, org2.getAdminRole()),
  //           false,
  //           false)
  //    );
  //  }

  /* -------------------------------------------------------------------------------------------------------------- */

  /**
   * Create a test media package and take a snapshot under the rights of the admin of the default organization.
   *
   * @param acl
   *     ACL of the media package to snapshot
   */
  private Snapshot createSnapshot(final AccessControlList acl) {
    return createSnapshot(acl, mkDefaultOrgAdmin(), true);
  }

  private Snapshot createSnapshot(final AccessControlList acl, final User user, boolean assertAccess) {
    return runWith(user, assertAccess, new Supplier<Snapshot>() {
      @Override
      public Snapshot get() {
        final AccessControlList stashedAcl = currentMediaPackageAcl;
        currentMediaPackageAcl = acl;
        final Snapshot[] snapshot = createAndAddMediaPackages(1, 1, 1, Optional.empty());
        currentMediaPackageAcl = stashedAcl;
        return snapshot[0];
      }
    });
  }

  /** Create a user with admin rights who belongs to the default organization. */
  private User mkDefaultOrgAdmin() {
    final Organization org = TestOrganization.mkDefault();
    return TestUser.mk(org, org.getAdminRole());
  }

  /** Create a user with admin rights who belongs to the given organization. */
  private static User mkOrgAdmin(Organization org) {
    return TestUser.mk(org, org.getAdminRole());
  }

  /** Create a user with global admin rights who belongs to the default organization. */
  private static User mkDefaultOrgGlobalAdmin() {
    final Organization org = TestOrganization.mkDefault();
    return TestUser.mk(org, SecurityConstants.GLOBAL_ADMIN_ROLE);
  }

  /** Create a user with global admin rights who belongs to the given organization. */
  private static User mkGlobalAdmin(Organization org) {
    return TestUser.mk(org, SecurityConstants.GLOBAL_ADMIN_ROLE);
  }

  private static AccessControlList acl(AccessControlEntry... ace) {
    return new AccessControlList(ace);
  }

  /**
   * Create an allow rule (Opencast only support allow!)
   */
  private static AccessControlEntry ace(String role, String action) {
    return new AccessControlEntry(role, action, true);
  }

  @SafeVarargs
  public static <A> A[] arrayOf(A... elements) {
    return elements;
  }
}
