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

package org.opencastproject.kernel.rest.docs;

import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestParameter.Type;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

/**
 * This test class tests the functionality of @RestQuery annotation type.
 */
public class RestDocsAnnotationTest {
  @Test
  public void testRestQueryDocs() {
    Method testMethod;
    try {
      testMethod = TestServletSample.class.getMethod("methodA");
      if (testMethod != null) {
        RestQuery annotation = (RestQuery) testMethod.getAnnotation(RestQuery.class);

        Assertions.assertEquals("Starts a capture using the default devices as appropriate.", annotation.description());
        Assertions.assertEquals("A list of capture agent things", annotation.returnDescription());

        Assertions.assertTrue(annotation.pathParameters().length == 1);
        Assertions.assertEquals("location", annotation.pathParameters()[0].name());
        Assertions.assertEquals("The room of the capture agent", annotation.pathParameters()[0].description());
        Assertions.assertFalse(annotation.pathParameters()[0].isRequired());

        Assertions.assertTrue(annotation.restParameters().length == 1);
        Assertions.assertEquals("id", annotation.restParameters()[0].name());
        Assertions.assertEquals("The ID of the capture to start", annotation.restParameters()[0].description());
        Assertions.assertTrue(annotation.restParameters()[0].isRequired());

        Assertions.assertTrue(annotation.responses().length == 2);

        Assertions.assertEquals(200, annotation.responses()[0].responseCode());
        Assertions.assertEquals("When the capture started correctly", annotation.responses()[0].description());

        Assertions.assertEquals(400, annotation.responses()[1].responseCode());
        Assertions.assertEquals("When there are no media devices", annotation.responses()[1].description());
      }
    } catch (SecurityException e) {
      Assertions.fail();
    } catch (NoSuchMethodException e) {
      Assertions.fail();
    }
  }

  /**
   * This sample class simulates a annotated REST service class.
   */
  private final class TestServletSample {

    @SuppressWarnings("unused")
    @RestQuery(
        name = "something",
        description = "Starts a capture using the default devices as appropriate.",
        returnDescription = "A list of capture agent things",
        pathParameters = {
            @RestParameter(name = "location", description = "The room of the capture agent", isRequired = false,
                type = Type.STRING, defaultValue = "")
        },
        restParameters = {
            @RestParameter(name = "id", description = "The ID of the capture to start", isRequired = true,
                type = Type.STRING, defaultValue = "")
        },
        responses = {
            @RestResponse(responseCode = 200, description = "When the capture started correctly"),
            @RestResponse(responseCode = 400, description = "When there are no media devices")
        }
    )
    public int methodA() {
      return 0;
    }

  }
}
