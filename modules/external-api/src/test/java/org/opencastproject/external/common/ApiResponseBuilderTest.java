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

package org.opencastproject.external.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.apache.hc.core5.http.HttpStatus;
import org.junit.jupiter.api.Test;

import javax.ws.rs.core.Response;

public class ApiResponseBuilderTest {

  @Test
  public void testJsonStringOk() throws Exception {
    Response response = ApiResponseBuilder.Json.ok(ApiVersion.VERSION_1_11_0, "body");

    assertEquals(HttpStatus.SC_OK, response.getStatus());
    assertEquals("application/v1.11.0+json", response.getMetadata().get("Content-Type").get(0).toString());
  }

  @Test
  public void testJsonOk() throws Exception {
    JsonObject json = new JsonObject();
    json.addProperty("id", "abcd");

    JsonArray values = new JsonArray();
    values.add("a");
    values.add("b");

    json.add("values", values);

    Response response = ApiResponseBuilder.Json.ok(ApiVersion.VERSION_1_11_0, json);

    assertEquals(HttpStatus.SC_OK, response.getStatus());
    assertEquals("application/v1.11.0+json", response.getMetadata().get("Content-Type").get(0).toString());
  }

}
