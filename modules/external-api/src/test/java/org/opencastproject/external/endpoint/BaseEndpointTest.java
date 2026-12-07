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

package org.opencastproject.external.endpoint;

import static io.restassured.RestAssured.given;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.test.rest.RestServiceTestEnv.testEnvForClasses;

import org.opencastproject.test.rest.RestServiceTestEnv;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link BaseEndpoint} */
public class BaseEndpointTest {

  /** The REST test environment */
  private static final RestServiceTestEnv env = testEnvForClasses(TestBaseEndpoint.class);


  @BeforeAll
  public static void oneTimeSetUp() {
    env.setUpServer();
  }

  @AfterAll
  public static void oneTimeTearDown() {
    env.tearDownServer();
  }

  /** Test case for {@link BaseEndpoint#getEndpointInfo()} */
  @Test
  public void testGetApiInfo() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/")).asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    assertEquals("https://api.opencast.org", json.get("url").getAsString());
    assertEquals("v1.13.0", json.get("version").getAsString());
  }

  /** Test case for {@link BaseEndpoint#getUserInfo()} */
  @Test
  public void testGetUserInfo() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/info/me")).asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    assertEquals("nowhere@opencast.org", json.get("email").getAsString());
    assertEquals("Opencast Student", json.get("name").getAsString());
    assertEquals("opencast", json.get("provider").getAsString());
    assertEquals("ROLE_USER_92623987_OPENCAST_ORG", json.get("userrole").getAsString());
    assertEquals("92623987@opencast.org", json.get("username").getAsString());
  }

  /** Test case for {@link BaseEndpoint#getUserRoles()} */
  @Test
  public void testGetUserRoles() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/info/me/roles"))
            .asString();

    JsonArray json = JsonParser.parseString(response).getAsJsonArray();
    assertTrue(json.contains(new JsonPrimitive("ROLE_USER_92623987_OPENCAST_ORG")),
            "User does not have role 'ROLE_USER_92623987_OPENCAST_ORG'");
    assertTrue(json.contains(new JsonPrimitive("ROLE_STUDENT")), "User does not have role 'ROLE_STUDENT'");
    assertEquals(2, json.size());
  }

  /** Test case for {@link BaseEndpoint#getOrganizationInfo()} */
  @Test
  public void testGetOrganizationInfo() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/info/organization"))
            .asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    assertEquals("ROLE_ADMIN", json.get("adminRole").getAsString());
    assertEquals("ROLE_ANONYMOUS", json.get("anonymousRole").getAsString());
    assertEquals("opencast", json.get("id").getAsString());
    assertEquals("Opencast", json.get("name").getAsString());
  }

  /** Test case for {@link BaseEndpoint#getOrganizationProperties()} */
  @Test
  public void testGetOrganizationProperties() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when()
            .get(env.host("/info/organization/properties")).asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    assertEquals("https://feeds.opencast.org", json.get("org.opencastproject.feed.url").getAsString());
    assertEquals("https://documentation.opencast.org",
            json.get("org.opencastproject.admin.documentation.url").getAsString());
    assertEquals("https://api.opencast.org", json.get("org.opencastproject.external.api.url").getAsString());
  }

  /** Test case for {@link BaseEndpoint#getVersion()} */
  @Test
  public void testGetVersion() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/version")).asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    JsonArray version = json.getAsJsonArray("versions");
    assertEquals("v1.13.0", json.get("default").getAsString());
    assertTrue(version.contains(new JsonPrimitive("v1.0.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.1.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.2.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.3.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.4.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.5.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.6.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.7.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.8.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.9.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.10.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.11.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.12.0")));
    assertTrue(version.contains(new JsonPrimitive("v1.13.0")));
    assertEquals(14, version.size());
  }

  /** Test case for {@link BaseEndpoint#getVersionDefault()} */
  @Test
  public void testGetVersionDefault() throws Exception {
    final String response = given().log().all().expect().statusCode(SC_OK).when().get(env.host("/version/default"))
            .asString();

    JsonObject json = JsonParser.parseString(response).getAsJsonObject();
    assertEquals("v1.13.0", json.get("default").getAsString());
  }

}
