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

import static org.opencastproject.capture.admin.api.AgentState.CAPTURING;
import static org.opencastproject.capture.admin.api.AgentState.IDLE;
import static org.opencastproject.security.api.DefaultOrganization.DEFAULT_ORGANIZATION_ID;

import org.opencastproject.capture.CaptureParameters;
import org.opencastproject.capture.admin.api.Agent;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.util.Properties;
import java.util.Set;

public class AgentTest {
  private Agent agent = null;
  private Long time = 0L;

  @Before
  public void setUp() {
    agent = new AgentImpl("test", DEFAULT_ORGANIZATION_ID, IDLE, "http://localhost/", new Properties());
    Assert.assertNotNull(agent);
    time = agent.getLastHeardFrom();
  }

  @After
  public void tearDown() {
    agent = null;
    time = 0L;
  }

  @Test
  public void correctInformation() {
    Assert.assertEquals("test", agent.getName());
    Assert.assertEquals(IDLE, agent.getState());
    Assert.assertEquals("http://localhost/", agent.getUrl());
  }

  @Test
  public void changedInformation() throws InterruptedException {
    Assert.assertEquals("test", agent.getName());
    Assert.assertEquals(IDLE, agent.getState());
    Assert.assertEquals(time, agent.getLastHeardFrom());

    Thread.sleep(1);
    agent.setState(CAPTURING);

    Assert.assertEquals("test", agent.getName());
    Assert.assertEquals(CAPTURING, agent.getState());
    Thread.sleep(1);
    if (agent.getLastHeardFrom() <= time || agent.getLastHeardFrom() > System.currentTimeMillis()) {
      Assert.fail("Invalid checkin time");
    }
  }

  @Test
  public void onlyKeysStartingWithTheDevicePrefixBecomeCapabilities() {
    Properties configuration = new Properties();
    configuration.setProperty(CaptureParameters.CAPTURE_DEVICE_NAMES, "CAMERA");
    configuration.setProperty(CaptureParameters.CAPTURE_DEVICE_PREFIX + "CAMERA.src", "/dev/video0");
    configuration.setProperty("legacy." + CaptureParameters.CAPTURE_DEVICE_PREFIX + "CAMERA.src", "/dev/video9");

    agent.setConfiguration(configuration);

    Properties capabilities = agent.getCapabilities();
    Assert.assertEquals("CAMERA", capabilities.getProperty(CaptureParameters.CAPTURE_DEVICE_NAMES));
    Assert.assertEquals("/dev/video0",
        capabilities.getProperty(CaptureParameters.CAPTURE_DEVICE_PREFIX + "CAMERA.src"));
    Assert.assertFalse("A key merely containing the device prefix must not become a capability",
        capabilities.containsKey("legacy." + CaptureParameters.CAPTURE_DEVICE_PREFIX + "CAMERA.src"));
  }

  @Test
  public void capsTrimDeviceNames() {
    Properties configuration = new Properties();
    Properties configurationOnly = new Properties();
    configurationOnly.setProperty(CaptureParameters.AGENT_VERSION, "2");
    configurationOnly.setProperty(CaptureParameters.VENDOR_NAME, "test");
    configurationOnly.setProperty(CaptureParameters.VENDOR_MODEL, "test");
    configurationOnly.setProperty(CaptureParameters.VENDOR_HARDWARE, "test");
    configurationOnly.setProperty(CaptureParameters.VENDOR_FIRMWARE, "test");
    Properties capabilitiesOnly = new Properties();
    capabilitiesOnly.setProperty(CaptureParameters.CAPTURE_LOCAL_CAPABLE, "true");
    capabilitiesOnly.setProperty(CaptureParameters.CAPTURE_DEVICE_NAMES, " CAMERA,  mic");
    capabilitiesOnly.setProperty(CaptureParameters.CAPTURE_DEVICE_PREFIX + "CAMERA.src", "/dev/video0");
    configuration.putAll(configurationOnly);
    configuration.putAll(capabilitiesOnly);

    Properties returnedCapabilities = new Properties();
    returnedCapabilities.putAll(capabilitiesOnly);
    returnedCapabilities.setProperty(CaptureParameters.CAPTURE_DEVICE_NAMES, "CAMERA, mic");
    returnedCapabilities.setProperty(CaptureParameters.CAPTURE_LOCAL_CANSTARTPAUSED, "false");
    returnedCapabilities.setProperty(CaptureParameters.CAPTURE_STREAM_CAPABLE, "false");
    returnedCapabilities.setProperty(CaptureParameters.AGENT_VERSION, "2");

    Properties returnedConfiguration = new Properties();
    returnedConfiguration.putAll(configurationOnly);
    returnedConfiguration.putAll(returnedCapabilities);

    agent.setConfiguration(configuration);

    Assert.assertEquals("Device names must be trimmed via getInputs", Set.of("CAMERA", "mic"), agent.getInputs());
    Assert.assertEquals("Device names must be trimmed and not ", returnedCapabilities, agent.getCapabilities());
    Assert.assertEquals("Device names must be trimmed via getInputs", returnedConfiguration, agent.getConfiguration());
  }
}
