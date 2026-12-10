Capture Agent Configuration
===========================

Opencast's capture agent configuration system is a two legged system, where the
[agent tells the core](#agent-to-core-configuration) what it can do, and the core generates calendaring data containing
[agent configuration directives](#capture-agent-configuration-from-scheduling-data-) which tells the agent what, and how
it should capture.

Agent to Core Configuration
===========================

The configuration your agent sends to the core defines the possibilities presented to an admin in the Opencast user
admin interface, especially when scheduling.  As such, it is vital that your agent's configuration be complete, and
accurate.  This configuration information *MUST* be sent at least once on agent start, as outlined in the
[core agent docs](capture-agent.md), and *SHOULD* be sent any time the agent's configuration has changed.


Required Configuration Keys
---------------------------

A CA API 2.x agent *MUST* populate the following keys with human readable strings of between 1 and 256 UTF8 characters.

- `vendor.name`: Set to the capture agent vendor's name
- `vendor.model`: Set to the capture agent's model
- `vendor.hardware`: Set to the capture agent's hardware revision
- `vendor.firmware`: Set to the capture agent's firmware revision
- `opencast.agent.version`: Set the desired agent version.  Currently supported values are `2`.

Agent which do not populate all of these keys will be treated as CA API 1.x agents.

Suggested Configuration Keys
----------------------------

Agents *SHOULD* at their discretion, include the following keys

- `address`: Set to the URL of the capture agent's web UI, if any.  This will be visible in the admin UI, though it may
  not be directly accessible for admins due to network configurations.
- `capture.device.timezone`: Set to the agent's local timezone.  This is added to the dublincore metadata as the agent's
  timezone and used for conflict detection during scheduling.  Agents which do not send this will default to the core's
  timezone.  Parsed with Java's `TimeZone.getTimeZone`.

Basic Capture Inputs
--------------------

Your agent *SHOULD* populate a list of input device names in the key `capture.device.names`.  Agents which support
dynamically enabling and disabling inputs *MUST* populate this key with a comma separate list of inputs.  Agents which
do not support this, or do not have more than one input can omit this key completely.  Agents process the value of this
key to control the captured inputs.  Agents which receive device names which are not present, or a blank value *MUST*
capture with all available inputs as a fallback case.

Capture Mode Keys
-----------------

Your agent *MUST* populate at least one of the following keys with a `true`

- `capture.local.capable`: Whether the CA is capable of capturing to local storage
- `capture.stream.capable`: Whether the CA is capable of streaming its inputs to a remote server

Agents which do not populate at least one of these keys are rejected with an HTTP 400.


Capture Autostart
-----------------

Agents which support priming their capture pipline(s), but not actually storing/streaming data at event start can
indicate such support by setting `true` for the flag `capture.local.canstartpaused` for local capture, and
`capture.stream.canstartpaused` for streaming.  Both flags require their respective `capable` flags to be set, and will
otherwise be ignored.

If your device indicates this support it must provide a vendor specified way to trigger the actual capture of data.
Agents in this paused state *MAY* instead choose to replace their inputs with a vendor specified waiting image or video
rather than not capturing.  In either case, the end time of the event should remain the same.  In the case of an event
which is never completely started, this will lead to data loss, however Opencast's scheduling system does not account
for agent-led schedule alterations.



Capture Stream Configurations
-----------------------------

An agent which supports streaming can define one or more capture stream configurations for per-event configuration.
If your agent supports this it should provide a set of comma delimited plain text strings, each no longer than 32 utf8
characters, under the `capture.stream.configuration` agent configuration key.  These strings are vendor specific, but
should generally indicate frame size and rate, as well as bitrate.

If your agent supports streaming configurations, it must also specify a `capture.stream.configuration.default` value,
and this value MUST be present in the `capture.stream.configuration` list.  This value is presented to the
user as the chosen by default value in the scheduling UI.  Agents MUST use this default in cases where the scheduling
data received from Opencast contains a configuration not currently present on the device.  Agents which do not support
stream configurations can silently ignore stream configurations if an event contains them.

If your agent does not support per-event stream configuration, you must omit both configuration keys.  Agents which
attempt to configure an empty list, pass one or more configurations longer than 32 utf8 characters, or omit the default
will be rejected with an HTTP 400.


Capture Device Positions
------------------------

An agent which supports directly controlling PTZ cameras can define one or more device positions.  If your agent
supports this it should provide a set of comma delimited plain text strings, each no longer than 256 utf8 characters,
under the `capture.ptz.positions` agent configuration key.  These strings are vendor specific, but you should expect
these to be directly visible to Opencast administrative users and thus be clear for end users.

If your agent supports controlling PTZ cameras, it must also specify a `capture.ptz.positions.default` value,
and this value MUST be present in the `capture.ptz.positions` list.  This value is presented to the
user as the chosen by default value in the scheduling UI.  Agents MUST use this default in cases where the scheduling
data received from Opencast contains a position not currently present on the device.  Agents which do not support
device positions can silently ignore device position configurations if an event contains them.

If your agent does not support controlling PTZ cameras, you must omit both configuration keys.  Agents which
attempt to configure an empty list, pass one or more configurations longer than 256 utf8 characters, or omit the default
will be rejected with an HTTP 400.


Capture Device Content
----------------------

An agent which supports onboard frame composition can define one or more content configurations.  Frame composition
includes, but is not limited to, embedding multiple inputs into a single frame, applying watermarks, and applying
filters to the resulting outputs.  This configuration value supersedes any capture input options provided to an agent.
In other words, if `capture.device.names` contains both inputs A, and B, but the content configuration specifies to
only capture from input B, then input A's data *MUST* not be recorded.  Note that a content configuration *MAY*
configure different inputs for different capture outputs.  For example, a configuration indicating to capture all
inputs to separate files, but only stream a single input is something your device is allowed to support.  If your agent
supports this it should provide a set of comma-delimited plain text strings, each no longer than 256 utf8 characters,
under the `capture.content.config` agent configuration key.  These strings are vendor specific, but you should expect
these to be directly visible to Opencast administrative users and thus be clear for end users.

If your agent supports onboard frame composition, it must also specify a `capture.content.config.default` value,
and this value MUST be present in the `capture.content.config` list.  This value is presented to the
user as the chosen by default value in the scheduling UI.  Agents MUST use this default in cases where the scheduling
data received from Opencast contains a position not currently present on the device.  Agents which do not support
content composition can silently ignore content composition configurations if an event contains them.

If your agent does not support onboard frame composition, you must omit both configuration keys.  Agents which
attempt to configure an empty list, pass one or more configurations longer than 256 utf8 characters, or omit the default
will be rejected with an HTTP 400.


Additional Vendor Configuration Keys
------------------------------------

Capture agent vendors *MAY* defined their own keys, provided these keys are prefixed with `X-$vendor_name` (cf.
`X-pyca`), and neither the key names, nor the key's value exceed 256 utf8 characters.  If any key, or value does not
meet these criterial the agent will be rejected with an http 400.  These keys are ignored by the core, aside from
passing them through with the rest of the agent configuration.


Capture Agent Input Selection
=============================

Capture agents usually run autonomous with a minimum of user interaction.
One of the few ways for users to interact is the optional input selection which may be shown when scheduling events.
It allows capture agents to present a set of inputs which users can select for each event
and which are returned to the capture agent as part of the schedule.

A capture agent may specify and change potential inputs at any time.
Users will select inputs when scheduling at which point the selection is stored and will not be updated by future
capture agent specification changes.


Setting Input Options
---------------------

For setting input options, the capture agent can use the REST endpoint `POST /agents/{name}/configuration`.

The payload must represent Java properties and can be provided as JSON or XML.
The configuration key used for input selection is `capture.device.names`.
The value for this key is a comma separated list of options.

For example, to define three options `input a`, `input b` and `something else`, send a payload like this:

```json
{"capture.device.names":"input a,input b,something else"}
```

Use [the REST docs](https://develop.opencast.org/docs.html?path=/capture-admin#setAgentStateConfiguration-4)
to try this.

from now one, the options will automatically show up as input fields in the admin interface when the capture agent is
selected:

![Admin interface input selection](input-selection.png)


Receiving the selection
-----------------------

Capture agents get the selection as part of the scheduling information they retrieve via `GET /recordings/calendars`.
Each event may contain these selections.
They are encoded as a Java property file named `org.opencastproject.capture.agent.properties`.
It is up to the capture agent to act on these or not.

```ical
BEGIN:VCALENDAR
...
BEGIN:VEVENT
...
ATTACH;FMTTYPE=application/text;VALUE=BINARY;ENCODING=BASE64;X-APPLE-FILENAME=org.opencastproject.capture.agent.properties:Y2FwdHVyZS5kZXZpY2UubmFtZXM9aW5wdXQgYSxzb21ldGhpbmcgZWxzZQpvcmcub3BlbmNhc3Rwcm9qZWN0LndvcmtmbG93LmRlZmluaXRpb249ZmFzdApvcmcub3BlbmNhc3Rwcm9qZWN0LndvcmtmbG93LmNvbmZpZy5zdHJhaWdodFRvUHVibGlzaGluZz10cnVlCmV2ZW50LmxvY2F0aW9uPWV4YW1wbGUKZXZlbnQudGl0bGU9VGVzdAo=
...
```

Decoding this, the properties file may again contain a key `capture.device.names` with all selected options as comma
separated list:

```properties
capture.device.names=input a,something else
```
