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

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javax.persistence.SharedCacheMode;
import javax.persistence.ValidationMode;
import javax.persistence.spi.PersistenceUnitTransactionType;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Reads {@code persistence.xml} files. Elements are matched by their local name, so all versions of the schema
 * (and the Jakarta namespace) are accepted.
 */
final class PersistenceXmlParser {

  private PersistenceXmlParser() {
  }

  /**
   * Parses one {@code persistence.xml} file.
   *
   * @param in
   *          the file content, not closed by this method
   * @return the persistence units, in document order
   * @throws IOException
   *           if the file cannot be read or is no valid persistence descriptor
   */
  static List<PersistenceUnitDescriptor> parse(InputStream in) throws IOException {
    Document document;
    try {
      DocumentBuilder builder = newDocumentBuilderFactory().newDocumentBuilder();
      // Report problems only through the exception, not on stderr
      builder.setErrorHandler(new DefaultHandler() {
        @Override
        public void error(SAXParseException e) throws SAXException {
          throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
          throw e;
        }
      });
      document = builder.parse(in);
    } catch (ParserConfigurationException | SAXException e) {
      throw new IOException("Unable to parse persistence descriptor", e);
    }

    Element root = document.getDocumentElement();
    if (!"persistence".equals(localName(root))) {
      throw new IOException("Not a persistence descriptor, root element is " + localName(root));
    }
    String schemaVersion = emptyToNull(root.getAttribute("version"));

    List<PersistenceUnitDescriptor> units = new ArrayList<>();
    for (Element unitElement : children(root)) {
      if ("persistence-unit".equals(localName(unitElement))) {
        units.add(parseUnit(unitElement, schemaVersion));
      }
    }
    return units;
  }

  private static PersistenceUnitDescriptor parseUnit(Element element, String schemaVersion) throws IOException {
    String name = element.getAttribute("name").trim();
    if (name.isEmpty()) {
      throw new IOException("Persistence unit without name");
    }
    PersistenceUnitDescriptor unit = new PersistenceUnitDescriptor(name, schemaVersion);
    String transactionType = element.getAttribute("transaction-type").trim();
    if (!transactionType.isEmpty()) {
      unit.setTransactionType(valueOf(PersistenceUnitTransactionType.class, transactionType, name));
    }

    for (Element child : children(element)) {
      String text = child.getTextContent().trim();
      switch (localName(child)) {
        case "provider":
          unit.setProviderClassName(emptyToNull(text));
          break;
        case "jta-data-source":
          unit.setJtaDataSourceName(emptyToNull(text));
          break;
        case "non-jta-data-source":
          unit.setNonJtaDataSourceName(emptyToNull(text));
          break;
        case "class":
          if (!text.isEmpty()) {
            unit.addClassName(text);
          }
          break;
        case "mapping-file":
          if (!text.isEmpty()) {
            unit.addMappingFileName(text);
          }
          break;
        case "jar-file":
          if (!text.isEmpty()) {
            unit.addJarFileName(text);
          }
          break;
        case "shared-cache-mode":
          unit.setSharedCacheMode(valueOf(SharedCacheMode.class, text, name));
          break;
        case "validation-mode":
          unit.setValidationMode(valueOf(ValidationMode.class, text, name));
          break;
        case "properties":
          for (Element property : children(child)) {
            if ("property".equals(localName(property))) {
              unit.getProperties().setProperty(property.getAttribute("name"), property.getAttribute("value"));
            }
          }
          break;
        default:
          // description, exclude-unlisted-classes (only listed classes are used anyway) and anything unknown
          break;
      }
    }
    return unit;
  }

  private static <E extends Enum<E>> E valueOf(Class<E> type, String value, String unitName) throws IOException {
    try {
      return Enum.valueOf(type, value);
    } catch (IllegalArgumentException e) {
      throw new IOException(String.format("Invalid %s '%s' in persistence unit %s", type.getSimpleName(), value,
          unitName), e);
    }
  }

  private static List<Element> children(Element parent) {
    List<Element> children = new ArrayList<>();
    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node.getNodeType() == Node.ELEMENT_NODE) {
        children.add((Element) node);
      }
    }
    return children;
  }

  private static String localName(Element element) {
    return element.getLocalName() != null ? element.getLocalName() : element.getTagName();
  }

  private static String emptyToNull(String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  /** A namespace aware factory that refuses DTDs and external entities (XXE). */
  private static DocumentBuilderFactory newDocumentBuilderFactory() throws ParserConfigurationException {
    // CHECKSTYLE:OFF
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    // CHECKSTYLE:ON
    factory.setNamespaceAware(true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    return factory;
  }
}
