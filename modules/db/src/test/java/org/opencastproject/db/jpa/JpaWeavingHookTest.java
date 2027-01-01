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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.hooks.weaving.WeavingException;
import org.osgi.framework.hooks.weaving.WovenClass;
import org.osgi.framework.wiring.BundleWiring;

import java.util.ArrayList;
import java.util.List;

import javax.persistence.spi.ClassTransformer;

public class JpaWeavingHookTest {

  private static final byte[] ORIGINAL = { 1, 2, 3 };
  private static final byte[] WOVEN = { 4, 5, 6 };

  private Bundle bundle;
  private Bundle otherBundle;
  private JpaWeavingHook hook;

  @BeforeEach
  public void setUp() {
    bundle = EasyMock.createNiceMock(Bundle.class);
    otherBundle = EasyMock.createNiceMock(Bundle.class);
    EasyMock.replay(bundle, otherBundle);
    hook = new JpaWeavingHook();
  }

  /** A woven class of the given bundle that records the bytes it gets. */
  private static final class Woven {
    private final List<String> dynamicImports = new ArrayList<>();
    private byte[] bytes = ORIGINAL;
    private final WovenClass wovenClass;

    Woven(Bundle bundle) {
      BundleWiring wiring = EasyMock.createNiceMock(BundleWiring.class);
      EasyMock.expect(wiring.getBundle()).andReturn(bundle).anyTimes();
      EasyMock.expect(wiring.getClassLoader()).andReturn(JpaWeavingHookTest.class.getClassLoader()).anyTimes();
      wovenClass = EasyMock.createNiceMock(WovenClass.class);
      EasyMock.expect(wovenClass.getBundleWiring()).andReturn(wiring).anyTimes();
      EasyMock.expect(wovenClass.getClassName()).andReturn("org.opencastproject.test.A").anyTimes();
      EasyMock.expect(wovenClass.getBytes()).andAnswer(() -> bytes).anyTimes();
      wovenClass.setBytes(EasyMock.anyObject(byte[].class));
      EasyMock.expectLastCall().andAnswer(() -> {
        bytes = (byte[]) EasyMock.getCurrentArguments()[0];
        return null;
      }).anyTimes();
      EasyMock.expect(wovenClass.getDynamicImports()).andReturn(dynamicImports).anyTimes();
      EasyMock.replay(wiring, wovenClass);
    }
  }

  @Test
  public void testWeaving() {
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> WOVEN);
    Woven woven = new Woven(bundle);
    hook.weave(woven.wovenClass);
    assertArrayEquals(WOVEN, woven.bytes);
    assertEquals(List.of(JpaWeavingHook.WOVEN_CLASS_IMPORT), woven.dynamicImports);
  }

  @Test
  public void testUnchangedClass() {
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> null);
    Woven woven = new Woven(bundle);
    hook.weave(woven.wovenClass);
    assertArrayEquals(ORIGINAL, woven.bytes);
    assertTrue(woven.dynamicImports.isEmpty());
  }

  @Test
  public void testFirstChangingTransformerWins() {
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> null);
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> WOVEN);
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> new byte[] { 7 });
    Woven woven = new Woven(bundle);
    hook.weave(woven.wovenClass);
    assertArrayEquals(WOVEN, woven.bytes);
  }

  @Test
  public void testOnlyClassesOfTheBundleAreWoven() {
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> WOVEN);
    Woven woven = new Woven(otherBundle);
    hook.weave(woven.wovenClass);
    assertArrayEquals(ORIGINAL, woven.bytes);
  }

  @Test
  public void testRemovedTransformer() {
    ClassTransformer transformer = (loader, name, redefined, domain, bytes) -> WOVEN;
    hook.addTransformer(bundle, transformer);
    hook.removeTransformer(bundle, transformer);
    Woven woven = new Woven(bundle);
    hook.weave(woven.wovenClass);
    assertArrayEquals(ORIGINAL, woven.bytes);
  }

  @Test
  public void testFailingTransformer() {
    hook.addTransformer(bundle, (loader, name, redefined, domain, bytes) -> {
      throw new IllegalStateException("broken");
    });
    assertThrows(WeavingException.class, () -> hook.weave(new Woven(bundle).wovenClass));
  }
}
