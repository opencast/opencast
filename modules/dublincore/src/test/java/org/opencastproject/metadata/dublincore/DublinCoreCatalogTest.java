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

package org.opencastproject.metadata.dublincore;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.util.data.Collections.list;
import static org.opencastproject.util.data.Collections.map;
import static org.opencastproject.util.data.Tuple.tuple;

import org.opencastproject.mediapackage.EName;
import org.opencastproject.mediapackage.XMLCatalogImpl.CatalogEntry;
import org.opencastproject.util.IoSupport;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CyclicBarrier;
import java.util.stream.Collectors;

import javax.xml.XMLConstants;

public class DublinCoreCatalogTest {
  private static final String fooId = "197011";
  private static final EName PROPERTY_FOO_ID = new EName("http://foo.org/metadata", "id");
  private static final EName PROPERTY_FOO_EMPTY = new EName("http://foo.org/metadata", "empty");
  private static final Logger logger = LoggerFactory.getLogger(DublinCoreCatalogTest.class);

  @TempDir
  private File testFolder;

  @Test
  public void testLoadFromFile() throws Exception {
    final DublinCoreCatalog dc = read("/dublincore-extended.xml");
    assertEquals(asList("2007-12-05"), dc.get(DublinCore.PROPERTY_MODIFIED, DublinCore.LANGUAGE_UNDEFINED));
    assertEquals(Optional.<EName>empty(), dc.get(DublinCore.PROPERTY_TYPE).get(0).getEncodingScheme());
    assertEquals(2, dc.get(DublinCore.PROPERTY_TITLE).size());
    assertEquals(1, dc.get(DublinCore.PROPERTY_TITLE, DublinCore.LANGUAGE_UNDEFINED).size());
    assertEquals(2, dc.get(DublinCore.PROPERTY_TITLE, DublinCore.LANGUAGE_ANY).size());
    assertEquals(1, dc.get(DublinCore.PROPERTY_TITLE, "de").size());
    assertEquals(asList("Loriot", "Harald Juhnke"),
            dc.get(DublinCore.PROPERTY_CONTRIBUTOR, DublinCore.LANGUAGE_UNDEFINED));
    assertEquals(
            Optional.of(DublinCore.ENC_SCHEME_W3CDTF),
            dc.get(DublinCore.PROPERTY_MODIFIED).get(0).getEncodingScheme(),
            "The modified property should be of type W3CDTF.");
    assertEquals(1, dc.get(PROPERTY_FOO_ID).size());
    assertEquals(Optional.<EName>empty(), dc.get(PROPERTY_FOO_ID).get(0).getEncodingScheme());
    assertTrue(
            dc.getProperties().contains(PROPERTY_FOO_ID),
            "Property foo:id should be in the list of known properties.");
    assertNull(dc.getFlavor(), "The DublinCore reader cannot detect the flavor");
  }

  @Test
  public void testLoadNonOpencastDublinCore() throws Exception {
    final DublinCoreCatalog dc = read("/dublincore-non-oc.xml");
    for (DublinCoreValue value: dc.getValuesFlat()) {
      logger.debug("DublinCorevalue " + value.getValue());
    }
    assertEquals(9, dc.getValuesFlat().size());
    assertEquals(2, dc.get(DublinCore.PROPERTY_TITLE).size());
    assertEquals(
            Optional.of(EName.mk("http://lib.org/metadata-enc", "PlainTitle")),
            dc.get(DublinCore.PROPERTY_TITLE).get(0).getEncodingScheme());
    for (CatalogEntry entry : dc.getEntriesSorted()) {
      logger.debug(entry.getEName().toString() + " " + entry.getValue());
    }

    assertTrue(dc.getProperties().contains(PROPERTY_FOO_ID),
            "Property foo:id should be in the list of known properties.");
    assertEquals(fooId, dc.getFirstVal(PROPERTY_FOO_ID).getValue());
  }

  @Test
  /**
   *  MH-11621 test optional marshal input XML with intentionally emptied fields
   * @throws Exception
   */
  public void testLoadEmptiedElementsDublinCore() throws Exception {
    boolean includeEmptiedFields = true;
    final DublinCoreCatalog dc = read("/dublincore-non-oc.xml", includeEmptiedFields);
    for (DublinCoreValue value: dc.getValuesFlat()) {
      logger.debug("DublinCorevalue " + value.getValue());
    }
    // additional empty field is part of the count
    assertEquals(10, dc.getValuesFlat().size());
    assertEquals(2, dc.get(DublinCore.PROPERTY_TITLE).size());
    assertEquals(
            Optional.of(EName.mk("http://lib.org/metadata-enc", "PlainTitle")),
            dc.get(DublinCore.PROPERTY_TITLE).get(0).getEncodingScheme());
    for (CatalogEntry entry : dc.getEntriesSorted()) {
      logger.debug(entry.getEName().toString() + " " + entry.getValue());
    }

    assertTrue(dc.getProperties().contains(PROPERTY_FOO_ID),
            "Property foo:id should be in the list of known properties.");
    assertEquals(fooId, dc.getFirstVal(PROPERTY_FOO_ID).getValue());
    //  verify that catalog only instantiates properties from catalog
    // and that it instantiates properties with passed in empty values.
    // Passing empty values is how existing values are deleted during metadata update
    assertFalse(dc.getProperties().contains(DublinCore.PROPERTY_TEMPORAL),
            "Non-passed property dc:temporal should *not* be instantiated.");
    assertTrue(dc.getProperties().contains(PROPERTY_FOO_EMPTY),
            "Property foo:empty should be in the list of known properties.");
    assertEquals("", dc.getFirstVal(PROPERTY_FOO_EMPTY).getValue());
  }

  @Test
  /**
   *  MH-11621 test emptied fields after merge
   * @throws Exception
   */
  public void testMergeEmptiedElementsDublinCore() throws Exception {
    final DublinCoreCatalog dcOrig = read("/dublincore-non-oc.xml");
    boolean isMarshalEmptyFields = true;
    final DublinCoreCatalog dc2 = read("/dublincore-non-oc2.xml", isMarshalEmptyFields);
    for (DublinCoreValue value: dcOrig.getValuesFlat()) {
      logger.debug("DublinCorevalue 1 " + value.getValue());
    }
    for (DublinCoreValue value: dc2.getValuesFlat()) {
      logger.debug("DublinCorevalue 2 " + value.getValue());
    }
    assertEquals(9, dcOrig.getValuesFlat().size(), "Original value count");
    assertEquals(6, dc2.getValuesFlat().size(), "Merge catalog value count");

    DublinCoreCatalog dc3 = DublinCoreXmlFormat.merge(dc2, dcOrig);
    assertEquals(8, dc3.getValuesFlat().size(), "Merge count (removed 2 values added 1 value)");
    assertEquals(1, dc3.get(DublinCore.PROPERTY_TITLE).size(), "Only one title now exists");
    assertTrue("2018-01-05".equals(dc3.get(DublinCore.PROPERTY_MODIFIED).get(0).getValue()), "A changed Modify value");
    assertEquals("Not Empty!", dc3.getFirstVal(PROPERTY_FOO_EMPTY).getValue());
    assertEquals(0, dc3.get(DublinCore.PROPERTY_TITLE, "de").size(), "German title was removed");
  }

  @Test
  public void testLoadAndSave() throws Exception {
    final DublinCoreCatalog dc = read("/dublincore-extended.xml");
    final File out = newFile(testFolder, "dublincore.xml");
    try (FileOutputStream fos = new FileOutputStream(out)) {
      dc.toXml(fos, false);
    }
    final DublinCoreCatalog reloaded = DublinCoreXmlFormat.read(out);
    assertEquals(
            dc.getValues().size(),
            reloaded.getValues().size(),
            "The reloaded catalog should have the same amount of properties than the original one.");
  }

  @Test
  public void testLoadDublinCoreNoDefaultNs() throws Exception {
    final DublinCoreCatalog dc = read("/dublincore-no-default-ns.xml");
    assertEquals(
            4,
            dc.getValuesFlat().size(),
            "The catalog should contain 4 properties because empty property are not considered.");
    assertEquals("Cutting Test 1", dc.getFirst(DublinCore.PROPERTY_TITLE));
  }

  @Test
  public void testSortingOfCatalogEntries() throws Exception {
    final DublinCoreCatalog dc1 = read("/sorting/dublincore1-1.xml");
    final DublinCoreCatalog dc2 = read("/sorting/dublincore1-2.xml");
    assertEquals(dc1.getEntriesSorted(), dc2.getEntriesSorted());
    // make sure attributes are sorted in the correct order
    List<Map<EName, String>> attributes = dc1.getEntriesSorted().stream()
        .map(CatalogEntry::getAttributes)
        .collect(Collectors.toList());
    assertEquals(attributes, list(
        map(),
        map(tuple(EName.mk(XMLConstants.XML_NS_URI, "lang"), "de")),
        map(tuple(EName.mk(XMLConstants.XML_NS_URI, "lang"), "de"),
            tuple(EName.mk(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type"), "string")),
        map(tuple(EName.mk(XMLConstants.XML_NS_URI, "lang"), "en"),
            tuple(EName.mk(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type"), "string")),
        map(),
        map(),
        map(),
        map(tuple(EName.mk(XMLConstants.XML_NS_URI, "lang"), "de"))), "Attribute order");
    assertEquals(dc1.toXmlString(), dc2.toXmlString());
  }

  @Test
  /**
   *  MH-11621 verify that there are no state issues with static read methods
   */
  public void testMultiThreadedCatalogRead() throws Exception {
    ConcurrentMap<Integer, DublinCoreCatalog> map = new ConcurrentHashMap();
    List<DublinCoreCatalog> list = new ArrayList();
    List<Thread> threadList = new ArrayList();
    int count = 100;
    for (int i = 0; i < count; i++) {
      DublinCoreCatalog cat = read("/dublincore.xml");
      cat.set(DublinCore.PROPERTY_TITLE, "title-" + i);
      list.add(cat);
    }
    DublinCoreCatalog cat = read("/dublincore.xml");
    final CyclicBarrier gate = new CyclicBarrier(count + 1);
    for (int i = 0; i < count; i++) {
      final int index = i;
      cat.set(DublinCore.PROPERTY_TITLE, "title-" + index);
      final String catString = cat.toXmlString();
      threadList.add(new Thread(new Runnable() {
        public void run() {
          try {
            // block until all threads are started
            gate.await();
            logger.debug("Running with " + index + " in " + Thread.currentThread().getId());
            DublinCoreCatalog cat = DublinCoreXmlFormat.read(catString);
            map.put(Integer.valueOf(index), cat);
          } catch (Exception e) {
            Assertions.fail("Should not have failed reading the catalog!");
          }
        }
      }));
    }
    for (Thread t: threadList) {
      t.start();
    }
    // Last await is launched to unblock all threads
    gate.await();
    int currentCount = 0;
    while (currentCount < count) {
      if (map.get(currentCount) != null) {
        logger.debug("title-" + currentCount + ": " +  map.get(currentCount).getFirst(DublinCore.PROPERTY_TITLE));
        assertEquals("title-" + currentCount, map.get(currentCount).getFirst(DublinCore.PROPERTY_TITLE));
        currentCount++;
      }
    }
  }

  /** Read from the classpath. */
  private DublinCoreCatalog read(String dcFile) throws Exception {
    return DublinCoreXmlFormat.read(IoSupport.classPathResourceAsFile(dcFile).get());
  }

  /**
   *  MH-11621
   * Optional reads that allow instantiating with intentionally passed empty elements
   * used to remove existing DublinCore catalog values during a merge update.
   *  Read from the classpath.
   */
  private DublinCoreCatalog read(String dcFile, boolean includeEmptiedElements) throws Exception {
    return DublinCoreXmlFormat.read(IoSupport.classPathResourceAsFile(dcFile).get(), includeEmptiedElements);
  }

  private static File newFile(File parent, String child) throws IOException {
    File result = new File(parent, child);
    result.createNewFile();
    return result;
  }
}

