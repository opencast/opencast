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
import org.osgi.framework.wiring.BundleWiring;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import javax.persistence.SharedCacheMode;
import javax.persistence.ValidationMode;
import javax.persistence.spi.ClassTransformer;
import javax.persistence.spi.PersistenceUnitInfo;
import javax.persistence.spi.PersistenceUnitTransactionType;
import javax.sql.DataSource;

/** The {@link PersistenceUnitInfo} for one persistence unit of one bundle, handed to EclipseLink. */
final class BundlePersistenceUnitInfo implements PersistenceUnitInfo {

  private final Bundle bundle;
  private final PersistenceUnitDescriptor descriptor;
  private final DataSource dataSource;
  private final JpaWeavingHook weavingHook;
  private final ClassLoader classLoader;
  private final List<ClassTransformer> transformers = new ArrayList<>();

  /**
   * @param bundle
   *          the persistence bundle, which must be resolved
   * @param descriptor
   *          the parsed persistence unit
   * @param dataSource
   *          the data source for the unit
   * @param providerClassLoader
   *          the persistence provider's class loader
   * @param weavingHook
   *          where to register class transformers
   */
  BundlePersistenceUnitInfo(Bundle bundle, PersistenceUnitDescriptor descriptor, DataSource dataSource,
      ClassLoader providerClassLoader, JpaWeavingHook weavingHook) {
    this.bundle = bundle;
    this.descriptor = descriptor;
    this.dataSource = dataSource;
    this.weavingHook = weavingHook;
    this.classLoader = new UnitClassLoader(bundle.adapt(BundleWiring.class).getClassLoader(), providerClassLoader);
  }

  Bundle getBundle() {
    return bundle;
  }

  /** Whether the provider registered a class transformer, i.e. whether entity classes get woven. */
  synchronized boolean hasTransformers() {
    return !transformers.isEmpty();
  }

  /** Removes the transformers this unit registered with the weaving hook. */
  synchronized void removeTransformers() {
    for (ClassTransformer transformer : transformers) {
      weavingHook.removeTransformer(bundle, transformer);
    }
    transformers.clear();
  }

  @Override
  public synchronized void addTransformer(ClassTransformer transformer) {
    transformers.add(transformer);
    weavingHook.addTransformer(bundle, transformer);
  }

  @Override
  public String getPersistenceUnitName() {
    return descriptor.getName();
  }

  @Override
  public String getPersistenceProviderClassName() {
    return descriptor.getProviderClassName();
  }

  @Override
  public PersistenceUnitTransactionType getTransactionType() {
    return descriptor.getTransactionType();
  }

  @Override
  public DataSource getJtaDataSource() {
    return null;
  }

  @Override
  public DataSource getNonJtaDataSource() {
    return dataSource;
  }

  @Override
  public List<String> getMappingFileNames() {
    return descriptor.getMappingFileNames();
  }

  @Override
  public List<URL> getJarFileUrls() {
    List<URL> urls = new ArrayList<>();
    for (String name : descriptor.getJarFileNames()) {
      URL url = bundle.getEntry(name);
      if (url != null) {
        urls.add(url);
      }
    }
    return urls;
  }

  @Override
  public URL getPersistenceUnitRootUrl() {
    return bundle.getResource("/");
  }

  @Override
  public List<String> getManagedClassNames() {
    return descriptor.getClassNames();
  }

  /**
   * Always true: a unit consists of the classes its {@code persistence.xml} lists. Bundles are not scanned for
   * further annotated classes.
   */
  @Override
  public boolean excludeUnlistedClasses() {
    return true;
  }

  @Override
  public SharedCacheMode getSharedCacheMode() {
    return descriptor.getSharedCacheMode();
  }

  @Override
  public ValidationMode getValidationMode() {
    return descriptor.getValidationMode();
  }

  @Override
  public Properties getProperties() {
    return descriptor.getProperties();
  }

  @Override
  public String getPersistenceXMLSchemaVersion() {
    return descriptor.getSchemaVersion();
  }

  @Override
  public ClassLoader getClassLoader() {
    return classLoader;
  }

  @Override
  public ClassLoader getNewTempClassLoader() {
    return new TempClassLoader(bundle, classLoader);
  }
}
