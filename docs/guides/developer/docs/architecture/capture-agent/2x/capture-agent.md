Introduction
============

This guide describes the communication protocol between Opencast and a CA API 2.x compatible Capture Agent.  For the
sake of simplicity, the following variables are used throughout this guide:

- `$HOST` is your core's base URL, generally where the admin interface is located
- `$AGENT_NAME` is the agent's name
- `$RECORDING_ID` is the recording's ID


Basic Rules
-----------

- The core *MUST NOT* attempt to connect to the agent, communication is always happening from  agent to core
- The agent *MUST* get its endpoint locations from the service registry
- The agent *MUST* send its configuration and state to the core upon startup
- The agent *MUST* try to send its recording state(s) to the core on a regular basis during recordings
- The agent *MUST* attempt to update its calendaring data regularly
- The agent *MUST* capture with all available inputs if no inputs are selected
- The agent *MUST* send its capabilities to the core when they change
- The agent *SHOULD* send its state to the core on a semi regular basis
- The agent *MAY* tell the core the address of its web interface


Quick Overview
--------------

The following list gives a short overview over the communication between agent and core. Remember, it is up to the agent
to initiate the connections. Also note that ideally some operations may run in parallel.

- [register the agent with the core](#registering-your-capture-agent)
- in parallel:
    - every period of time
        - [request updated calendaring data](#updating-calendar-data)
    - when the agent configuration changes
        - [notify the core](#updating-agent-configuration) 
    - when a recording is scheduled
        - start [capturing/streaming](#capture) as appropriate 
        - set [agent](#setting-agent-state) and [recording](#setting-recording-state) state
    - when a recording is complete (whether scheduled or user-interrupted via external input)
        - set [agent](#setting-agent-state) and [recording](#setting-recording-state)  state
        - [fetch updated ingest endpoints](#endpoint-configuration)
        - [ingest recording](#ingest-upload-recording)
        - FIXME: we say that states should be set, but not to WHAT
        - set [agent](#setting-agent-state) and [recording](#setting-recording-state) state


API Stability
-------------

The Opencast community takes care to avoid any disruptive modifications to the APIs described in this document to
prevent hardware integrations from breaking since they are notoriously hard to update once deployed. This means that you
can assume the API to be stable for a long time. The same is not true for other parts of the API and you should
therefore avoid integrating hardware with other parts of Opencast's API.


Authentication
--------------

Opencast supports two types of authentication which can be used by capture agents:

- HTTP Basic authentication used for both front-end users and integrations.
- HTTP Digest authentication which is historically used for machine-to-machine communication.

With CA API 2.0 we now highly recommend HTTP Basic authentication for capture agent use.  While this is not currently
enforced and digest auth will still work, we are considering a number of other upgrades which may remove digest
authentication in the near future.  Do not build new Opencast integrations which depend on digest authentication, since
this support may disappear within the lifetime of your devices.

HTTP Basic authentication can be used with users defined via web-interface or via any regular user provider. A request
using HTTP Basic does not need to specify any additional headers:

    curl -u admin:opencast https://develop.opencast.org/info/me.json


HTTP Digest authentication is the legacy option for capture agents. It is still widely used today and will continue to
be supported. HTTP Digest is more complicated and has the disadvantage that users need to be specified separately in the
backend. There is a global HTTP Digest user with admin privileges but specific capture agent users with limited
privileges can be defined as well.

When using HTTP Digest authentication, you need to send the additional header `X-Requested-Auth: Digest`:

    curl --digest -u opencast_system_account:CHANGE_ME -H "X-Requested-Auth: Digest" \
      https://develop.opencast.org/info/me.json

Whatever authentication method you choose to implement – maybe even both, allowing users to choose for themselves –
please clearly specify what authentication you expect since administrators have to provide different types of users
which can easily lead to usability problems if not clearly marked.


Action Details
--------------

This is a detailed description of the steps described in the quick overview section.

For details about the REST endpoints, please *always* consult the Opencast REST documentation which can be found in the
top-right corner of the administrative user interface of each running Opencast instance.  All capture agent API 2.x+
endpoints now use JSON, with the exception of the ingest endpoints which will still return XML.  That XML need not be
parsed directly by the agent unless desired by the agent developer.


### Registering your capture agent

The first step for every capture agent is to register itself with the Opencast core.  This is done by sending an HTTP
POST containing the agent's configuration data in JSON to `${HOST}/capture-agent/register/${AGENT_NAME}`.  This initial
POST will record the agent's configuration data in the core, as well as set its state.  This POST will return with one
of four http codes:

| Code | Meaning | Body |
|------|---------|------|
| 200 | Registration successful | The agent's configuration data.  Advanced agents should validate that their expected configuration matches what the core has accepted. |
| 400 | Invalid name or configuration data | The reason for the rejection | 
| 409 | Agent by that name already exists | None |

Once registered, an agent can be scheduled against immediately.

Example request using cURL
<details>

The following will create a very basic agent named `test` on `localhost` 

```
curl -f --digest -u 'opencast_system_account:CHANGE_ME' -H 'X-Requested-Auth: Digest' http://localhost/capture-agent/register/test --json '{
  "opencast.agent.version": "2",
  "vendor.name": "my vendor name",
  "vendor.model": "my model",
  "vendor.firmware": "my firmware",
  "vendor.hardware": "my hardware",
  "capture.local.capable": "true",
  "capture.stream.capable": "false"
}'
```

</details>


### Updating agent configuration

Capture agents whose configurations change *MUST* report their updated configurations to the core by sending an HTTP PUT
with their updated configuration to

    ${HOST}/capture-agent/agent/${AGENT_NAME}/configuration

This configuration object is in the same format as the registration process, and will be responded to with one of the
following response types.

| Code | Meaning | Body |
|------|---------|------|
| 200 | Update successful | The agent's updated configuration data.  Advanced agents should validate that their expected configuration matches what the core has accepted. |
| 400 | Invalid name or configuration data | The reason for the rejection |
| 404 | The agent does not exist, use the registration endpoint | The reason for the rejection   |

Example update request using cURL
<details>

The following will update the agent named `test` on `localhost`

```
curl -f --digest -u 'opencast_system_account:CHANGE_ME' -H 'X-Requested-Auth: Digest' http://localhost/capture-agent/agent/test/configuration -X PUT --json '{
  "opencast.agent.version": "2",
  "vendor.name": "bash",
  "vendor.model": "model",
  "vendor.firmware": "dunno",
  "vendor.hardware": "none",
  "capture.local.capable": "true",
  "capture.stream.capable": "true",
  "capture.device.names": "alpha,beta",
  "capture.stream.configuration": ["d","e","f"],
  "capture.stream.configuration.default": "f",
  "capture.ptz.positions": ["a", "b", "c"],
  "capture.ptz.positions.default": "a",
  "capture.content.config": ["g","h","i"],
  "capture.content.config.default": "h"
}'
```

</details>

### Updating calendar data

The calendar *MUST* be retrieved by sending an HTTP GET request to

    ${HOST}/capture-agent/calendar?agentid=<name>

The format returned is JSON. The file contains all scheduled upcoming recordings the capture agent should handle.
The output will contain a JSON array of event objects, which look like this:

```
[
  {
    "data": {
      "agentConfig": {
        "capture.content.configuration": "g, h, i",
        "capture.content.configuration.default": "h",
        "capture.device.names": "alpha,beta",
        "capture.local.canstartpaused": "false",
        "capture.local.capable": "true",
        "capture.local.enable": "false",
        "capture.ptz.positions": "a",
        "capture.ptz.positions.default": "a",
        "capture.stream.canstartpaused": "false",
        "capture.stream.capable": "true",
        "capture.stream.configuration": "d",
        "capture.stream.configuration.default": "f",
        "capture.stream.enable": "false",
        "event.location": "test",
        "event.title": "Test Title",
        "opencast.agent.version": "2",
        "org.opencastproject.workflow.config.straightToPublishing": "true",
        "org.opencastproject.workflow.definition": "fast",
        "vendor.firmware": "my firmware version",
        "vendor.hardware": "my hardware version",
        "vendor.model": "my model",
        "vendor.name": "my vendor"
      },
      "agentId": "test",
      "endDate": "2026-12-29T20:55:00Z",
      "eventId": "b46ee6e1-942e-45d4-9d8d-7980496ba828",
      "presenters": [],
      "recording": {},
      "startDate": "2026-12-29T20:00:00Z",
       "workflowProperties": {
        "straightToPublishing": "true"
      }
    },
    "episode-dublincore": "<?xml version=\"1.0\" encoding=\"UTF-8\"?><dublincore xmlns=\"http://www.opencastproject.org/xsd/1.0/dublincore/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n    <dcterms:created>2026-12-08T18:00:00.000Z</dcterms:created>\n    <dcterms:publisher>Administrator</dcterms:publisher>\n    <dcterms:spatial>test</dcterms:spatial>\n    <dcterms:temporal xsi:type=\"dcterms:Period\">start=2026-12-08T18:00:00Z; end=2026-12-08T18:55:00Z; scheme=W3C-DTF;</dcterms:temporal>\n    <dcterms:title>Test Title</dcterms:title>\n</dublincore>\n"
  }
]
```

Other date formats are available
<details>

Timestamps:  Adding `&timestamp=true` to the URL above changes the `startDate` and `endDate` values to epoch timestamps
with millisecond precision.  As an example, the same event above renders as

```
      [...]
      "endDate": 1798577700000,
      "eventId": "b46ee6e1-942e-45d4-9d8d-7980496ba828",
      "presenters": [],
      "recording": {},
      "startDate": 1798574400000,
      [...]
```

</details>

The JSON event contains start and end dates, metadata catalogs, the required ingest UID for the event `$RECORDING_ID`,
and additional capture agent properties which the agent needs to parse and react to.

In most cases, this means the data you are interested in per event are:

- `data.startDate`: Date to start the recording at
- `data.endDate`: Date at which to stop the recording
- `data.eventId`: Recording identifier used for updating the recording status and associating uploads with a scheduled event
- `data.agentId`: This should always match your agent's name
- `data.agentconfig`: Agent properties which should be parsed by the agent, acted upon, and also ingested with the
  captured media at ingest time.  This object contains both capture agent configuration commands (see
  [Capture Agent Configuration](capture-agent-configuration.md) for details), and Opencast workflow variables which are required to successfully
  process the ingested event.

This endpoint will always return an HTTP 200 with at minimum an empty JSON array if no events match the query, with the
exception of ETag support below.

Depending on the amount of recordings scheduled for the particular capture agent, this calendar data may become very
large. That is why there are two ways of limiting the amount of necessary data to transfer and process:

1. Sending the optional parameter `cutoff` to limit the schedule to a particular time span in the future.

       ${HOST}/capture-agent/calendar?agentid=<name>&cutoff=<time>

   The value for cutoff is a Unix timestamp in milliseconds from now. Events beginning after this time will not be
   included in the returned schedule.

2. Use the HTTP ETag and If-Not-Modified header to have Opencast only sent schedules when they have actually changed.


### Setting agent state

A capture agent *MUST* regularly send its state to the core by sending an HTTP POST request to: 

    ${HOST}/capture-agent/agents/${AGENT_NAME}/state

which includes the following JSON structure in the following form

    {
        "state": "idle"
    }

The core will respond in one of the following

| Code | Meaning | Body |
|------|---------|------|
| 200 | Update successful | blank |
| 400 | Invalid state | The state must be one defined in AgentState |
| 404 | The agent does not exist | Unknown agent |


### Setting recording state

A capture agent *MUST* regularly send its state to the core by sending an HTTP POST request to:

    ${HOST}/capture-agent/recording/${RECORDING_ID}/state

which includes the following JSON structure in the following form

    {
        "state": "capturing"
    }

The core will respond in one of the following

| Code | Meaning | Body |
|------|---------|------|
| 200 | Update successful | blank |
| 400 | Invalid state | The state must be one defined in RecordingState |
| 404 | The recording does not exist | Unknown recording |


### Capture

This task is device specific.  Prior to beginning capture the agent *MUST* do whatever local reconfiguration is
necessary, when it supports that configuration option.  For 2.x agents, if they encounter a configuration option which
they do not support they *MUST* capture with as close to the desired capture configuration as possible, falling back to
blindly recording all inputs in the worst case.  Configuration options which are entirely unsupported can be ignored by
the agent.

As an example, we consider a 2.x agent which only supports immediate local capture and streaming.  This agent is given a
schedule with an event which calls for starting both local and streaming capture in a paused mode, and a change to the
PTZ camera position.  The agent must fall back to starting both local and streaming immediately, and ignore the PTZ
configuration completely.


### Endpoint configuration

Due to the potentially large amount of data ingested to Opencast after event capture, a capture agent *MUST* request the
current list of ingest endpoints from the core prior to starting each ingest process.  The url for each ingest may
change depending on system load, and adopter system configuration.  To get the current list of endpoints make an HTTP
GET request to

    ${HOST}/capture-agent/endpoints

which will return a JSON object in the format of 

```
{
    "org.opencastproject.ingest": [
        "http://hostA/ingest",
        "http://hostB/ingest"
    ]
}
```

A capture agent should use the first endpoint in the list, iterating downwards if the first does not respond.  If none
of the endpoints respond then the agent should re-attempt ingest later.  Likewise, if the endpoints endpoint does not
respond, or returns anything that is not a JSON object as above then the agent should try again later.


### Ingest (Upload) Recording

Use the ingest endpoint to upload the recording.

There are multiple different methods to ingest media. Please refer to the REST endpoint documentation for details of
these methods. The most commonly used are:

- Single request ingest using an HTTP POST request to
    - `${INGEST-ENDPOINT}/addMediaPackage`
- Multi request ingest using HTTP POST requests to
    - `${INGEST-ENDPOINT}/createMediaPackage`
    - `${INGEST-ENDPOINT}/addDCCatalog`
    - `${INGEST-ENDPOINT}/addTrack`
    - `${INGEST-ENDPOINT}/ingest`

Please make sure that the event's UID is passed on as `workflowInstanceId` to the final call to `/ingest/ingest` to
match the scheduled event to the media being uploaded.

If possible, please follow these additional rules about recording files:

- Recordings *MAY* be deleted if the ingest was successful.
- Recordings *SHOULD* be stored in case of a failure.


GDLGDL stopped here

#### Upload Metadata

The calendar (iCal) with the scheduled events retrieved in an earlier step also contains metadata catalogs as attached
files. To modify metadata, these catalogs can be modified and ingested as well. Opencast's default setting is to use
these for updating the existing metadata in the system.

If no metadata modifications are required (usual case), please do not modify these files and do not upload
them. In short: Ignore these attachments

Additional note for Opencast ≤ 3.x: Opencast only creates events in the database after ingesting the files. Scheduled
data are kept separately. That is why for these Opencast versions, all metadata files need to be ingested. Usually, that
means to take the metadata catalogs from the schedule and ingest them unmodified using for example the `/addDCCatalog`
endpoint.


### Set Agent and Recording State

Again, this step is identical to the previous status updates except for the state.

If the upload has failed, the recording state is updated with `upload_error` while the agents state is set back to
`idle` if the error is non-permanent or to `error` otherwise.

If the upload was successful, the recording status is set to `upload_finished` while the agents state is set back to
`idle`.


Agent State And Configuration
-----------------------------

This section describes some additional aspects of the communication between capture agent and the Opencast core.


### Creating An Agent On The Core

An agent record is created on the core the first time the agent communicates with the core. There is no special endpoint
or registration required, just send the state and the agent record will be created.


### Agent State

Additional to the required status updates outlined above, the agent should continue to send this status information on a
regular basis to allow Opencast to determine that the agent is still active. If the agent fails to do so, it may be
marked as offline in the Opencast user interface after a certain amount of time (The default is 120min).


### Agent Configuration

If a special configuration is required, the agent should send its configuration data in a regular interval to ensure
Opencast has the updated configuration even if the core is reset in the meantime.

It should also send the configuration when the agent's configuration changes to avoid conflicts between selected and
available options.

The format of this XML structure is the following:

```XML
<?xml version="1.0" encoding="UTF-8" standalone="no"?>
<!DOCTYPE properties SYSTEM "http://java.sun.com/dtd/properties.dtd\">
<properties>
  <comment>Capabilities for $AGENT_NAME</comment>
  <entry key="$KEY_NAME">$VALUE</entry>
  …
</properties>
```

If sent as JSON, the format is a simple JSON object:

```JSON
{
  'key':'value',
  'key2':'value2'
}
```

To specify inputs the user can select, the special key `capture.device.names` is used.  It is a comma separated list of
inputs which will be presented in the Opencast user interface.


### Recording State

If the agent is processing (recording) a previously scheduled event, it must send the recording's state to the core. It
may do this on a regular basis but at least should do this once the state of the recording changes since, for example,
the recording process has started.

Note that these status changes are used in the administrative user interface and failing to set a state may cause the
interface to display a warning such as “The agent may have failed to start this recording”.


To send the recording's state to the core, a valid state (as defined here) is sent via HTTP POST to:

    ${CAPTURE-ADMIN-ENDPOINT}/recordings/<recording_id>


### Calendaring Data

Agent's are expected to understand Opencast's iCalendar implementation. They should poll the calendar endpoint in a
regular interval to update their internal schedule.

Agent's should use a permanent cache (e.g. disk or database) for the cached schedule to be able to handle power and/or
network failures gracefully. This also allows an agent to be used in a network-less environment, for example for mobile
recordings: Merely cache the calendar data once after which the agent is brought to its destination where it will
capture and cache the pre-scheduled recordings.

To retrieve the calendar for an agent an HTTP GET is performed to

    ${SCHEDULER-ENDPOINT}/calendars?agentid=<name>

Note that the schedule has ETag support, which is very useful to speed up the processing of larger calendars.


### Capture Agent Configuration File

*TODO: Verify that this is still necessary with ≥ 4.0*

One file attached to each scheduled event is `org.opencastproject.capture.agent.properties`. This file contains the
capture agent configuration directives (e.g. turning inputs on and off) as well as workflow directives which are
important for the ingest process without which the core may misbehave.

All keys in this file contain prefixes identifying the type of property. For example, workflow directives are prefixed
by `org.opencastproject.workflow.config`.  When passing the configuration directive to the core using the file  ingest
REST endpoints, the agent must usually strip this prefix from the parameter. For example,
`org.opencastproject.workflow.config.trimHold=true` should be passed as `trimHold=true`.

The `org.opencastproject.workflow.definition directive` is important as well, this is the workflow definition identifier
and should be passed as a parameter during the ingest operation.

Example configuration file:

    #Capture Agent specific data
    #Tue May 22 17:34:22 CST 2012
    org.opencastproject.workflow.config.trimHold=true
    capture.device.names=MOCK_SCREEN,MOCK_PRESENTER,MOCK_MICROPHONE
    org.opencastproject.workflow.definition=full
    event.title=Test Capture
    event.location=demo_capture_agent


### Ingesting Media

Opencast provides several different methods to ingest media, with each having some advantages and disadvantages. The
following description will give a short overview of the different methods. For more details, again, have a look at the
REST endpoint documentation of the ingest service.


#### Multi Request Ingest

*This is the recommended way to use for most capture agents. It offers the most features to use and does not require any
pre- and post-processing of ingested material.*

Using this method, a number of successive HTTP calls are made during the ingestion of media. The result of a successful
call is the newly updated media package. This media package is created by one call, then amended by a number of other
calls, each adding additional elements like tracks, attachments or metadata catalohs. Finally, it is then passed to the
last endpoint to begin processing.

The advantage to this process is that in case of a network failure only one particular element needs to be repeated in
contrast to repeating the whole process required by all other ingest methods.

To begin, the agent must first generate a valid media package. This is done via an HTTP GET request to
`${INGEST-ENDPOINT}/createMediaPackage`. The resulting media package will contain the base skeleton used in later calls.
Each following call will require a media package as input and will modify and return it to be used for the next call.

The next step(s) vary. Essentially, each generated file for a recording must be added, one at a time, to the media
package. For this, an agent may use the following REST endpoints:

- `${INGEST-ENDPOINT}/addTrack` to add media files (video, audio, …) used for processing and/or publication
- `${INGEST-ENDPOINT}/addDCCatalog` to add the dublin core metadata catalogs like the basic episode metadata (title, …)
- `${INGEST-ENDPOINT}/addCatalog` to add all types of metadata catalogs.  This is a more general version of
  `addDCCatalog` and is seldom necessary.
- `${INGEST-ENDPOINT}/addAttachment` to add arbitrary attachments (cover images, access control catalogs, …) to the
  media package.

Finally, once you have added all files, it is time to ingest the media package and begin processing. After this, no
further files can be added.

To ingest a recording, an HTTP POST is sent to `${INGEST-SERVICE}/ingest`.


#### Single Request Ingest

The single request ingest will, as its name implies, handle the whole process as part of a single HTTP request. This
is a convenient way of adding smaller ingest since the implementation does not require to store any internal state. The
operation is atomic after all: Either it succeeds or fails.

The disadvantage to this is that the complexity of ingests is limited, e.g. no attachments can be added to the media
package this way, and a failure means that all files need to be re-transferred.

For this method, the agent posts all data to `${INGEST-ENDPOINT}/addMediaPackage`.


#### Zipped Media Ingest

In general, the use of this method is discouraged because of the additional load for packing and unpacking the material
compared to the negligible gain. For this method, the captured media, along with some metadata files is zipped and then
HTTP POSTed to the core. The core then unzips the media package and begins processing. This unzipping operation is quite
disk intensive, and the REST endpoint does not return until the unzipping is done. Thus, please beware of proxy timeouts
and additional disk utilization.

To ingest a zipped media package an HTTP POST is performed to `${INGEST-ENDPOINT}/addZippedMediaPackage`. The BODY of
the POST must contain the zipped media package.


Further Reading
---------------

The communication involve several REST endpoints. Additional documentation about these can be found in the REST docs of
the specific service. The REST documentation can be found at `/rest_docs.html` in every Opencast instance to reflect
that servers unique capabilities.

Services involved in the communication with the capture agent are:

- The capture admin service used to register the capture agent and set its current status.
- The scheduler service to get scheduled recordings for an agent.
- The ingest service to upload recording files and start processing.


Error Handling
--------------

- if local or streaming is in the event, but not hardware supported throw both event and agent into error 
