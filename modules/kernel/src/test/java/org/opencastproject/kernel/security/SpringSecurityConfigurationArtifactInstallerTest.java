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

package org.opencastproject.kernel.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.xml.DefaultNamespaceHandlerResolver;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.security.config.SecurityNamespaceHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class SpringSecurityConfigurationArtifactInstallerTest {

  private static final String[] SCHEMAS = {
      "http://www.springframework.org/schema/beans/spring-beans.xsd",
      "https://www.springframework.org/schema/beans/spring-beans.xsd",
      "http://www.springframework.org/schema/security/spring-security.xsd",
      "https://www.springframework.org/schema/security/spring-security.xsd",
  };

  /** Records every request and fails it, standing in for the download from springframework.org. */
  private static final class FailingResolver implements EntityResolver {
    private final List<String> requested = new ArrayList<>();

    @Override
    public InputSource resolveEntity(String publicId, String systemId) {
      requested.add(systemId);
      throw new IllegalStateException("Tried to resolve " + systemId + " remotely");
    }
  }

  @Test
  public void testSpringSchemasAreResolvedLocally() throws Exception {
    FailingResolver fallback = new FailingResolver();
    EntityResolver resolver = SpringSecurityConfigurationArtifactInstaller.createEntityResolver(fallback);
    for (String schema : SCHEMAS) {
      InputSource source = resolver.resolveEntity(null, schema);
      assertNotNull(source, schema);
      assertNotNull(source.getByteStream(), schema);
    }
    assertTrue(fallback.requested.isEmpty());
  }

  @Test
  public void testUnknownEntitiesUseFallback() throws Exception {
    InputSource expected = new InputSource();
    EntityResolver resolver = SpringSecurityConfigurationArtifactInstaller.createEntityResolver(
        (publicId, systemId) -> expected);
    assertSame(expected, resolver.resolveEntity(null, "https://example.org/unknown.xsd"));
  }

  @Test
  public void testDefaultConfigurationParsesWithoutDownloads() {
    FailingResolver fallback = new FailingResolver();
    GenericApplicationContext context = new GenericApplicationContext();
    XmlBeanDefinitionReader reader = new XmlBeanDefinitionReader(context);
    reader.setNamespaceHandlerResolver(
        new DefaultNamespaceHandlerResolver(SecurityNamespaceHandler.class.getClassLoader()));
    reader.setEntityResolver(SpringSecurityConfigurationArtifactInstaller.createEntityResolver(fallback));

    File config = new File("../../etc/security/mh_default_org.xml");
    int count = reader.loadBeanDefinitions(new FileSystemResource(config));

    assertTrue(count > 0);
    assertEquals(List.of(), fallback.requested);
  }
}
