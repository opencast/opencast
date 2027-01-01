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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import javax.persistence.SharedCacheMode;
import javax.persistence.ValidationMode;
import javax.persistence.spi.PersistenceUnitTransactionType;

/** The content of one {@code <persistence-unit>} element of a {@code persistence.xml} file. */
final class PersistenceUnitDescriptor {

  private final String name;
  private final String schemaVersion;
  private PersistenceUnitTransactionType transactionType = PersistenceUnitTransactionType.RESOURCE_LOCAL;
  private String providerClassName;
  private String jtaDataSourceName;
  private String nonJtaDataSourceName;
  private final Set<String> classNames = new LinkedHashSet<>();
  private final List<String> mappingFileNames = new ArrayList<>();
  private final List<String> jarFileNames = new ArrayList<>();
  // Same defaults as Aries JPA, so that units behave as before
  private SharedCacheMode sharedCacheMode = SharedCacheMode.UNSPECIFIED;
  private ValidationMode validationMode = ValidationMode.NONE;
  private final Properties properties = new Properties();

  PersistenceUnitDescriptor(String name, String schemaVersion) {
    this.name = name;
    this.schemaVersion = schemaVersion;
  }

  String getName() {
    return name;
  }

  String getSchemaVersion() {
    return schemaVersion;
  }

  PersistenceUnitTransactionType getTransactionType() {
    return transactionType;
  }

  void setTransactionType(PersistenceUnitTransactionType transactionType) {
    this.transactionType = transactionType;
  }

  String getProviderClassName() {
    return providerClassName;
  }

  void setProviderClassName(String providerClassName) {
    this.providerClassName = providerClassName;
  }

  String getJtaDataSourceName() {
    return jtaDataSourceName;
  }

  void setJtaDataSourceName(String jtaDataSourceName) {
    this.jtaDataSourceName = jtaDataSourceName;
  }

  String getNonJtaDataSourceName() {
    return nonJtaDataSourceName;
  }

  void setNonJtaDataSourceName(String nonJtaDataSourceName) {
    this.nonJtaDataSourceName = nonJtaDataSourceName;
  }

  /** The listed classes, in document order. */
  List<String> getClassNames() {
    return new ArrayList<>(classNames);
  }

  void addClassName(String className) {
    classNames.add(className);
  }

  List<String> getMappingFileNames() {
    return Collections.unmodifiableList(mappingFileNames);
  }

  void addMappingFileName(String mappingFileName) {
    mappingFileNames.add(mappingFileName);
  }

  List<String> getJarFileNames() {
    return Collections.unmodifiableList(jarFileNames);
  }

  void addJarFileName(String jarFileName) {
    jarFileNames.add(jarFileName);
  }

  SharedCacheMode getSharedCacheMode() {
    return sharedCacheMode;
  }

  void setSharedCacheMode(SharedCacheMode sharedCacheMode) {
    this.sharedCacheMode = sharedCacheMode;
  }

  ValidationMode getValidationMode() {
    return validationMode;
  }

  void setValidationMode(ValidationMode validationMode) {
    this.validationMode = validationMode;
  }

  Properties getProperties() {
    return properties;
  }
}
