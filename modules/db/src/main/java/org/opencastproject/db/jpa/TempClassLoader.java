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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

/**
 * The temporary class loader of {@link javax.persistence.spi.PersistenceUnitInfo#getNewTempClassLoader()}.
 *
 * <p>
 * EclipseLink uses it to inspect entity classes before they are loaded for real, so that they can still be woven.
 * Classes contained in the persistence bundle itself are therefore defined by this loader from their bytes, without
 * loading them through the bundle's class loader. Everything else is delegated to the parent.
 */
final class TempClassLoader extends ClassLoader {

  static {
    ClassLoader.registerAsParallelCapable();
  }

  private final Bundle bundle;

  /**
   * @param bundle
   *          the persistence bundle
   * @param parent
   *          the class loader for everything that is not contained in the persistence bundle
   */
  TempClassLoader(Bundle bundle, ClassLoader parent) {
    super(parent);
    this.bundle = bundle;
  }

  @Override
  protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
    synchronized (getClassLoadingLock(name)) {
      Class<?> c = findLoadedClass(name);
      if (c == null) {
        URL entry = name.startsWith("java.") ? null : bundle.getEntry(name.replace('.', '/') + ".class");
        c = entry == null ? getParent().loadClass(name) : define(name, entry);
      }
      if (resolve) {
        resolveClass(c);
      }
      return c;
    }
  }

  private Class<?> define(String name, URL entry) throws ClassNotFoundException {
    byte[] bytes;
    try (InputStream in = entry.openStream()) {
      bytes = in.readAllBytes();
    } catch (IOException e) {
      throw new ClassNotFoundException(name, e);
    }
    return defineClass(name, bytes, 0, bytes.length);
  }

  @Override
  public URL getResource(String name) {
    URL entry = bundle.getEntry(name);
    return entry != null ? entry : getParent().getResource(name);
  }
}
