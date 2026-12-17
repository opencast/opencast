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

package org.opencastproject.coverimage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.metadata.dublincore.DublinCore;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCores;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for class {@link CoverImageMetadata}
 */
public class CoverImageMetadataTest {

  @Test
  public void testAppendXml() {
    StringBuilder xml = new StringBuilder();
    CoverImageMetadata.appendXml(xml, "elem-name", "This is the <body> of the element");
    assertEquals("<elem-name>This is the &lt;body&gt; of the element</elem-name>", xml.toString());
  }

  @Test
  public void testToXml() {
    DublinCoreCatalog episode = DublinCores.mkStandard();
    episode.set(DublinCore.PROPERTY_TITLE, "Lecture <1>");
    episode.set(DublinCore.PROPERTY_CREATOR, "Jane Doe");
    episode.set(DublinCore.PROPERTY_IS_PART_OF, "series-id");

    DublinCoreCatalog series = DublinCores.mkStandard();
    series.set(DublinCore.PROPERTY_TITLE, "Course");

    String xml = CoverImageMetadata.toXml(episode, series);

    assertTrue(xml.startsWith("<metadata xmlns:dcterms=\"http://purl.org/dc/terms/\">"));
    assertTrue(xml.endsWith("</metadata>"));
    assertTrue(xml.contains("<title>Lecture &lt;1&gt;</title>"));
    assertTrue(xml.contains("<creators>Jane Doe</creators>"));
    assertTrue(xml.contains("<series><title>Course</title></series>"));
  }

  @Test
  public void testToXmlWithoutSeriesCatalog() {
    DublinCoreCatalog episode = DublinCores.mkStandard();
    episode.set(DublinCore.PROPERTY_TITLE, "Lecture");
    episode.set(DublinCore.PROPERTY_IS_PART_OF, "series-id");

    String xml = CoverImageMetadata.toXml(episode, null);

    assertTrue(xml.contains("<title>Lecture</title>"));
    assertFalse(xml.contains("<series>"));
  }

}
