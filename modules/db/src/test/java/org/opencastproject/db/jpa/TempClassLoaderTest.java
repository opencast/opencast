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

package org.opencastproject.db.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;

import java.net.URL;

public class TempClassLoaderTest {

  /** A bundle that contains only {@link TestEntity}. */
  private static Bundle bundleWithTestEntity() {
    String entry = TestEntity.class.getName().replace('.', '/') + ".class";
    URL url = TestEntity.class.getResource("TestEntity.class");
    Bundle bundle = EasyMock.createNiceMock(Bundle.class);
    EasyMock.expect(bundle.getEntry(entry)).andReturn(url).anyTimes();
    EasyMock.replay(bundle);
    return bundle;
  }

  @Test
  public void testBundleClassesAreDefinedByTheTempLoader() throws Exception {
    TempClassLoader loader = new TempClassLoader(bundleWithTestEntity(), getClass().getClassLoader());
    Class<?> type = loader.loadClass(TestEntity.class.getName());
    assertNotSame(TestEntity.class, type);
    assertSame(loader, type.getClassLoader());
    assertEquals(TestEntity.class.getName(), type.getName());
    // Loading again gives the same class
    assertSame(type, loader.loadClass(TestEntity.class.getName()));
    // The annotation types come from the parent
    assertSame(javax.persistence.Entity.class, type.getAnnotation(javax.persistence.Entity.class).annotationType());
  }

  @Test
  public void testOtherClassesAreDelegated() throws Exception {
    TempClassLoader loader = new TempClassLoader(bundleWithTestEntity(), getClass().getClassLoader());
    assertSame(TestEmbeddable.class, loader.loadClass(TestEmbeddable.class.getName()));
    assertSame(String.class, loader.loadClass(String.class.getName()));
  }

  @Test
  public void testResources() {
    TempClassLoader loader = new TempClassLoader(bundleWithTestEntity(), getClass().getClassLoader());
    assertEquals(TestEntity.class.getResource("TestEntity.class"),
        loader.getResource(TestEntity.class.getName().replace('.', '/') + ".class"));
    assertEquals(getClass().getResource("TestEmbeddable.class"),
        loader.getResource(TestEmbeddable.class.getName().replace('.', '/') + ".class"));
  }
}
