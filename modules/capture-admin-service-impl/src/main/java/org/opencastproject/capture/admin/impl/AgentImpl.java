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

package org.opencastproject.capture.admin.impl;

import static org.opencastproject.capture.CaptureParameters.AGENT_ADDRESS;
import static org.opencastproject.capture.CaptureParameters.AGENT_VERSION;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_CONTENT_CONFIG;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_CONTENT_CONFIG_DEFAULT;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_DEVICE_NAMES;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_DEVICE_PREFIX;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_EXTENSION_PREFIX;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_LOCAL_CANSTARTPAUSED;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_LOCAL_CAPABLE;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_PTZ_POSITIONS;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_PTZ_POSITIONS_DEFAULT;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_STREAM_CANSTARTPAUSED;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_STREAM_CAPABLE;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_STREAM_CONFIGURATION;
import static org.opencastproject.capture.CaptureParameters.CAPTURE_STREAM_CONFIGURATION_DEFAULT;
import static org.opencastproject.capture.CaptureParameters.VENDOR_FIRMWARE;
import static org.opencastproject.capture.CaptureParameters.VENDOR_HARDWARE;
import static org.opencastproject.capture.CaptureParameters.VENDOR_MODEL;
import static org.opencastproject.capture.CaptureParameters.VENDOR_NAME;
import static org.opencastproject.capture.admin.api.CaptureAgentStateService.BOOLEAN_OFF;
import static org.opencastproject.capture.admin.api.CaptureAgentStateService.BOOLEAN_ON;

import org.opencastproject.capture.admin.api.Agent;
import org.opencastproject.capture.admin.api.AgentVersion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.persistence.CollectionTable;
import javax.persistence.Column;
import javax.persistence.ElementCollection;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.IdClass;
import javax.persistence.Index;
import javax.persistence.JoinColumn;
import javax.persistence.Lob;
import javax.persistence.NamedQueries;
import javax.persistence.NamedQuery;
import javax.persistence.PostLoad;
import javax.persistence.Table;
import javax.persistence.Transient;
import javax.persistence.UniqueConstraint;

/**
 * An in-memory construct to represent the state of a capture agent, and when it was last heard from.
 */
@Entity @IdClass(AgentImplId.class)
@Table(name = "oc_capture_agent_state")
@NamedQueries({
    @NamedQuery(name = "Agent.get", query = "select a from AgentImpl a where a.name = :id and a.organization = :org"),
    @NamedQuery(name = "Agent.byOrganization", query = "SELECT a FROM AgentImpl a where a.organization = :org")
})
public class AgentImpl implements Agent {

  private static final Logger log = LoggerFactory.getLogger(AgentImpl.class);

  /**
   * The name of the agent.
   */
  @Id
  @Column(name = "id", length = 128)
  protected String name;

  /**
   * The state of the agent. This should be defined from the constants in AgentState.
   */
  @Lob
  @Column(name = "state", nullable = false, length = 65535)
  protected String state;

  /**
   * The URL of the agent. This is determined from the referer header parameter when the agent is registered.
   */
  @Lob
  @Column(name = "url", length = 65535)
  protected String url;

  @Id
  @Column(name = "organization", length = 128)
  protected String organization;

  /**
   * The time at which the agent last checked in with this service. Note that this is an absolute timestamp (ie,
   * milliseconds since 1970) rather than a relative timestamp (ie, it's been 3000 ms since it last checked in).
   */
  @Column(name = "last_heard_from", nullable = false)
  protected Long lastHeardFrom;

  /** The roles allowed to schedule this agent */
  @ElementCollection
  @Column(name = "role", nullable = false)
  @CollectionTable(
      name = "oc_capture_agent_role",
      indexes = {
          @Index(name = "IX_oc_capture_agent_role_pk", columnList = "id, organization")
      }, uniqueConstraints = {
          @UniqueConstraint(name = "UNQ_capture_agent_role_id_org_role", columnNames = {"id", "organization", "role"})
      }, joinColumns = {
          @JoinColumn(name = "id", referencedColumnName = "id", nullable = false),
          @JoinColumn(name = "organization", referencedColumnName = "organization", nullable = false)
      })
  protected Set<String> schedulerRoles = new HashSet<>();

  /**
   * The capabilities the agent has Capabilities are the devices this agent can record from, with a friendly name
   * associated to determine their nature (e.g. PRESENTER --&gt; dev/video0)
   */
  @Lob
  @Column(name = "configuration", nullable = true, length = 65535)
  protected String configurationString;

  // Private var to store the caps as a properties object.
  @Transient
  private Properties capabilitiesProperties;

  // Private var to store the configuration as a properties object.
  @Transient
  private Properties configurationProperties;

  /**
   * Required 0-arg constructor for JAXB, creates a blank agent.
   */
  public AgentImpl() {
  };

  /**
   * Builds a representation of the agent.
   *
   * @param agentName
   *          The name of the agent.
   * @param organization
   *          The organization identifier to which this agent belongs
   * @param agentState
   *          The state of the agent. This should be defined from the constants in AgentState
   * @param configuration
   *          The configuration of the agent.
   */
  public AgentImpl(String agentName, String organization, String agentState, String agentUrl,
      Properties configuration) {
    name = agentName;
    this.setState(agentState);
    this.setUrl(agentUrl);
    this.setOrganization(organization);
    // Agents with no capabilities are allowed. These can/will be updated after the agent is built if necessary.
    setConfiguration(configuration);
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getName()
   */
  public String getName() {
    return name;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#setState(java.lang.String)
   */
  public void setState(String newState) {
    state = newState;
    setLastHeardFrom(System.currentTimeMillis());
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getState()
   */
  public String getState() {
    return state;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#setUrl(java.lang.String)
   */
  public void setUrl(String agentUrl) {
    url = agentUrl;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getUrl()
   */
  public String getUrl() {
    return url;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#setLastHeardFrom(java.lang.Long)
   */
  public void setLastHeardFrom(Long time) {
    lastHeardFrom = time;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getLastHeardFrom()
   */
  public Long getLastHeardFrom() {
    return lastHeardFrom;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getCapabilities()
   */
  public Properties getCapabilities() {
    AgentVersion isVersion = getVersion();
    if (!isVersion.equals(AgentVersion.VERSION_1)) {
      Properties properties = new Properties();
      properties.putAll(capabilitiesProperties);
      properties.put(AGENT_VERSION, isVersion.toString());
      return properties;
    }
    // if the agent is *not* correctly registering as a 2.x agent, *and* it has a version set, then override it
    if (capabilitiesProperties.containsKey(AGENT_VERSION)) {
      Properties properties = new Properties();
      properties.putAll(capabilitiesProperties);
      properties.put(AGENT_VERSION, AgentVersion.VERSION_1.toString());
      return properties;
    }
    return capabilitiesProperties;
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#getConfiguration()
   */
  public Properties getConfiguration() {
    AgentVersion isVersion = getVersion();
    if (!isVersion.equals(AgentVersion.VERSION_1)) {
      Properties properties = new Properties();
      properties.putAll(configurationProperties);
      properties.put(AGENT_VERSION, isVersion.toString());
      return properties;
    }
    // if the agent is *not* correctly registering as a 2.x agent, *and* it has a version set, then override it
    if (configurationProperties.containsKey(AGENT_VERSION)) {
      Properties properties = new Properties();
      properties.putAll(configurationProperties);
      properties.put(AGENT_VERSION, AgentVersion.VERSION_1.toString());
      return properties;
    }
    return configurationProperties;
  }

  /**
   * @return the schedulerRoles
   */
  public Set<String> getSchedulerRoles() {
    return schedulerRoles;
  }

  /**
   * @param schedulerRoles
   *          the schedulerRoles to set
   */
  public void setSchedulerRoles(Set<String> schedulerRoles) {
    this.schedulerRoles = schedulerRoles;
  }

  /**
   * @return the organization
   */
  public String getOrganization() {
    return organization;
  }

  /**
   * @param organization
   *          the organization to set
   */
  public void setOrganization(String organization) {
    this.organization = organization;
  }

  private boolean getKeyBoolean(Properties properties, String  key) {
    return getKeyBoolean(properties, key, null);
  }

  private boolean getKeyBoolean(Properties properties, String key, Boolean defaultValue) {
    if (!properties.containsKey(key)) {
      return null != defaultValue && defaultValue;
    }
    // we support true, or false.  No quotes.
    String value = properties.getProperty(key);
    // If the key is defined, it *must* have a value, and it *must* be one of the two things
    if (value.isEmpty() || !(BOOLEAN_ON.equals(value) || BOOLEAN_OFF.equals(value))) {
      throw new IllegalArgumentException("Invalid value for " + key);
    }
    return BOOLEAN_ON.equals(value);
  }

  private Properties parseCapabilities(Properties configuration) {
    Properties deviceCaps = new Properties();
    Set<String> deviceNames = getInputs();
    deviceCaps.put(CAPTURE_DEVICE_NAMES, String.join(",", deviceNames));
    // Get the names and setup a hash map of them
    HashMap<String, Integer> propertyCounts = new HashMap<String, Integer>();
    for (String name : deviceNames) {
      propertyCounts.put(name, 0);
    }

    // For each key
    for (String key : configuration.stringPropertyNames()) {
      // For each device
      for (String name : deviceNames) {
        String check = CAPTURE_DEVICE_PREFIX + name;
        // If the key looks like a device prefix + the name, copy it
        if (key.startsWith(check)) {
          String property = configuration.getProperty(key);
          if (property == null) {
            log.warn("Capture agent '{}': ignoring capability key '{}' because its value is null", this.name, key);
            continue;
          }
          deviceCaps.setProperty(key, property);
          propertyCounts.put(name, propertyCounts.get(name) + 1);
        }
      }
    }
    return deviceCaps;
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#canCaptureLocal()
   */
  @Override
  public boolean canCaptureLocal() {
    if (getVersion().equals(AgentVersion.VERSION_1)) {
      // Version 1.0 agents *must* support local capture
      return true;
    }
    return capabilitiesProperties.getProperty(CAPTURE_LOCAL_CAPABLE, BOOLEAN_OFF).equals(BOOLEAN_ON);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#canStartLocalPaused()
   */
  @Override
  public boolean canStartLocalPaused() {
    return canCaptureLocal()
        && capabilitiesProperties.getProperty(CAPTURE_LOCAL_CANSTARTPAUSED, BOOLEAN_OFF).equals(BOOLEAN_ON);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#canStream()
   */
  @Override
  public boolean canStream() {
    return capabilitiesProperties.getProperty(CAPTURE_STREAM_CAPABLE, BOOLEAN_OFF).equals(BOOLEAN_ON);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#canStartStreamPaused()
   */
  @Override
  public boolean canStartStreamPaused() {
    return canStream()
        && capabilitiesProperties.getProperty(CAPTURE_STREAM_CANSTARTPAUSED, BOOLEAN_OFF).equals(BOOLEAN_ON);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#canStartStreamPaused()
   */
  @Override
  public Set<String> getInputs() {
    return Arrays.stream(capabilitiesProperties.getProperty(CAPTURE_DEVICE_NAMES, "")
        .split(","))
        .collect(Collectors.toSet());
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#streamConfigurations()
   */
  @Override
  public Set<String> streamConfigurations() {
    return Arrays.stream(capabilitiesProperties.getProperty(CAPTURE_STREAM_CONFIGURATION, "")
        .split(","))
        .collect(Collectors.toSet());
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#defaultStreamConfiguration()
   */
  @Override
  public String defaultStreamConfiguration() {
    return capabilitiesProperties.getProperty(CAPTURE_STREAM_CONFIGURATION_DEFAULT);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#devicePositions()
   */
  @Override
  public Set<String> devicePositions() {
    return Arrays.stream(capabilitiesProperties.getProperty(CAPTURE_PTZ_POSITIONS, "")
        .split(","))
        .collect(Collectors.toSet());
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#defaultDevicePosition()
   */
  @Override
  public String defaultDevicePosition() {
    return capabilitiesProperties.getProperty(CAPTURE_PTZ_POSITIONS_DEFAULT);
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#contentConfigurations()
   */
  @Override
  public Set<String> contentConfigurations() {
    return Arrays.stream(capabilitiesProperties.getProperty(CAPTURE_CONTENT_CONFIG, "")
            .split(","))
        .collect(Collectors.toSet());
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#defaultContentConfiguration()
   */
  @Override
  public String defaultContentConfiguration() {
    return capabilitiesProperties.getProperty(CAPTURE_CONTENT_CONFIG_DEFAULT);
  }


  /**
   * {@inheritDoc}
   *
   * @see Agent#vendorKeys()
   */
  @Override
  public Map<String, String> vendorKeys() {
    return capabilitiesProperties.stringPropertyNames().stream()
        .filter(s -> s.startsWith(CAPTURE_EXTENSION_PREFIX))
        .collect(Collectors.toUnmodifiableMap(
            key -> key,
            capabilitiesProperties::getProperty));
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#getVendor()
   */
  @Override
  public String getVendor() {
    return configurationProperties.getProperty(VENDOR_NAME, "");
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#getModel()
   */
  @Override
  public String getModel() {
    return configurationProperties.getProperty(VENDOR_MODEL, "");
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#getHardware()
   */
  @Override
  public String getHardware() {
    return configurationProperties.getProperty(VENDOR_HARDWARE, "");
  }

  /**
   * {@inheritDoc}
   *
   * @see Agent#getFirmware()
   */
  @Override
  public String getFirmware() {
    return configurationProperties.getProperty(VENDOR_FIRMWARE, "");
  }

  /**
   * {@inheritDoc}
   *
   * @see org.opencastproject.capture.admin.api.Agent#setConfiguration(java.util.Properties)
   */
  public void setConfiguration(Properties configuration) {
    if (configuration == null) {
      throw new IllegalArgumentException("configuration cannot be null");
    }

    // Set the configuration variables
    configurationProperties = new Properties();
    configurationProperties.putAll(configuration);

    AgentVersion desiredVersion = AgentVersion.fromVersion(configuration.getProperty(AGENT_VERSION));
    if (desiredVersion.equals(AgentVersion.VERSION_2)) {
      set2xAgentConfiguration(configuration);
      configurationProperties.putAll(capabilitiesProperties);
    } else {
      set1xAgentConfiguration(configuration);
    }

    try {
      StringWriter sw = new StringWriter();
      configuration.store(sw, "");
      this.configurationString = sw.toString();
    } catch (IOException e) {
      log.warn("Unable to store agent " + "'s capabilities to the database, IO exception occurred.", e);
    }
  }

  private void set1xAgentConfiguration(Properties configuration) {
    // Figure out the capabilities variables

    capabilitiesProperties = new Properties();

    // Parse names
    String names = configuration.getProperty(CAPTURE_DEVICE_NAMES);
    if (names == null) {
      log.debug("Capture agent '{}' failed to provide device names ({})", name, CAPTURE_DEVICE_NAMES);
      return;
    }

    capabilitiesProperties.put(CAPTURE_DEVICE_NAMES, names);
    // Get the names and setup a hash map of them
    String[] friendlyNames = names.split(",");
    HashMap<String, Integer> propertyCounts = new HashMap<String, Integer>();
    for (String name : friendlyNames) {
      propertyCounts.put(name, 0);
    }

    // For each key
    for (String key : configuration.stringPropertyNames()) {
      // For each device
      for (String name : friendlyNames) {
        String check = CAPTURE_DEVICE_PREFIX + name;
        // If the key looks like a device prefix + the name, copy it
        if (key.startsWith(check)) {
          String property = configuration.getProperty(key);
          if (property == null) {
            log.error("Unable to expand variable in value for key {}, returning null!", key);
            capabilitiesProperties = null;
            return;
          }
          capabilitiesProperties.setProperty(key, property);
          propertyCounts.put(name, propertyCounts.get(name) + 1);
        }
      }
    }
  }

  private void set2xAgentConfiguration(Properties configuration) {
    // Figure out the capabilities variables

    capabilitiesProperties = new Properties();

    AgentVersion detectedVersion = getVersion(configuration);
    if (!detectedVersion.equals(AgentVersion.VERSION_2)) {
      throw new IllegalArgumentException("One or more configs keys are missing, refusing to register a 2.x agent");
    }

    // Very basic validation is very and basic, but if your CA is injecting the admin UI you've got other issues
    if (configuration.containsKey(AGENT_ADDRESS)
        && !configuration.getProperty(AGENT_ADDRESS).isBlank()) {
      URI agentAddress = URI.create(configuration.getProperty(AGENT_ADDRESS));
      setUrl(agentAddress.toString());
    }

    // Parse names
    if (!configuration.containsKey(CAPTURE_DEVICE_NAMES)) {
      log.debug("Capture agent '{}' failed to provide device names ({})", name, CAPTURE_DEVICE_NAMES);
    } else {
      List<String> names = Arrays.stream(configuration.getProperty(CAPTURE_DEVICE_NAMES, "")
          .split(","))
          .map(String::trim)
          .toList();
      if (names.stream().anyMatch(String::isBlank)) {
        throw new IllegalArgumentException("Agent device names contains a blank name");
      } else if (names.stream().anyMatch(s -> s.length() > 256)) {
        throw new IllegalArgumentException("Agent device names too long");
      } else {
        // We rebuild the string here since we need everything in this Properties to be string-able for sanity
        capabilitiesProperties.put(CAPTURE_DEVICE_NAMES, String.join(",", names));

        Properties devices = parseCapabilities(configuration);
        for (String key : devices.stringPropertyNames()) {
          capabilitiesProperties.put(key, devices.getProperty(key));
        }
      }
    }

    boolean supportLocalCapture = getKeyBoolean(configuration, CAPTURE_LOCAL_CAPABLE);
    boolean supportLocalStartPaused =
        supportLocalCapture && getKeyBoolean(configuration, CAPTURE_LOCAL_CANSTARTPAUSED, false);
    boolean supportStreaming = getKeyBoolean(configuration, CAPTURE_STREAM_CAPABLE);
    boolean supportStreamStartPaused =
        supportStreaming && getKeyBoolean(configuration, CAPTURE_STREAM_CANSTARTPAUSED, false);

    capabilitiesProperties.setProperty(CAPTURE_LOCAL_CAPABLE, supportLocalCapture ? BOOLEAN_ON : BOOLEAN_OFF);
    if (supportLocalCapture) {
      capabilitiesProperties.setProperty(CAPTURE_LOCAL_CANSTARTPAUSED, supportLocalStartPaused
          ? BOOLEAN_ON
          : BOOLEAN_OFF);
    }
    capabilitiesProperties.setProperty(CAPTURE_STREAM_CAPABLE, supportStreaming ? BOOLEAN_ON : BOOLEAN_OFF);
    if (supportStreaming) {
      capabilitiesProperties.setProperty(CAPTURE_STREAM_CANSTARTPAUSED, supportStreamStartPaused
          ? BOOLEAN_ON
          : BOOLEAN_OFF);
    }
    if (!supportLocalCapture && !supportStreaming) {
      // This is *deliberately* IllegalArgumentException.
      // All other cases are a configuration error which yields an agent which may or may not do what you want
      // *This* case is a completely broken agent that can't be trusted to record locally *OR* stream to the network
      // thus, we throw this exception and catch it in the endpoint so we can return a 400.
      // Earlier approaches here used a custom exception class, except that this method gets called from inside
      // functional code that can't have thrown exception.  Given that this is the sole case where we actually require
      // an exception, I'm doing it this way.
      throw new IllegalArgumentException("Invalid agent configuration: Supports neither streaming nor local capture");
    }

    if (configuration.containsKey(CAPTURE_STREAM_CONFIGURATION)) {
      //GDLGDL: Do we want to define a maximum number of options here?
      List<String> agentStreamConfigs;
      if (configuration.get(CAPTURE_STREAM_CONFIGURATION) instanceof Collection) {
        agentStreamConfigs = ((Collection<String>) configuration.get(CAPTURE_STREAM_CONFIGURATION)).stream()
                .map(String::trim)
                .toList();
      } else {
        agentStreamConfigs = Arrays.stream(
            configuration.getProperty(CAPTURE_STREAM_CONFIGURATION, "")
                .split(","))
                .map(String::trim)
                .toList();
      }
      // If someone passes a blank string, the length here is still 1...
      if (agentStreamConfigs.stream().anyMatch(String::isEmpty)) {
        throw new IllegalArgumentException("Stream configs have a configuration which is empty");
      } else if (agentStreamConfigs.stream().anyMatch(s -> s.length() > 32)) {
        throw new IllegalArgumentException("Stream configs have a configuration which is too long");
      }

      String defaultStream = configuration.getProperty(CAPTURE_STREAM_CONFIGURATION_DEFAULT);
      if (null == defaultStream) {
        throw new IllegalArgumentException("Stream configs has no default");
      } else if (defaultStream.isBlank()) {
        throw new IllegalArgumentException("Stream configs has an empty default");
      } else if (!agentStreamConfigs.contains(defaultStream)) {
        throw new IllegalArgumentException("Specified stream config default does not exist in the options");
      }

      capabilitiesProperties.setProperty(CAPTURE_STREAM_CONFIGURATION,
          String.join(",", agentStreamConfigs));
      capabilitiesProperties.setProperty(CAPTURE_STREAM_CONFIGURATION_DEFAULT, defaultStream.trim());
    }

    if (configuration.containsKey(CAPTURE_PTZ_POSITIONS)) {
      //GDLGDL: Do we want to define a maximum number of options here?
      List<String> agentDevicePositions;
      if (configuration.get(CAPTURE_PTZ_POSITIONS) instanceof Collection) {
        agentDevicePositions = ((Collection<String>) configuration.get(CAPTURE_PTZ_POSITIONS)).stream()
            .map(String::trim)
            .toList();
      } else {
        agentDevicePositions = Arrays.stream(configuration.getProperty(CAPTURE_PTZ_POSITIONS, "")
            .split(","))
            .map(String::trim)
            .toList();
      }
      // If someone passes a blank string, the length here is still 1...
      if (agentDevicePositions.stream().anyMatch(String::isEmpty)) {
        throw new IllegalArgumentException("Position configs have a configuration which is empty");
      } else if (agentDevicePositions.stream().anyMatch(s -> s.length() > 256)) {
        throw new IllegalArgumentException("Position configs have a configuration which is too long");
      }

      String defaultPosition = configuration.getProperty(CAPTURE_PTZ_POSITIONS_DEFAULT);
      if (null == defaultPosition) {
        throw new IllegalArgumentException("Device position has no default");
      } else if (defaultPosition.isBlank()) {
        throw new IllegalArgumentException("Device position has an empty default");
      } else if (!agentDevicePositions.contains(defaultPosition)) {
        throw new IllegalArgumentException("Specified device position default does not exist in the options");
      }

      capabilitiesProperties.setProperty(CAPTURE_PTZ_POSITIONS,
          String.join(",", agentDevicePositions));
      capabilitiesProperties.setProperty(CAPTURE_PTZ_POSITIONS_DEFAULT, defaultPosition.trim());
    }

    if (configuration.containsKey(CAPTURE_CONTENT_CONFIG)) {
      //GDLGDL: Do we want to define a maximum number of options here?
      List<String> agentContent;
      if (configuration.get(CAPTURE_CONTENT_CONFIG) instanceof Collection) {
        agentContent = ((Collection<String>) configuration.get(CAPTURE_CONTENT_CONFIG)).stream()
            .map(String::trim)
            .toList();
      } else {
        agentContent = Arrays.stream(configuration.getProperty(CAPTURE_CONTENT_CONFIG, "")
                .split(","))
            .map(String::trim)
            .toList();
      }
      // If someone passes a blank string, the length here is still 1...
      if (agentContent.stream().anyMatch(String::isEmpty)) {
        throw new IllegalArgumentException("Content configs have a configuration which is empty");
      } else if (agentContent.stream().anyMatch(s -> s.length() > 256)) {
        throw new IllegalArgumentException("Content configs have a configuration which is too long");
      }

      String defaultContent = configuration.getProperty(CAPTURE_CONTENT_CONFIG_DEFAULT);
      if (null == defaultContent) {
        throw new IllegalArgumentException("Content configuration has no default");
      } else if (defaultContent.isBlank()) {
        throw new IllegalArgumentException("Content configuration has an empty default");
      } else if (!agentContent.contains(defaultContent)) {
        throw new IllegalArgumentException("Specified content configuration default does not exist in the options");
      }

      capabilitiesProperties.setProperty(CAPTURE_CONTENT_CONFIG,
          String.join(",", agentContent));
      capabilitiesProperties.setProperty(CAPTURE_CONTENT_CONFIG_DEFAULT, defaultContent.trim());
    }

    // These, assuming they match the regex, are passed through unmodified since they're vendor tools
    List<String> vendorKeys = configuration.stringPropertyNames().stream()
        .filter(s -> s.startsWith(CAPTURE_EXTENSION_PREFIX))
        .toList();
    if (vendorKeys.stream().anyMatch(Predicate.not(s -> s.matches("X-[A-Za-z0-9._-]{1,256}")))) {
      throw new IllegalArgumentException(
          "Vendor extension keys have a key that is too long or contains invalid characters");
    }
    for (String key : vendorKeys) {
      String value = configuration.getProperty(key);
      if (value.isEmpty()) {
        throw new IllegalArgumentException("Vendor extension keys have an empty value");
      } else if (value.length() > 256) {
        throw new IllegalArgumentException("Vendor extension key value is too long");
      }
      capabilitiesProperties.setProperty(key, value.trim());
    }
  }

  public AgentVersion getVersion() {
    return getVersion(configurationProperties);
  }

  public AgentVersion getVersion(Properties configuration) {
    if (configuration != null) {
      Set<String> requiredKeys2x = Set.of(
          VENDOR_NAME,
          VENDOR_MODEL,
          VENDOR_FIRMWARE,
          VENDOR_HARDWARE,
          AGENT_VERSION);

      Set<String> configs = configuration.stringPropertyNames().stream()
          .filter(requiredKeys2x::contains).collect(Collectors.toSet());
      // Ensure there are four strings, and that they're all between 1 and at most 256 characters
      boolean hasRequired2xKeys = configs.size() == 5
          // Strings must be at least 1 character, and less than 256
          && configs.stream()
          .map(configuration::getProperty)
          .map(String::length)
          .allMatch(i -> i > 0 && i <= 256);

      // An agent can only be a 2.x agent if it *wants* to be.
      if (hasRequired2xKeys
          && AgentVersion.fromVersion(configuration.getProperty(AGENT_VERSION)).equals(AgentVersion.VERSION_2)) {
        return AgentVersion.VERSION_2;
      }
    }
    return AgentVersion.VERSION_1;
  }

  /**
   * Post load method to load the capabilities from a string to the properties object
   */
  @SuppressWarnings("unused")
  @PostLoad
  private void loadCaps() {
    configurationProperties = new Properties();
    if (configurationString == null) {
      log.info("No configuration properties set yet for '{}'", name);
    } else {
      try {
        configurationProperties.load(new StringReader(this.configurationString));
        this.setConfiguration(configurationProperties);
      } catch (IllegalArgumentException e) {
        log.warn("Illegal argument exception when loading {}'s capabilities", name, e);
      } catch (IOException e) {
        log.warn("Unable to load agent {}'s capabilities, IO exception occurred.", name, e);
      }
    }
  }

  /**
   * {@inheritDoc}
   *
   * @see java.lang.Object#equals(java.lang.Object)
   */
  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o instanceof AgentImpl) {
      return name.equals(((AgentImpl) o).name);
    } else {
      return false;
    }
  }

  /**
   * {@inheritDoc}
   *
   * @see java.lang.Object#hashCode()
   */
  @Override
  public int hashCode() {
    return name.hashCode();
  }
}
