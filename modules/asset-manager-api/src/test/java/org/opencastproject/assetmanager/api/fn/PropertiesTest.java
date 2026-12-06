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

package org.opencastproject.assetmanager.api.fn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.assetmanager.api.fn.Properties.mkProperty;

import org.opencastproject.assetmanager.api.Property;
import org.opencastproject.assetmanager.api.PropertyName;
import org.opencastproject.assetmanager.api.Value;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class PropertiesTest {
  static final Property pb1 = mkProperty("mp-1", "org.opencastproject.approval", "approved", Value.mk(false));
  static final Property ps1 = mkProperty("mp-1", "org.opencastproject.approval", "comment", Value.mk("Bad audio"));
  static final Property pd1 = mkProperty("mp-2", "org.opencastproject.approval", "date", Value.mk(new Date(0)));
  static final Property ps2 = mkProperty("mp-3", "org.opencastproject.comment", "comment", Value.mk("Hello world"));
  static final Property pl1 = mkProperty("mp-3", "org.opencastproject.comment", "count", Value.mk(1L));

  static final List<Property> ps = new ArrayList<>() {
    {
      add(pb1);
      add(ps1);
      add(pd1);
      add(ps2);
      add(pl1);
    }
  };

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "unknown.namespace | 0",
      "org.opencastproject.approval | 3",
      "org.opencastproject.comment | 2"})
  public void testByNamespace(String namespace, int expectedCount) throws Exception {
    assertEquals(expectedCount, ps.stream().filter(p -> p.getId().getNamespace().equals(namespace)).count());
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "unknown.name | 0",
      "approved | 1",
      "date | 1",
      "comment | 2"})
  public void testByPropertyName(String propertyName, int expectedCount) throws Exception {
    assertEquals(expectedCount, ps.stream().filter(p -> p.getId().getName().equals(propertyName)).count());
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "unknown.name | approved | 0",
      "org.opencastproject.approval | approved | 1",
      "org.opencastproject.approval | date | 1",
      "org.opencastproject.approval | comment | 1"})

  public void testByFqnName(String namespace, String propertyName, int expectedCount) throws Exception {
    PropertyName pName = new PropertyName(namespace, propertyName);
    assertEquals(expectedCount, ps.stream()
            .filter(p -> p.getId().getNamespace().equals(pName.getNamespace())
                && p.getId().getName().equals(pName.getName()))
        .count()
    );
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "mp-x | 0",
      "mp-1 | 2",
      "mp-2 | 1",
      "mp-3 | 2"})
  public void testByMediaPackageId(String mpId, int expectedCount) throws Exception {
    assertEquals(expectedCount, ps.stream().filter(p -> p.getId().getMediaPackageId().equals(mpId)).count());
  }

  @Test
  public void testGetValue() throws Exception {
    List values = new ArrayList();
    values.add(Value.mk(false));
    values.add(Value.mk("Bad audio"));
    values.add(Value.mk(new Date(0)));
    values.add(Value.mk("Hello world"));
    values.add(Value.mk(1L));

    assertEquals(values, ps.stream().map(p -> p.getValue()).collect(Collectors.toList()));
  }

  @Test
  public void testGetValueWithExpectedTypeTypesDoNotMatch() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream().map(p -> p.getValue().get(Value.STRING)).collect(Collectors.toList()));
  }

  @Test
  public void testGetValueWithExpectedType() throws Exception {
    List values = new ArrayList();
    values.add("Bad audio");
    values.add("Hello world");

    assertEquals(values, ps.stream()
        .filter(p -> p.getId().getName().equals("comment"))
        .map(p -> p.getValue().get(Value.STRING))
        .collect(Collectors.toList())
    );
  }

  @Test
  public void testGetValueFold() throws Exception {
    assertEquals("Bad audio",
        ps.stream()
            .filter(p -> p.getId().getName().equals("comment"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.STRING)
    );
    assertEquals(false,
        ps.stream()
            .filter(p -> p.getId().getName().equals("approved"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.BOOLEAN)
    );
    assertEquals(new Date(0),
        ps.stream()
            .filter(p -> p.getId().getName().equals("date"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.DATE)
    );
  }

  @Test
  public void testGetValueFoldNotFound() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("unknown"))
          .findFirst()
          .get()
          .getValue()
          .get(Value.STRING));
  }

  @Test
  public void testGetValueFoldTypeDoesNotMatch() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("comment"))
          .findFirst()
          .get()
          .getValue()
          .get(Value.BOOLEAN));
  }

  // TODO: Remove this?
  @Test
  public void testGetValueFoldOpt() throws Exception {
    assertEquals(Optional.of("Bad audio"),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("comment"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.STRING))
    );
    assertEquals(Optional.of(false),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("approved"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.BOOLEAN))
    );
    assertEquals(Optional.of(new Date(0)),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("date"))
            .findFirst()
            .get()
            .getValue()
            .get(Value.DATE))
    );
  }

  @Test
  public void testGetValueFoldOptNotFound() throws Exception {
    assertEquals(Optional.empty(),
        Optional.ofNullable(ps.stream()
            .filter(p -> p.getId().getName().equals("unknown"))
            .findFirst()
            .map(p -> p.getValue().get(Value.STRING))
            .orElse(null))
    );
  }

  @Test
  public void testGetValueFoldOptTypeDoesNotMatch() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        assertEquals(Optional.empty(),
          Optional.ofNullable(ps.stream()
              .filter(p -> p.getId().getName().equals("comment"))
              .findFirst()
              .map(p -> p.getValue().get(Value.BOOLEAN))
              .orElse(null))
      ));
  }

  @Test
  public void testGetStrings() throws Exception {
    assertEquals(List.of("Bad audio", "Hello world"),
        ps.stream()
        .filter(p -> p.getId().getName().equals("comment"))
        .map(p -> p.getValue().get(Value.STRING))
        .collect(Collectors.toList())
    );
    PropertyName name = PropertyName.mk("org.opencastproject.comment", "comment");
    assertEquals(List.of("Hello world"),
        ps.stream()
            .filter(p -> p.getId().getName().equals(name.getName())
                && p.getId().getNamespace().equals(name.getNamespace()))
            .map(p -> p.getValue().get(Value.STRING))
            .collect(Collectors.toList())
    );
  }

  @Test
  public void testGetStringsNotFound() throws Exception {
    assertTrue(ps.stream()
        .filter(p -> p.getId().getName().equals("unknown"))
        .map(p -> p.getValue().get(Value.STRING))
        .collect(Collectors.toList())
        .isEmpty());
    PropertyName name = PropertyName.mk("org.opencastproject.approval", "unknown");
    assertTrue(ps.stream()
        .filter(p -> p.getId().getName().equals(name.getName()) && p.getId().getNamespace().equals(name.getNamespace()))
        .map(p -> p.getValue().get(Value.STRING))
        .collect(Collectors.toList())
        .isEmpty());
  }

  @Test
  public void testGetBoolean() throws Exception {
    assertEquals(false,
        ps.stream()
        .filter(p -> p.getId().getName().equals("approved"))
        .findFirst()
        .map(p -> p.getValue().get(Value.BOOLEAN))
        .orElseThrow(() -> {
          throw new RuntimeException();
        })
    );
  }

  @Test
  public void testGetBooleanNotFound() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("unknown"))
          .findFirst()
          .map(p -> p.getValue().get(Value.BOOLEAN))
          .orElseThrow(() -> {
            throw new RuntimeException();
          }));
  }

  @Test
  public void testGetString() throws Exception {
    assertEquals("Bad audio",
        ps.stream()
            .filter(p -> p.getId().getName().equals("comment"))
            .findFirst()
            .map(p -> p.getValue().get(Value.STRING))
            .orElseThrow(() -> {
              throw new RuntimeException();
            })
    );
  }

  @Test
  public void testGetStringNotFound() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("unknown"))
          .findFirst()
          .map(p -> p.getValue().get(Value.STRING))
          .orElseThrow(() -> {
            throw new RuntimeException();
          }));
  }

  @Test
  public void testGetDate() throws Exception {
    assertEquals(new Date(0),
        ps.stream()
            .filter(p -> p.getId().getName().equals("date"))
            .findFirst()
            .map(p -> p.getValue().get(Value.DATE))
            .orElseThrow(() -> {
              throw new RuntimeException();
            })
    );
  }

  @Test
  public void testGetDateNotFound() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("unknown"))
          .findFirst()
          .map(p -> p.getValue().get(Value.DATE))
          .orElseThrow(() -> {
            throw new RuntimeException();
          }));
  }

  @Test
  public void testGetLong() throws Exception {
    assertEquals((Long) 1L,
        ps.stream()
            .filter(p -> p.getId().getName().equals("count"))
            .findFirst()
            .map(p -> p.getValue().get(Value.LONG))
            .orElseThrow(() -> {
              throw new RuntimeException();
            })
    );
  }

  @Test
  public void testGetNotFoundLong() throws Exception {
    assertThrows(java.lang.RuntimeException.class, () ->
        ps.stream()
          .filter(p -> p.getId().getName().equals("unknown"))
          .findFirst()
          .map(p -> p.getValue().get(Value.LONG))
          .orElseThrow(() -> {
            throw new RuntimeException();
          }));
  }

  @Test
  public void testGetStringOpt() throws Exception {
    assertEquals(Optional.of("Bad audio"),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("comment"))
            .findFirst()
            .map(p -> p.getValue().get(Value.STRING))
            .orElse(null))
    );
    assertEquals(Optional.empty(),
        Optional.ofNullable(ps.stream()
            .filter(p -> p.getId().getName().equals("unknown"))
            .findFirst()
            .map(p -> p.getValue().get(Value.STRING))
            .orElse(null))
    );
  }

  @Test
  public void testGetDateOpt() throws Exception {
    assertEquals(Optional.of(new Date(0)),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("date"))
            .findFirst()
            .map(p -> p.getValue().get(Value.DATE))
            .orElse(null))
    );
    assertEquals(Optional.empty(),
        Optional.ofNullable(ps.stream()
            .filter(p -> p.getId().getName().equals("unknown"))
            .findFirst()
            .map(p -> p.getValue().get(Value.DATE))
            .orElse(null))
    );
  }

  @Test
  public void testGetLongOpt() throws Exception {
    assertEquals(Optional.of(1L),
        Optional.of(ps.stream()
            .filter(p -> p.getId().getName().equals("count"))
            .findFirst()
            .map(p -> p.getValue().get(Value.LONG))
            .orElse(null))
    );
    assertEquals(Optional.empty(),
        Optional.ofNullable(ps.stream()
            .filter(p -> p.getId().getName().equals("unknown"))
            .findFirst()
            .map(p -> p.getValue().get(Value.LONG))
            .orElse(null))
    );
  }
}
