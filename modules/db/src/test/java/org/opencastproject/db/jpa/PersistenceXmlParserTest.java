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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.persistence.SharedCacheMode;
import javax.persistence.ValidationMode;
import javax.persistence.spi.PersistenceUnitTransactionType;

public class PersistenceXmlParserTest {

  private static List<PersistenceUnitDescriptor> parse(String resource) throws IOException {
    try (InputStream in = PersistenceXmlParserTest.class.getResourceAsStream(resource)) {
      assertNotNull(in, resource);
      return PersistenceXmlParser.parse(in);
    }
  }

  @Test
  public void testAllElements() throws Exception {
    List<PersistenceUnitDescriptor> units = parse("persistence-full.xml");
    assertEquals(3, units.size());

    PersistenceUnitDescriptor unit = units.get(0);
    assertEquals("org.opencastproject.test.first", unit.getName());
    assertEquals("2.2", unit.getSchemaVersion());
    assertEquals(PersistenceUnitTransactionType.RESOURCE_LOCAL, unit.getTransactionType());
    assertEquals("org.eclipse.persistence.jpa.PersistenceProvider", unit.getProviderClassName());
    assertEquals("osgi:service/javax.sql.DataSource/(osgi.jndi.service.name=jdbc/opencast)",
        unit.getNonJtaDataSourceName());
    assertNull(unit.getJtaDataSourceName());
    assertEquals(List.of("META-INF/orm.xml"), unit.getMappingFileNames());
    assertEquals(List.of("lib/entities.jar"), unit.getJarFileNames());
    assertEquals(List.of("org.opencastproject.test.B", "org.opencastproject.test.A"), unit.getClassNames());
    assertEquals(SharedCacheMode.NONE, unit.getSharedCacheMode());
    assertEquals(ValidationMode.CALLBACK, unit.getValidationMode());
    assertEquals(2, unit.getProperties().size());
    assertEquals("create-tables", unit.getProperties().getProperty("eclipselink.ddl-generation"));
    assertEquals("JavaLogger", unit.getProperties().getProperty("eclipselink.logging.logger"));
  }

  @Test
  public void testDefaults() throws Exception {
    PersistenceUnitDescriptor unit = parse("persistence-full.xml").get(1);
    assertEquals("org.opencastproject.test.second", unit.getName());
    assertEquals(PersistenceUnitTransactionType.RESOURCE_LOCAL, unit.getTransactionType());
    assertNull(unit.getProviderClassName());
    assertEquals("jdbc/other", unit.getJtaDataSourceName());
    assertNull(unit.getNonJtaDataSourceName());
    assertTrue(unit.getClassNames().isEmpty());
    assertEquals(SharedCacheMode.UNSPECIFIED, unit.getSharedCacheMode());
    assertEquals(ValidationMode.NONE, unit.getValidationMode());
    assertTrue(unit.getProperties().isEmpty());

    assertEquals(PersistenceUnitTransactionType.JTA, parse("persistence-full.xml").get(2).getTransactionType());
  }

  @Test
  public void testJakartaNamespace() throws Exception {
    List<PersistenceUnitDescriptor> units = parse("persistence-jakarta.xml");
    assertEquals(1, units.size());
    assertEquals("org.opencastproject.test.jakarta", units.get(0).getName());
    assertEquals(List.of("org.opencastproject.test.A"), units.get(0).getClassNames());
  }

  @Test
  public void testInvalidFiles() {
    assertThrows(IOException.class, () -> parse("persistence-doctype.xml"));
    assertThrows(IOException.class, () -> parse("persistence-invalid-transaction-type.xml"));
    assertThrows(IOException.class, () -> parse("not-persistence.xml"));
  }

  /** Opencast's persistence.xml files, one per module. */
  private static List<Path> opencastPersistenceXmlFiles() throws IOException {
    List<Path> files = new ArrayList<>();
    try (DirectoryStream<Path> modules = Files.newDirectoryStream(Paths.get("..").toAbsolutePath().normalize())) {
      for (Path module : modules) {
        Path file = module.resolve("src/main/resources/META-INF/persistence.xml");
        if (Files.isRegularFile(file)) {
          files.add(file);
        }
      }
    }
    assertTrue(files.size() >= 20, "Found only " + files.size() + " persistence.xml files");
    return files;
  }

  /**
   * The container doesn't scan bundles for unlisted entity classes, so every entity, embeddable and mapped
   * superclass of a module with a persistence unit must be listed in its persistence.xml.
   */
  @Test
  public void testOpencastEntityClassesAreListed() throws Exception {
    Pattern annotation = Pattern.compile("^@(Entity|Embeddable|MappedSuperclass)\\b", Pattern.MULTILINE);
    for (Path file : opencastPersistenceXmlFiles()) {
      List<String> listed;
      try (InputStream in = Files.newInputStream(file)) {
        listed = PersistenceXmlParser.parse(in).get(0).getClassNames();
      }
      Path sources = file.getParent().getParent().getParent().resolve("java");
      List<Path> javaFiles;
      try (Stream<Path> walk = Files.walk(sources)) {
        javaFiles = walk.filter(path -> path.toString().endsWith(".java")).collect(Collectors.toList());
      }
      for (Path javaFile : javaFiles) {
        if (annotation.matcher(Files.readString(javaFile)).find()) {
          String relative = sources.relativize(javaFile).toString();
          String className = relative.substring(0, relative.length() - ".java".length())
              .replace(java.io.File.separatorChar, '.');
          assertTrue(listed.contains(className), className + " is not listed in " + file);
        }
      }
    }
  }

  /** All persistence units of Opencast must be read as Aries JPA reads them. */
  @Test
  public void testOpencastPersistenceUnits() throws Exception {
    for (Path file : opencastPersistenceXmlFiles()) {
      List<PersistenceUnitDescriptor> units;
      try (InputStream in = Files.newInputStream(file)) {
        units = PersistenceXmlParser.parse(in);
      }
      assertEquals(1, units.size(), file.toString());
      PersistenceUnitDescriptor unit = units.get(0);
      assertTrue(unit.getName().startsWith("org.opencastproject."), file.toString());
      assertEquals(PersistenceUnitTransactionType.RESOURCE_LOCAL, unit.getTransactionType(), file.toString());
      assertEquals("org.eclipse.persistence.jpa.PersistenceProvider", unit.getProviderClassName(), file.toString());
      assertFalse(unit.getClassNames().isEmpty(), file.toString());
      assertNotNull(unit.getProperties().getProperty("eclipselink.ddl-generation"), file.toString());
    }
  }
}
