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

package org.opencastproject.studio.endpoint.assembler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.opencastproject.elasticsearch.index.objects.series.Series;
import org.opencastproject.studio.endpoint.dto.SeriesDto;

import org.junit.jupiter.api.Test;

import java.util.UUID;

public class SeriesDtoTest {

  @Test
  public void testToDto() {
    Series series = new Series(UUID.randomUUID().toString(), "mh_default_org");
    series.setTitle("Series Test 1");

    SeriesDto dto = SeriesDto.create(series);

    assertEquals(dto.getId(), series.getIdentifier());
    assertEquals(dto.getTitle(), series.getTitle());
  }
}
