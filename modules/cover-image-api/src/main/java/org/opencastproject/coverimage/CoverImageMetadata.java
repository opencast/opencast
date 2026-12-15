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

import org.opencastproject.mediapackage.EName;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCoreValue;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Builds the metadata XML which the cover image service transforms with an XSL stylesheet.
 */
public final class CoverImageMetadata {

  private static final Logger logger = LoggerFactory.getLogger(CoverImageMetadata.class);

  private CoverImageMetadata() {
  }

  /**
   * Create the metadata XML for a cover image from the Dublin Core catalogs of an event.
   *
   * @param episode
   *          The episode catalog of the event
   * @param series
   *          The series catalog of the event, or {@code null} if there is none
   * @return The metadata XML
   */
  public static String toXml(DublinCoreCatalog episode, DublinCoreCatalog series) {
    StringBuilder xml = new StringBuilder();
    xml.append("<metadata xmlns:dcterms=\"http://purl.org/dc/terms/\">");

    for (Map.Entry<EName, List<DublinCoreValue>> entry : episode.getValues().entrySet()) {
      String currentKey = entry.getKey().getLocalName();
      switch (currentKey) {
        case "creator":
          appendXml(xml, "creators", getValuesAsString(entry));
          break;
        case "isPartOf":
          if (series == null) {
            continue;
          }
          xml.append("<series>");
          for (Map.Entry<EName, List<DublinCoreValue>> seriesEntry : series.getValues().entrySet()) {
            String currentSeriesKey = seriesEntry.getKey().getLocalName();
            switch (currentSeriesKey) {
              case "created":
                String[] date = seriesEntry.getValue().get(0).getValue().split("\\.");
                appendXml(xml, "date", date[0]);
                break;
              case "contributor":
                appendXml(xml, "contributors", getValuesAsString(seriesEntry));
                break;
              default:
                appendXml(xml, currentSeriesKey, getValuesAsString(seriesEntry));
            }
          }
          xml.append("</series>");
          break;
        case "temporal":
          String[] entries = entry.getValue().get(0).getValue().split(";");
          entries[0] = entries[0].trim().substring(6);
          entries[1] = entries[1].trim().substring(4);
          appendXml(xml, "start", entries[0]);
          appendXml(xml, "end", entries[1]);
          break;
        case "created":
          String[] date = entry.getValue().get(0).getValue().split("\\.");
          appendXml(xml, "date", date[0]);
          break;
        case "contributor":
          appendXml(xml, "contributors", getValuesAsString(entry));
          break;
        default:
          appendXml(xml, currentKey, getValuesAsString(entry));
      }
    }

    xml.append("</metadata>");
    return xml.toString();
  }

  static String getValuesAsString(Map.Entry<EName, List<DublinCoreValue>> entry) {
    List<DublinCoreValue> values = entry.getValue();
    if (values.isEmpty()) {
      logger.warn("Given key '{}' has no entries", entry.getKey());
      return "";
    }
    StringBuilder result = new StringBuilder(values.get(0).getValue());
    for (int i = 1; i < values.size(); i++) {
      result.append(", ").append(values.get(i).getValue());
    }
    return result.toString();
  }

  static void appendXml(StringBuilder xml, String name, String body) {
    if (StringUtils.isBlank(body) || StringUtils.isBlank(name)) {
      return;
    }
    xml.append('<').append(name).append('>');
    xml.append(StringEscapeUtils.escapeXml10(body));
    xml.append("</").append(name).append('>');
  }

}
