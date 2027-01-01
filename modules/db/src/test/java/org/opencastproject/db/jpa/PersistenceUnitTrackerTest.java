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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.Version;
import org.osgi.framework.wiring.BundleWiring;

import java.util.Dictionary;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

import javax.persistence.EntityManagerFactory;
import javax.persistence.spi.PersistenceProvider;
import javax.persistence.spi.PersistenceUnitInfo;
import javax.persistence.spi.PersistenceUnitTransactionType;
import javax.persistence.spi.ProviderUtil;
import javax.sql.DataSource;

public class PersistenceUnitTrackerTest {

  private static final String ENTITY_RESOURCE = TestEntity.class.getName().replace('.', '/') + ".class";

  private DataSource dataSource;
  private RecordingProvider provider;
  private PersistenceUnitTracker tracker;

  /** A provider that records the unit info, registers a transformer and returns a mock factory. */
  private static final class RecordingProvider implements PersistenceProvider {
    private PersistenceUnitInfo info;
    private EntityManagerFactory factory;

    @Override
    public EntityManagerFactory createContainerEntityManagerFactory(PersistenceUnitInfo info, Map map) {
      this.info = info;
      info.addTransformer((loader, name, redefined, domain, bytes) -> null);
      factory = EasyMock.createMock(EntityManagerFactory.class);
      EasyMock.expect(factory.isOpen()).andReturn(true).anyTimes();
      factory.close();
      EasyMock.expectLastCall().once();
      EasyMock.replay(factory);
      return factory;
    }

    @Override
    public EntityManagerFactory createEntityManagerFactory(String emName, Map map) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void generateSchema(PersistenceUnitInfo info, Map map) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean generateSchema(String persistenceUnitName, Map map) {
      throw new UnsupportedOperationException();
    }

    @Override
    public ProviderUtil getProviderUtil() {
      throw new UnsupportedOperationException();
    }
  }

  @BeforeEach
  public void setUp() {
    dataSource = EasyMock.createNiceMock(DataSource.class);
    EasyMock.replay(dataSource);
    provider = new RecordingProvider();
    BundleContext context = EasyMock.createNiceMock(BundleContext.class);
    EasyMock.replay(context);
    tracker = new PersistenceUnitTracker(context, dataSource, provider);
  }

  /** A persistence bundle with one persistence.xml and {@link TestEntity} as its only class. */
  private Bundle persistenceBundle(String persistenceXml, int[] state, BundleContext context) {
    Dictionary<String, String> headers = new Hashtable<>();
    headers.put(PersistenceUnitTracker.META_PERSISTENCE_HEADER, "META-INF/persistence.xml, /META-INF/missing.xml");
    BundleWiring wiring = EasyMock.createNiceMock(BundleWiring.class);
    EasyMock.expect(wiring.getClassLoader()).andReturn(getClass().getClassLoader()).anyTimes();
    EasyMock.expect(wiring.listResources("/", "*.class",
        BundleWiring.LISTRESOURCES_LOCAL | BundleWiring.LISTRESOURCES_RECURSE))
        .andReturn(List.of(ENTITY_RESOURCE)).anyTimes();
    Bundle bundle = EasyMock.createNiceMock(Bundle.class);
    EasyMock.expect(bundle.getHeaders()).andReturn(headers).anyTimes();
    EasyMock.expect(bundle.getSymbolicName()).andReturn("org.opencastproject.test").anyTimes();
    EasyMock.expect(bundle.getVersion()).andReturn(new Version(22, 0, 0)).anyTimes();
    EasyMock.expect(bundle.getEntry("META-INF/persistence.xml"))
        .andReturn(getClass().getResource(persistenceXml)).anyTimes();
    EasyMock.expect(bundle.getEntry(ENTITY_RESOURCE)).andReturn(TestEntity.class.getResource("TestEntity.class"))
        .anyTimes();
    EasyMock.expect(bundle.adapt(BundleWiring.class)).andReturn(wiring).anyTimes();
    EasyMock.expect(bundle.getState()).andAnswer(() -> state[0]).anyTimes();
    EasyMock.expect(bundle.getBundleContext()).andReturn(context).anyTimes();
    EasyMock.replay(wiring, bundle);
    return bundle;
  }

  @Test
  public void testLifecycle() {
    int[] state = { Bundle.RESOLVED };
    Capture<Dictionary<String, ?>> properties = Capture.newInstance();
    Capture<EntityManagerFactory> service = Capture.newInstance();
    ServiceRegistration<EntityManagerFactory> registration = EasyMock.createMock(ServiceRegistration.class);
    registration.unregister();
    EasyMock.expectLastCall().once();
    BundleContext context = EasyMock.createMock(BundleContext.class);
    EasyMock.expect(context.registerService(EasyMock.eq(EntityManagerFactory.class), EasyMock.capture(service),
        EasyMock.capture(properties))).andReturn(registration).once();
    EasyMock.replay(registration, context);
    Bundle bundle = persistenceBundle("persistence-jakarta.xml", state, context);

    // Resolved: the factory is created, but not registered
    PersistenceUnitTracker.PersistenceBundle tracked = tracker.addingBundle(bundle, null);
    assertNotNull(tracked);
    PersistenceUnitInfo info = provider.info;
    assertNotNull(info);
    assertEquals("org.opencastproject.test.jakarta", info.getPersistenceUnitName());
    assertEquals("org.eclipse.persistence.jpa.PersistenceProvider", info.getPersistenceProviderClassName());
    assertEquals(PersistenceUnitTransactionType.RESOURCE_LOCAL, info.getTransactionType());
    assertEquals(dataSource, info.getNonJtaDataSource());
    assertNull(info.getJtaDataSource());
    // Only the listed classes, even though the bundle contains another entity class
    assertEquals(List.of("org.opencastproject.test.A"), info.getManagedClassNames());
    assertTrue(info.excludeUnlistedClasses());
    assertTrue(((BundlePersistenceUnitInfo) info).hasTransformers());
    assertFalse(properties.hasCaptured());

    // Starting: registered
    state[0] = Bundle.STARTING;
    tracker.modifiedBundle(bundle, null, tracked);
    state[0] = Bundle.ACTIVE;
    tracker.modifiedBundle(bundle, null, tracked);
    assertTrue(properties.hasCaptured());
    assertEquals("org.opencastproject.test.jakarta", properties.getValue().get("osgi.unit.name"));
    assertEquals("org.eclipse.persistence.jpa.PersistenceProvider", properties.getValue().get("osgi.unit.provider"));
    assertEquals("22.0.0", properties.getValue().get("osgi.unit.version"));

    // Services must not be able to close the shared factory
    service.getValue().close();

    // Stopping: unregistered
    state[0] = Bundle.STOPPING;
    tracker.modifiedBundle(bundle, null, tracked);
    EasyMock.verify(registration);

    // Unresolved: closed, transformers removed
    state[0] = Bundle.INSTALLED;
    tracker.removedBundle(bundle, null, tracked);
    EasyMock.verify(provider.factory);
    assertFalse(((BundlePersistenceUnitInfo) info).hasTransformers());
  }

  @Test
  public void testBundleWithoutPersistenceUnits() {
    Bundle bundle = EasyMock.createNiceMock(Bundle.class);
    EasyMock.expect(bundle.getHeaders()).andReturn(new Hashtable<>()).anyTimes();
    EasyMock.replay(bundle);
    assertNull(tracker.addingBundle(bundle, null));
    assertNull(provider.info);
  }

  @Test
  public void testUnsupportedUnitsAreSkipped() {
    Bundle bundle = persistenceBundle("persistence-full.xml", new int[] { Bundle.RESOLVED }, null);
    tracker.addingBundle(bundle, null);
    // The first and second unit are created, the third uses JTA
    assertEquals("org.opencastproject.test.second", provider.info.getPersistenceUnitName());
    assertTrue(provider.info.getManagedClassNames().isEmpty());
  }

  @Test
  public void testReadPersistenceUnits() throws Exception {
    Bundle bundle = persistenceBundle("persistence-full.xml", new int[] { Bundle.RESOLVED }, null);
    assertEquals(3, PersistenceUnitTracker.readPersistenceUnits(bundle).size());
  }

  @Test
  public void testUnsupportedReason() throws Exception {
    Bundle bundle = persistenceBundle("persistence-full.xml", new int[] { Bundle.RESOLVED }, null);
    List<PersistenceUnitDescriptor> units = PersistenceUnitTracker.readPersistenceUnits(bundle);
    assertNull(tracker.unsupportedReason(units.get(0)));
    assertNull(tracker.unsupportedReason(units.get(1)));
    assertNotNull(tracker.unsupportedReason(units.get(2)));
    units.get(1).setProviderClassName("org.hibernate.jpa.HibernatePersistenceProvider");
    assertNotNull(tracker.unsupportedReason(units.get(1)));
  }

  @Test
  public void testCloseIgnoringProxy() {
    EntityManagerFactory factory = EasyMock.createMock(EntityManagerFactory.class);
    EasyMock.expect(factory.isOpen()).andReturn(true).once();
    EasyMock.replay(factory);
    EntityManagerFactory proxy = PersistenceUnitTracker.closeIgnoringProxy(factory, "unit");
    proxy.close();
    assertTrue(proxy.isOpen());
    assertEquals(proxy, proxy);
    assertNotEquals(proxy, factory);
    assertEquals(System.identityHashCode(proxy), proxy.hashCode());
    assertTrue(proxy.toString().contains("unit"));
    EasyMock.verify(factory);
  }
}
