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

import org.osgi.framework.Bundle;
import org.osgi.framework.hooks.weaving.WeavingException;
import org.osgi.framework.hooks.weaving.WeavingHook;
import org.osgi.framework.hooks.weaving.WovenClass;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.persistence.spi.ClassTransformer;

/**
 * Hands classes of persistence bundles to the class transformers the persistence provider registered for them, so
 * that entity classes get woven when they are loaded.
 */
final class JpaWeavingHook implements WeavingHook {

  /** Woven classes refer to EclipseLink classes the persistence bundles don't import. */
  static final String WOVEN_CLASS_IMPORT = "org.eclipse.persistence.*";

  private final Map<Bundle, List<ClassTransformer>> transformers = new ConcurrentHashMap<>();

  void addTransformer(Bundle bundle, ClassTransformer transformer) {
    transformers.computeIfAbsent(bundle, b -> new CopyOnWriteArrayList<>()).add(transformer);
  }

  void removeTransformer(Bundle bundle, ClassTransformer transformer) {
    transformers.computeIfPresent(bundle, (b, list) -> {
      list.remove(transformer);
      return list.isEmpty() ? null : list;
    });
  }

  @Override
  public void weave(WovenClass wovenClass) {
    // Called for every class loaded in the framework, so the common case must be cheap
    Bundle bundle = wovenClass.getBundleWiring().getBundle();
    List<ClassTransformer> bundleTransformers = transformers.get(bundle);
    if (bundleTransformers == null) {
      return;
    }
    for (ClassTransformer transformer : bundleTransformers) {
      byte[] woven;
      try {
        woven = transformer.transform(wovenClass.getBundleWiring().getClassLoader(), wovenClass.getClassName(),
            wovenClass.getDefinedClass(), wovenClass.getProtectionDomain(), wovenClass.getBytes());
      } catch (Exception e) {
        throw new WeavingException(String.format("Unable to weave class %s of bundle %s",
            wovenClass.getClassName(), bundle.getSymbolicName()), e);
      }
      if (woven != null) {
        wovenClass.setBytes(woven);
        wovenClass.getDynamicImports().add(WOVEN_CLASS_IMPORT);
        return;
      }
    }
  }
}
