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

package org.opencastproject.capture;

/**
 * Contains properties that the ConfigurationManager refer. These properties should exist in the configuration file on
 * the local machine as well as the centralised server.
 */
public interface CaptureParameters {

  /** Added by Opencast internally, this will appear in your agent properties and tell you which agent version
   * Opencast thinks you are running.  This will be a '1' for pre-CA API 2.x agents, and '2' for CA API 2.x agents.
   */
  String AGENT_VERSION = "opencast.agent.version";

  /** Agent configuration property indicating how the agent was registered */
  String AGENT_REGISTRATION_TYPE = "org.opencastproject.registration.type";

  /** Agent configuration value indicating ad-hoc registration */
  String AGENT_REGISTRATION_TYPE_ADHOC = "ad-hoc";

  /** The key for the workflow definition, if any, in the capture properties attached to the iCal event */
  String INGEST_WORKFLOW_DEFINITION = "org.opencastproject.workflow.definition";

  /** The url for the capture agent's web UI, if present */
  String AGENT_ADDRESS = "address";

  /** The local timezone for the agent */
  String AGENT_TIMEZONE = "capture.agent.timezone";

  /** The key for the capture agent vendor's name */
  String VENDOR_NAME = "vendor.name";

  /** The key for the capture agent's model */
  String VENDOR_MODEL = "vendor.model";

  /** The key for the capture agent's firmware information */
  String VENDOR_FIRMWARE = "vendor.firmware";

  /** The key for the capture agent's hardware information */
  String VENDOR_HARDWARE = "vendor.hardware";

  /**
   * A binary flag indicating whether the device can capture locally.  This or {@link CAPTURE_STREAM_CAPABLE} is
   * required when registering a 2.x agent.  Most agents will have this set to true, but unless your agent registers as
   * local capable Opencast will not assume that local captures are available.
   * <br/>
   * This key is used by the agent to indicated to Opencast whether it supports local capture (true), or not (false).
   * This key is required when registering an agent.
   */
  String CAPTURE_LOCAL_CAPABLE = "capture.local.capable";

  /**
   * A binary flag indicating that the device can start recording in a paused state.  This would prime any local
   * encoding pipelines, but *not* start actually storing data locally until a manual, vendor specific start signal
   * (ie, button press, or some other vendor specific input) occurs.  When registering an agent, if this is omitted it
   * is assumed to be false (ie, feature is not supported)!
   * <br/>
   * This key is used by the agent to indicate to Opencast whether it supports starting local capture in a paused state
   * (true), or not (false).
   */
  String CAPTURE_LOCAL_CANSTARTPAUSED = "capture.local.canstartpaused";

  /**
   * A binary flag indicating that the device should record locally for an event.  If the agent does not support this
   * then the agent should set both itself and the event into error states.
   * <br/>
   * This key is used by the scheduling system to indicate to the agent whether it should record locally (true), or not
   * (false).  If this key is false, the agent does not need to consider the value of {@link CAPTURE_LOCAL_AUTOSTART}.
   */
  String CAPTURE_LOCAL_ENABLE = "capture.local.enable";

  /**
   * A binary flag indicating whether the device should start recording locally at the beginning of the event, or wait
   * for a manual, vendor specific start (ie, button press, or some other vendor specific input).
   * <br/>
   * This key is used by the scheduling system to indicate to the agent whether it should start capturing immediately
   * (true), or wait for a signal (false).
   */
  String CAPTURE_LOCAL_AUTOSTART = "capture.local.autostart";

   /**
   * A binary flag indicating whether the device supports streaming.  This or {@link CAPTURE_LOCAL_CAPABLE} is
   * required when registering a 2.x agent.  Opencast assumes that your agent does not support streaming unless
   * explicitly informed during agent registration.
   * <br/>
   * This key is used by the agent to indicated to Opencast whether it supports streaming (true), or not (false).
   * This key is required when registering an agent.
   */
  String CAPTURE_STREAM_CAPABLE = "capture.stream.capable";

  /**
   * A binary flag indicating that the device can start streaming in a paused state.  This would prime any local
   * encoding pipelines, and output connections but *not* start actually sending data until a manual, vendor specific
   * start signal (ie, button press, or some other vendor specific input) occurs.  If your agent supports a waiting
   * image, it may send the stream containing that image while the event is in the paused state.  When registering an
   * agent, if this is omitted it is assumed to be false (ie, feature is not supported)!
   * <br/>
   * This key is used by the agent to indicate to Opencast whether it supports starting in a paused state (true), or not
   * (false).
   */
  String CAPTURE_STREAM_CANSTARTPAUSED = "capture.stream.canstartpaused";

  /**
   * A binary flag indicating that the device should start streaming for an event.  If the agent does not support this
   * then the agent should set both itself and the event into error states.
   * <br/>
   * This key is used by the scheduling system to indicate to the agent whether it should stream (true), or not
   * (false).  If this key is false, the agent does not need to consider the value of {@link CAPTURE_STREAM_AUTOSTART}.
   */
  String CAPTURE_STREAM_ENABLE = "capture.stream.enable";

  /**
   * A binary flag indicating that the device should start streaming its capture at the beginning of the event, or wait
   * for a manual, vendor specific start (ie, button press, or some other vendor specific input).
   * <br/>
   * This key is used by the scheduling system to indicate to the agent whether it should start streaming immediately
   * (true), or wait for a signal (false).
   */
  String CAPTURE_STREAM_AUTOSTART = "capture.stream.autostart";

  /** A comma delimited list of bitrates and frame sizes supported by the CA's streaming system. */
  String CAPTURE_STREAM_CONFIGURATION = "capture.stream.configuration";

  /**
   * The default configuration that should be displayed to the user.  This must match one of the configurations listed
   * in the {@link CAPTURE_STREAM_CONFIGURATION}, and will cause a registration failure if it does not.  In the case
   * that an agent receives calendaring data with a selected configuration which does not lie within its options, it
   * must fall back to using its default configuration.
   */
  String CAPTURE_STREAM_CONFIGURATION_DEFAULT = "capture.stream.configuration.default";

  /** A command delimited list of PTZ positions supported by the CA. */
  String CAPTURE_PTZ_POSITIONS = "capture.ptz.positions";

  /**
   * The default position that should be displayed to the user.  This must match one of the positions listed
   * in the {@link CAPTURE_PTZ_POSITIONS}, and will cause a registration failure if it does not.  In the case
   * that an agent receives calendaring data with a selected positions which does not lie within its options, it
   * must fall back to using its default position.
   */
  String CAPTURE_PTZ_POSITIONS_DEFAULT = "capture.ptz.positions.default";

  /** A comma delimited list of frame composition options supported by the CA. */
  String CAPTURE_CONTENT_CONFIG = "capture.content.config";

  /**
   * The default content config that should be displayed to the user.  This must match one of the content configs listed
   * in the {@link CAPTURE_CONTENT_CONFIG}, and will cause a registration failure if it does not.  In the case
   * that an agent receives calendaring data with a selected content config which does not lie within its options, it
   * must fall back to using its default content config.
   */
  String CAPTURE_CONTENT_CONFIG_DEFAULT = "capture.content.config.default";

  /** The vendor specific extension prefix for anything a CA might need that's not otherwise defined */
  String CAPTURE_EXTENSION_PREFIX = "X-";

  /** A comma delimited list of the friendly names for capturing devices */
  String CAPTURE_DEVICE_NAMES = "capture.device.names";

  /** String prefix used when specify capture device properties */
  String CAPTURE_DEVICE_PREFIX = "capture.device.";

}
