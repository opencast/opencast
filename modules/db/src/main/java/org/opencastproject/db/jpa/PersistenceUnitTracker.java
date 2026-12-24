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
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.weaving.WeavingHook;
import org.osgi.util.tracker.BundleTracker;
import org.osgi.util.tracker.BundleTrackerCustomizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.Dictionary;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.persistence.EntityManagerFactory;
import javax.persistence.spi.PersistenceProvider;
import javax.persistence.spi.PersistenceUnitTransactionType;
import javax.sql.DataSource;

/**
 * Opencast's persistence unit container. It replaces Aries JPA and does what Opencast needs from it:
 *
 * <ul>
 * <li>It finds the persistence units of bundles with a {@code Meta-Persistence} header.</li>
 * <li>When such a bundle is resolved, it creates an {@link EntityManagerFactory} for each unit. The provider only
 * reads the metadata and registers its class transformer at this point, without accessing the database. Registering
 * the transformer before any class of the bundle can be loaded makes sure all entity classes get woven.</li>
 * <li>When the bundle is starting, it registers each factory as a service of the persistence bundle, with the
 * {@code osgi.unit.name} property. It unregisters them when the bundle is stopping.</li>
 * <li>When the bundle is unresolved (uninstalled, updated or refreshed), it closes the factories.</li>
 * </ul>
 *
 * <p>
 * Units use the data source of this bundle, whatever their {@code persistence.xml} names. Only
 * {@code RESOURCE_LOCAL} units with EclipseLink as provider are supported. A unit consists of the classes its
 * {@code persistence.xml} lists; unlike Aries JPA, the container doesn't scan bundles for unlisted entity classes.
 */
public final class PersistenceUnitTracker implements BundleTrackerCustomizer<PersistenceUnitTracker.PersistenceBundle> {

  private static final Logger logger = LoggerFactory.getLogger(PersistenceUnitTracker.class);

  /** The only supported persistence provider. */
  static final String ECLIPSELINK_PROVIDER = "org.eclipse.persistence.jpa.PersistenceProvider";

  static final String META_PERSISTENCE_HEADER = "Meta-Persistence";
  static final String DEFAULT_PERSISTENCE_XML = "META-INF/persistence.xml";

  /** Service properties as defined by the OSGi JPA service specification. */
  static final String JPA_UNIT_NAME = "osgi.unit.name";
  static final String JPA_UNIT_VERSION = "osgi.unit.version";
  static final String JPA_UNIT_PROVIDER = "osgi.unit.provider";

  private static final int TRACKED_STATES = Bundle.RESOLVED | Bundle.STARTING | Bundle.ACTIVE | Bundle.STOPPING;

  private final BundleContext context;
  private final DataSource dataSource;
  private final PersistenceProvider provider;
  private final JpaWeavingHook weavingHook = new JpaWeavingHook();
  private ServiceRegistration<WeavingHook> weavingHookRegistration;
  private BundleTracker<PersistenceBundle> tracker;

  /**
   * @param context
   *          the context of the bundle running the container
   * @param dataSource
   *          the data source for all persistence units
   */
  public PersistenceUnitTracker(BundleContext context, DataSource dataSource) {
    this(context, dataSource, new org.eclipse.persistence.jpa.PersistenceProvider());
  }

  PersistenceUnitTracker(BundleContext context, DataSource dataSource, PersistenceProvider provider) {
    this.context = context;
    this.dataSource = dataSource;
    this.provider = provider;
  }

  /** Starts tracking persistence bundles. */
  public synchronized void open() {
    weavingHookRegistration = context.registerService(WeavingHook.class, weavingHook, null);
    tracker = new BundleTracker<>(context, TRACKED_STATES, this);
    tracker.open();
  }

  /** Unregisters and closes all entity manager factories and stops tracking. */
  public synchronized void close() {
    if (tracker != null) {
      tracker.close();
      tracker = null;
    }
    if (weavingHookRegistration != null) {
      weavingHookRegistration.unregister();
      weavingHookRegistration = null;
    }
  }

  @Override
  public PersistenceBundle addingBundle(Bundle bundle, BundleEvent event) {
    if (bundle.getHeaders().get(META_PERSISTENCE_HEADER) == null) {
      return null;
    }
    PersistenceBundle persistenceBundle = new PersistenceBundle(bundle);
    persistenceBundle.createFactories();
    persistenceBundle.updateRegistrations();
    return persistenceBundle;
  }

  @Override
  public void modifiedBundle(Bundle bundle, BundleEvent event, PersistenceBundle persistenceBundle) {
    persistenceBundle.updateRegistrations();
  }

  @Override
  public void removedBundle(Bundle bundle, BundleEvent event, PersistenceBundle persistenceBundle) {
    persistenceBundle.closeFactories();
  }

  /** Reads all persistence units of a bundle. */
  static List<PersistenceUnitDescriptor> readPersistenceUnits(Bundle bundle) throws IOException {
    Set<String> locations = new LinkedHashSet<>();
    locations.add(DEFAULT_PERSISTENCE_XML);
    String header = bundle.getHeaders().get(META_PERSISTENCE_HEADER);
    if (header != null) {
      for (String entry : header.split(",")) {
        String location = entry.trim().replaceFirst("^/+", "");
        if (!location.isEmpty()) {
          locations.add(location);
        }
      }
    }

    List<PersistenceUnitDescriptor> units = new ArrayList<>();
    for (String location : locations) {
      if (location.contains("!/")) {
        logger.warn("Bundle {} lists persistence descriptor {} in an embedded jar, which is not supported",
            bundle.getSymbolicName(), location);
        continue;
      }
      URL url = bundle.getEntry(location);
      if (url == null) {
        continue;
      }
      try (InputStream in = url.openStream()) {
        units.addAll(PersistenceXmlParser.parse(in));
      } catch (IOException e) {
        throw new IOException("Unable to read " + location, e);
      }
    }
    return units;
  }

  /** Checks whether this container can handle a unit, returning the reason if not. */
  String unsupportedReason(PersistenceUnitDescriptor unit) {
    if (unit.getTransactionType() != PersistenceUnitTransactionType.RESOURCE_LOCAL) {
      return "transaction type " + unit.getTransactionType() + " is not supported, only RESOURCE_LOCAL";
    }
    String providerName = unit.getProviderClassName();
    if (providerName != null && !providerName.equals(ECLIPSELINK_PROVIDER)) {
      return "provider " + providerName + " is not available, only " + ECLIPSELINK_PROVIDER;
    }
    return null;
  }

  /** The persistence units of one bundle. */
  final class PersistenceBundle {

    private final Bundle bundle;
    private final List<Unit> units = new ArrayList<>();

    PersistenceBundle(Bundle bundle) {
      this.bundle = bundle;
    }

    synchronized void createFactories() {
      List<PersistenceUnitDescriptor> descriptors;
      try {
        descriptors = readPersistenceUnits(bundle);
      } catch (IOException | RuntimeException e) {
        logger.error("Unable to read the persistence units of bundle {}", bundle.getSymbolicName(), e);
        return;
      }

      for (PersistenceUnitDescriptor descriptor : descriptors) {
        String reason = unsupportedReason(descriptor);
        if (reason != null) {
          logger.error("Ignoring persistence unit {} of bundle {}: {}", descriptor.getName(),
              bundle.getSymbolicName(), reason);
          continue;
        }
        if (descriptor.getProviderClassName() == null) {
          descriptor.setProviderClassName(ECLIPSELINK_PROVIDER);
        }

        BundlePersistenceUnitInfo info = new BundlePersistenceUnitInfo(bundle, descriptor, dataSource,
            provider.getClass().getClassLoader(), weavingHook);
        try {
          Map<String, Object> properties = new HashMap<>();
          descriptor.getProperties().forEach((key, value) -> properties.put((String) key, value));
          EntityManagerFactory factory = provider.createContainerEntityManagerFactory(info, properties);
          units.add(new Unit(info, factory));
        } catch (RuntimeException e) {
          info.removeTransformers();
          logger.error("Unable to create persistence unit {} of bundle {}", descriptor.getName(),
              bundle.getSymbolicName(), e);
        }
      }
    }

    /** Registers the factories while the bundle is starting or active, unregisters them otherwise. */
    synchronized void updateRegistrations() {
      boolean shouldBeRegistered = (bundle.getState() & (Bundle.STARTING | Bundle.ACTIVE)) != 0;
      for (Unit unit : units) {
        if (shouldBeRegistered) {
          unit.register();
        } else {
          unit.unregister();
        }
      }
    }

    synchronized void closeFactories() {
      for (Unit unit : units) {
        unit.unregister();
        unit.close();
      }
      units.clear();
    }
  }

  /** One persistence unit with its factory and service registration. */
  private static final class Unit {

    private final BundlePersistenceUnitInfo info;
    private final EntityManagerFactory factory;
    private ServiceRegistration<EntityManagerFactory> registration;

    Unit(BundlePersistenceUnitInfo info, EntityManagerFactory factory) {
      this.info = info;
      this.factory = factory;
    }

    void register() {
      if (registration != null) {
        return;
      }
      Bundle bundle = info.getBundle();
      String name = info.getPersistenceUnitName();
      Dictionary<String, Object> properties = new Hashtable<>();
      info.getProperties().forEach((key, value) -> properties.put((String) key, value));
      properties.put(PersistenceUnitTransactionType.class.getName(), info.getTransactionType());
      properties.put(JPA_UNIT_NAME, name);
      properties.put(JPA_UNIT_VERSION, bundle.getVersion().toString());
      properties.put(JPA_UNIT_PROVIDER, info.getPersistenceProviderClassName());
      try {
        // Register through the persistence bundle, so that the service belongs to it
        registration = bundle.getBundleContext().registerService(EntityManagerFactory.class,
            closeIgnoringProxy(factory, name), properties);
        logger.info("Registered persistence unit {} of bundle {} (weaving {})", name, bundle.getSymbolicName(),
            info.hasTransformers() ? "enabled" : "disabled");
      } catch (RuntimeException e) {
        logger.error("Unable to register persistence unit {} of bundle {}", name, bundle.getSymbolicName(), e);
      }
    }

    void unregister() {
      if (registration == null) {
        return;
      }
      try {
        registration.unregister();
      } catch (IllegalStateException e) {
        // Already unregistered by the framework
      }
      registration = null;
      logger.debug("Unregistered persistence unit {} of bundle {}", info.getPersistenceUnitName(),
          info.getBundle().getSymbolicName());
    }

    void close() {
      try {
        if (factory.isOpen()) {
          factory.close();
        }
      } catch (RuntimeException e) {
        logger.warn("Error closing persistence unit {} of bundle {}", info.getPersistenceUnitName(),
            info.getBundle().getSymbolicName(), e);
      } finally {
        info.removeTransformers();
      }
    }
  }

  /**
   * Wraps a factory so that {@code close()} does nothing. Services share the factory, and the container closes it
   * when the bundle goes away. Aries JPA does the same, and some Opencast services call {@code close()} when they
   * are deactivated.
   */
  static EntityManagerFactory closeIgnoringProxy(EntityManagerFactory factory, String unitName) {
    InvocationHandler handler = (Object proxy, Method method, Object[] args) -> {
      switch (method.getName()) {
        case "close":
          if (method.getParameterCount() == 0) {
            return null;
          }
          break;
        case "equals":
          if (method.getParameterCount() == 1) {
            return proxy == args[0];
          }
          break;
        case "hashCode":
          if (method.getParameterCount() == 0) {
            return System.identityHashCode(proxy);
          }
          break;
        case "toString":
          if (method.getParameterCount() == 0) {
            return "EntityManagerFactory of persistence unit " + unitName;
          }
          break;
        default:
          break;
      }
      try {
        return method.invoke(factory, args);
      } catch (InvocationTargetException e) {
        throw e.getCause();
      }
    };
    return (EntityManagerFactory) Proxy.newProxyInstance(PersistenceUnitTracker.class.getClassLoader(),
        new Class<?>[] { EntityManagerFactory.class }, handler);
  }
}
