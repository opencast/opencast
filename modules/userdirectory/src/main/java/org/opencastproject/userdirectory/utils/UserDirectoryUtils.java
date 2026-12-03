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

import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.Role;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.security.util.SecurityUtil;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.Strings;

import java.util.Set;

/**
 * Utility class for common operations.
 * This class is not visible to other OSGI bundles.
 */
public final class UserDirectoryUtils {

  /** Hidden constructor */
  private UserDirectoryUtils() { }

  /**
   * Check whether the current user may create, update or delete a user or group with the given roles.
   * <p>
   * The global system roles ({@link SecurityConstants#GLOBAL_SYSTEM_ROLES}) may only be handled by global
   * administrators. The administrator role of the current user's organization may only be handled by global
   * administrators and administrators of that organization. All other roles may be handled by anyone.
   * <p>
   * Every role is checked. The result does not depend on the order of the given roles.
   *
   * @param securityService the SecurityService
   * @param roles roles list to test
   * @return true if the current user is allowed to create, update or delete users or groups with all of the given
   *         roles, false otherwise
   */
  public static boolean isCurrentUserAuthorizedHandleRoles(SecurityService securityService, Set<Role> roles) {
    User user = securityService.getUser();
    if (user == null) {
      return false;
    }

    Organization org = user.getOrganization();
    boolean isGlobalAdmin = SecurityUtil.isGlobalAdmin(user);
    boolean isOrgAdmin = isGlobalAdmin || (org != null && SecurityUtil.isOrganizationAdmin(user, org));

    for (Role role : roles) {
      if (!isGlobalAdmin && ArrayUtils.contains(SecurityConstants.GLOBAL_SYSTEM_ROLES, role.getName())) {
        return false;
      }

      if (!isOrgAdmin && org != null && Strings.CS.equals(org.getAdminRole(), role.getName())) {
        return false;
      }
    }
    return true;
  }
}
