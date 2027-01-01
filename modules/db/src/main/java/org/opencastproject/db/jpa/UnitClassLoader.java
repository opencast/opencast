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

/**
 * The class loader EclipseLink gets for a persistence unit: the persistence bundle's class loader first, then
 * EclipseLink's own. EclipseLink loads some of its own classes (database platforms, loggers, …) by name through the
 * unit's class loader, and persistence bundles don't import those packages.
 */
final class UnitClassLoader extends ClassLoader {

  static {
    ClassLoader.registerAsParallelCapable();
  }

  private final ClassLoader providerClassLoader;

  /**
   * @param bundleClassLoader
   *          the persistence bundle's class loader, asked first
   * @param providerClassLoader
   *          the class loader of the persistence provider, asked if the bundle cannot load a class
   */
  UnitClassLoader(ClassLoader bundleClassLoader, ClassLoader providerClassLoader) {
    super(bundleClassLoader);
    this.providerClassLoader = providerClassLoader;
  }

  @Override
  protected Class<?> findClass(String name) throws ClassNotFoundException {
    return providerClassLoader.loadClass(name);
  }
}
