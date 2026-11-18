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

package provider;

import org.opencastproject.elasticsearch.index.ElasticsearchIndex;
import org.opencastproject.list.api.DefaultResourceListQuery;
import org.opencastproject.list.api.ListProviderException;
import org.opencastproject.list.common.provider.ContributorsListProvider;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.security.impl.jpa.JpaOrganization;
import org.opencastproject.security.impl.jpa.JpaUser;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class ContributorsListProviderTest {

  private static final String ORG_ID = "org-id";
  private ElasticsearchIndex searchIndex;
  private UserDirectoryService userDirectoryService;
  private ContributorsListProvider contributorsListProvider;
  private ArrayList<User> users;
  private User user1;
  private User user2;
  private User user3;
  private User user4;
  private JpaOrganization organization;

  @BeforeEach
  public void setUp() throws Exception {
    String expectedFormat = "{\"organization\":\"mh_default\",\"username\":\"akm220\","
        + "\"presentation\":\"Adam McKenzie\"}";

    organization = new JpaOrganization(ORG_ID, "name", null, null, null, null);
    users = new ArrayList<User>();

    user1 = new JpaUser("user1", "pass", organization, "User 1", "email1", "provider1", true);
    user2 = new JpaUser("user2", "pass", organization, "User 2", "email1", "provider1", true);
    user3 = new JpaUser("user3", "pass", organization, null, "email1", "provider1", true);
    user4 = new JpaUser("user4", "pass", organization, "User 1", "email3", "provider1", true);

    users.add(user1);
    users.add(user2);
    users.add(user3);
    users.add(user4);

    userDirectoryService = new UserDirectoryService() {

      private Iterator<User> iterator;

      @Override
      public User loadUser(String userName) {
        return null;
      }

      @Override
      public List<User> getUsers() {
        return null;
      }

      @Override
      public Iterator<User> findUsers(String query, int offset, int limit) {

        iterator = users.iterator();

        List<User> filteredList = new ArrayList<User>();
        int i = 0;
        while ((filteredList.size() < limit || limit == 0) && iterator.hasNext()) {
          User item = iterator.next();
          if (i++ >= offset) {
            filteredList.add(item);
          }
        }
        return filteredList.iterator();
      }

      @Override
      public long countUsers() {
        return users.size();
      }

      @Override
      public void invalidate(String userName) {
        return;
      }
    };

    List<String> contributors = new ArrayList<String>();
    contributors.add("User 1");
    contributors.add("User 5");

    searchIndex = EasyMock.createNiceMock(ElasticsearchIndex.class);
    EasyMock.expect(searchIndex.getTermsForField(EasyMock.anyString(), EasyMock.anyObject(String.class)))
            .andReturn(contributors).anyTimes();

    contributorsListProvider = new ContributorsListProvider();
    contributorsListProvider.setUserDirectoryService(userDirectoryService);
    contributorsListProvider.setIndex(searchIndex);
    EasyMock.replay(searchIndex);
  }

  @Test
  public void testUsernamesList() {
    Map<String, String> list = contributorsListProvider.getList(
        ContributorsListProvider.NAMES_TO_USERNAMES, null
    );

    Assertions.assertTrue(list.containsKey(user1.getUsername()));
    Assertions.assertTrue(list.containsKey(user2.getUsername()));
    Assertions.assertTrue(list.containsKey(user3.getUsername()));

    Assertions.assertTrue(list.containsValue(user1.getName()));
    Assertions.assertTrue(list.containsValue(user2.getName()));
    Assertions.assertTrue(list.containsValue(user3.getUsername()));

    Assertions.assertTrue(list.containsKey("User 5"));
    Assertions.assertTrue(list.containsValue("User 5"));

    Assertions.assertEquals(5, list.size());
  }

  @Test
  public void testUsernamesListWithExcludeUserProvider() {
    Map<String, Object> configuration = new HashMap<>();
    configuration.put("exclude.user.provider", "provider1");
    contributorsListProvider.modified(configuration);

    Map<String, String> list = contributorsListProvider.getList(
        ContributorsListProvider.NAMES_TO_USERNAMES, null);

    Assertions.assertFalse(list.containsKey(user1.getUsername()));
    Assertions.assertFalse(list.containsKey(user2.getUsername()));
    Assertions.assertFalse(list.containsKey(user3.getUsername()));

    Assertions.assertTrue(list.containsValue(user1.getName()));
    Assertions.assertFalse(list.containsValue(user2.getName()));
    Assertions.assertFalse(list.containsValue(user3.getUsername()));

    Assertions.assertTrue(list.containsKey("User 5"));
    Assertions.assertTrue(list.containsValue("User 5"));

    Assertions.assertEquals(2, list.size());
  }

  @Test
  public void testListSimple() throws ListProviderException {
    Map<String, String> list = contributorsListProvider.getList(
        ContributorsListProvider.DEFAULT, null);

    Assertions.assertTrue(list.containsKey(user1.getName()));
    Assertions.assertTrue(list.containsKey(user2.getName()));

    Assertions.assertTrue(list.containsValue(user1.getName()));
    Assertions.assertTrue(list.containsValue(user2.getName()));

    Assertions.assertTrue(list.containsKey("User 5"));
    Assertions.assertTrue(list.containsValue("User 5"));

    Assertions.assertEquals(3, list.size());
  }

  @Test
  public void testListSimpleWithExcludeUserProvider() {
    Map<String, Object> configuration = new HashMap<>();
    configuration.put("exclude.user.provider", "provider1");
    contributorsListProvider.modified(configuration);

    Map<String, String> list = contributorsListProvider.getList(
        ContributorsListProvider.DEFAULT, null);

    Assertions.assertTrue(list.containsKey(user1.getName()));
    Assertions.assertTrue(list.containsValue("User 1"));
    Assertions.assertFalse(list.containsKey(user2.getName()));
    Assertions.assertFalse(list.containsKey(user3.getName()));

    Assertions.assertTrue(list.containsKey("User 5"));
    Assertions.assertTrue(list.containsValue("User 5"));

    Assertions.assertEquals(2, list.size());
  }

  @Test
  public void testListQuery() {
    DefaultResourceListQuery query = new DefaultResourceListQuery();
    query.setLimit(0);
    query.setOffset(0);
    Assertions.assertEquals(5,
        contributorsListProvider.getList(ContributorsListProvider.NAMES_TO_USERNAMES, query).size());
    query.setOffset(3);
    Assertions.assertEquals(2,
        contributorsListProvider.getList(ContributorsListProvider.NAMES_TO_USERNAMES, query).size());
    query.setOffset(0);
    query.setLimit(1);
    Assertions.assertEquals(1,
        contributorsListProvider.getList(ContributorsListProvider.NAMES_TO_USERNAMES, query).size());
  }
}
