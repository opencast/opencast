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
package org.opencastproject.capture.admin.endpoint;

import static java.util.Optional.empty;

import org.opencastproject.capture.admin.api.AgentState;
import org.opencastproject.capture.admin.api.CaptureAgentStateService;
import org.opencastproject.scheduler.api.RecordingState;
import org.opencastproject.scheduler.api.SchedulerException;
import org.opencastproject.scheduler.api.SchedulerService;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;
import org.opencastproject.util.doc.rest.RestService;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.jaxrs.whiteboard.propertytypes.JaxrsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;

@Path("/capture-agent")
@RestService(
    name = "captureagentservice",
    title = "Capture Agent Service",
    abstractText = "This service is the facade through which all capture agent 2.x+ communciation runs.",
    notes = { "All paths above are relative to the REST endpoint base (something like http://your.server/files)",
        "If the service is down or not working it will return a status 503, this means the the underlying service is "
            + "not working and is either restarting or has failed",
        "A status code 500 means a general failure has occurred which is not recoverable and was not anticipated. In "
            + "other words, there is a bug! You should file an error report with your server logs from the time when "
            + "the error occurred: <a href=\"https://github.com/opencast/opencast/issues\">Opencast Issue Tracker</a>"
    })
@Component(
    immediate = true,
    service = CaptureAgentRestService.class,
    property = {
        "service.description=Capture Agent Service REST Endpoint",
        "opencast.service.type=org.opencastproject.capture.agent",
        "opencast.service.path=/capture-agent"
    }
)
@JaxrsResource
public class CaptureAgentRestService {

  private static final Logger logger = LoggerFactory.getLogger(CaptureAgentRestService.class);
  private CaptureAgentStateService captureAgentStateService;
  private SchedulerService schedulerService;
  private ServiceRegistry serviceRegistry;

  private final Gson gson = new GsonBuilder()
      .registerTypeAdapter(
          Date.class,
          (JsonSerializer<Date>) (date, type, jsonSerializationContext) ->
              new JsonPrimitive(DateTimeFormatter.ISO_INSTANT.format(date.toInstant())))
      .create();
  private final Gson gsonTimestamp = new GsonBuilder()
      .registerTypeAdapter(
          Date.class,
          (JsonSerializer<Date>) (date, type, jsonSerializationContext) -> new JsonPrimitive(date.getTime()))
      .create();
  private final Gson gsonProperties = new GsonBuilder()
      .registerTypeAdapter(
          Date.class,
          (JsonSerializer<Date>) (date, type, jsonSerializationContext) -> new JsonPrimitive(date.getTime()))
      .create();
  private final TypeToken<Map<String, Object>> gsonMapType = new TypeToken<>() { };

  static class ListPropertiesAdapter extends TypeAdapter<Properties> {

    private final Pattern pattern = Pattern.compile("^[^,]+(?:,[^,]+)+$");

    @Override
    public void write(JsonWriter out, Properties props) throws IOException {
      if (props == null) {
        out.nullValue();
        return;
      }
      out.beginObject();
      for (String key : props.stringPropertyNames()) {
        String value = props.getProperty(key);
        if (value != null && pattern.matcher(value).matches()) {
          out.name(key);
          out.beginArray();
          for (String v : value.split(",")) {
            out.value(v.trim());
          }
          out.endArray();
        } else {
          out.name(key).value(value);
        }
      }
      out.endObject();
    }

    @Override
    public Properties read(JsonReader in) {
      throw new UnsupportedOperationException("Deserialization not implemented");
    }
  }

  public CaptureAgentRestService() { }

  @POST
  @Produces(MediaType.APPLICATION_JSON)
  @Consumes(MediaType.APPLICATION_JSON)
  @Path("register/{name}")
  public Response registerAgent(@PathParam("name") String name, String configuration) {
    if (captureAgentStateService == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }

    if (name.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent name must not be blank").build();
    }
    if (configuration.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent configuration must not be blank").build();
    }

    if (captureAgentStateService.getKnownAgents().containsKey(name)) {
      return Response.serverError().status(Response.Status.CONFLICT).build();
    }

    // We set the state here so that the agent exists in updateAgentConfiguration
    // otherwise the agent gets rejected!
    captureAgentStateService.setAgentState(name, AgentState.IDLE);
    Response resp = updateAgentConfiguration(name, configuration);
    if (resp.getStatus() != Response.Status.OK.getStatusCode()) {
      try {
        captureAgentStateService.removeAgent(name);
      } catch (NotFoundException e) {
        // We just created it, so this shouldn't happen.
      }
    }
    return resp;
  }

  @PUT
  @Produces(MediaType.APPLICATION_JSON)
  @Consumes(MediaType.APPLICATION_JSON)
  @Path("agent/{name}/configuration")
  public Response updateAgentConfiguration(@PathParam("name") String name, String configuration) {
    if (captureAgentStateService == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }

    if (name.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent name must not be blank").build();
    }
    if (configuration.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent configuration must not be blank").build();
    }

    // 2.x+ CAs require registration *first*
    if (!captureAgentStateService.getKnownAgents().containsKey(name)) {
      return Response.serverError().entity(Response.Status.NOT_FOUND)
          .entity("Unknown agent").build();
    }

    Gson gson = new Gson();
    try {
      Map<String, Object> props = gson.fromJson(configuration, gsonMapType);
      // If the property is a json array, then flatten it down to "a,b,c"
      Properties p = new Properties();
      props.forEach((key, value) -> {
        if (value instanceof Collection) {
          // value.toString() gets you ['a','b','c'], then we remove the square brackets so that when we split later
          // we don't have to remove them then, or deal with trying to match 'a', with "['a'"
          p.setProperty(key, value.toString().replace("[","").replace("]",""));
        } else {
          p.setProperty(key, value.toString());
        }
      });

      if (!captureAgentStateService.setAgentConfiguration(name, p)) {
        logger.debug("'{}''s configuration has not been updated because nothing has been changed", name);
      }

      return Response.ok(captureAgentStateService.getAgent(name).getConfiguration())
          .type(MediaType.APPLICATION_JSON).build();
    } catch (IllegalArgumentException e) {
      // This happens when you register an agent which supports neither local capture, nor streaming.
      // See AgentImpl's set2xAgentConfiguration method for details and reasoning
      logger.warn("Invalid capture agent registration attempted by agent {}: {}", name, e.getMessage());
      return Response.status(Response.Status.BAD_REQUEST).entity(e.getMessage()).build();
    } catch (JsonSyntaxException e) {
      logger.debug("Exception when deserializing capabilities: {}", e.getMessage());
      return Response.status(javax.ws.rs.core.Response.Status.BAD_REQUEST).build();
    } catch (NotFoundException e) {
      logger.error("Not found exception when updating an existing agent's configurations", e);
      return Response.serverError().entity("Server error, report this as a bug").build();
    }

  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Consumes(MediaType.APPLICATION_JSON)
  @Path("agent/{name}/configuration")
  public Response getAgentConfiguration(@PathParam("name") String name) {
    if (captureAgentStateService == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }

    if (name.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent name must not be blank").build();
    }

    try {
      Properties props = captureAgentStateService.getAgentConfiguration(name);
      return Response.ok(gsonProperties.toJson(props)).type(MediaType.APPLICATION_JSON).build();
    } catch (NotFoundException e) {
      return Response.status(Response.Status.NOT_FOUND).entity("Agent not found").build();
    }
  }

  @POST
  @Produces(MediaType.APPLICATION_JSON)
  @Consumes(MediaType.APPLICATION_JSON)
  @Path("agent/{name}/state")
  public Response setAgentState(@PathParam("name") String name, String stateJson) {
    if (captureAgentStateService == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }

    if (name.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent name must not be blank").build();
    }
    if (stateJson.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("State must not be blank").build();
    }

    Map<String, Object> deserialized = gson.fromJson(stateJson, gsonMapType);
    String state = (String) deserialized.get("state");

    if (state == null || state.isBlank() || !AgentState.KNOWN_STATES.contains(state)) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Agent state is invalid").build();
    }

    // 2.x+ CAs require registration *first*
    if (!captureAgentStateService.getKnownAgents().containsKey(name)) {
      return Response.serverError().entity(Response.Status.BAD_REQUEST)
          .entity("Unknown agent").build();
    }

    if (captureAgentStateService.setAgentState(name, state)) {
      return Response.ok().build();
    }
    return Response.notModified().build();
  }

  @POST
  @Produces(MediaType.APPLICATION_JSON)
  @Consumes(MediaType.APPLICATION_JSON)
  @Path("recording/{id}/state")
  public Response setRecordingState(@PathParam("id") String id, String stateJson) {
    if (schedulerService == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }

    if (id.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("Recording id must not be blank").build();
    }
    if (stateJson.isBlank()) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("State must not be blank").build();
    }

    Map<String, Object> deserialized = gson.fromJson(stateJson, gsonMapType);
    String state = (String) deserialized.get("state");

    if (state == null || state.isBlank() || !RecordingState.KNOWN_STATES.contains(state)) {
      return Response.serverError().status(Response.Status.BAD_REQUEST)
          .entity("State is invalid").build();
    }

    try {
      if (schedulerService.updateRecordingState(id, state)) {
        return Response.ok(id + " set to " + state).build();
      } else {
        return Response.status(Response.Status.BAD_REQUEST).build();
      }
    } catch (NotFoundException e) {
      return Response.status(Response.Status.NOT_FOUND).entity("Recording not found").build();
    } catch (SchedulerException e) {
      logger.error("Unhandled scheduler exception when updating an event's state", e);
      return Response.serverError().build();
    }
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("calendar")
  @RestQuery(name = "getAgentCalendar",
      description = "Returns a calendar in JSON format, optionally filtering by date and/or agent.",
      returnDescription = "Calendar for events in JSON format",
      restParameters = {
          @RestParameter(name = "agentId", description = "Filter events by capture agent", isRequired = false,
              type = RestParameter.Type.STRING),
          @RestParameter(name = "cutoff", description = "A cutoff date in UNIX milliseconds to limit the number of "
              + "events returned in the calendar.", isRequired = false, type = RestParameter.Type.INTEGER),
          @RestParameter(name = "timestamp", description = "Return dates as UNIX timestamp in milliseconds instead "
              + "of a date string.", isRequired = false, type = RestParameter.Type.BOOLEAN)
      }, responses = {
      @RestResponse(responseCode = HttpServletResponse.SC_NOT_MODIFIED, description = "Events were not modified "
          + "since last request"),
      @RestResponse(responseCode = HttpServletResponse.SC_OK, description = "Events were modified, new calendar "
          + "is in the body")
      }
  )
  public Response getAgentCalendar(
      @QueryParam("agentId") String agentId,
      @QueryParam("cutoff") Long cutoff,
      @QueryParam("timestamp") Boolean timestamp,
      @Context HttpServletRequest request) {
    try {
      var endDate = Optional.ofNullable(cutoff)
          .map(Date::new);
      var agent = Optional.ofNullable(agentId)
          .map(String::trim)
          .filter(id -> !id.isEmpty());
      timestamp = !Objects.isNull(timestamp) && timestamp;

      String lastModified = null;
      // If the `etag` matches the if-not-modified header,return a 304
      if (agent.isPresent()) {
        lastModified = schedulerService.getScheduleLastModified(agent.get());
        String ifNoneMatch = request.getHeader(HttpHeaders.IF_NONE_MATCH);
        if (StringUtils.isNotBlank(ifNoneMatch) && ifNoneMatch.equals(lastModified)) {
          return Response.notModified(lastModified).expires(null).build();
        }
      }

      var result = new ArrayList<Map<String, Object>>();
      for (var event: schedulerService.search(agent, empty(), empty(), Optional.of(new Date()), endDate)) {
        var id = event.getIdentifier().toString();
        result.add(Map.of(
            "data", schedulerService.getTechnicalMetadata(id),
            "episode-dublincore", schedulerService.getDublinCore(id).toXmlString()
        ));
      }

      final Response.ResponseBuilder response = Response.ok((timestamp ? gsonTimestamp : gson).toJson(result));
      if (StringUtils.isNotBlank(lastModified)) {
        response.header(HttpHeaders.ETAG, lastModified);
      }
      return response.build();
    } catch (Exception e) {
      throw new WebApplicationException(
          String.format("Unable to get calendar for capture agent %s", agentId),
          e, Response.Status.INTERNAL_SERVER_ERROR);
    }
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("endpoints")
  @RestQuery(name = "getSystemEndpoints",
      description = "Returns a list of endpoints and their types required by the capture agent",
      returnDescription = "A JSON list of the endpoint types, with lists of available endpoints",
      restParameters = {},
      responses = {
        @RestResponse(responseCode = HttpServletResponse.SC_OK, description = "The list of endpoints")
      }
  )
  public Response getAgentUrls() {
    if (serviceRegistry == null) {
      return Response.serverError().status(Response.Status.SERVICE_UNAVAILABLE).build();
    }


    try {
      Map<String, List<String>> ingestEndpoints = serviceRegistry.getServiceRegistrations().stream()
          .filter(serviceRegistration ->
              Set.of("org.opencastproject.ingest")
                  .contains(serviceRegistration.getServiceType())
                 && serviceRegistration.isOnline()
                 && serviceRegistration.isActive())
          .map(
              serviceRegistration ->
                Map.entry(serviceRegistration.getServiceType(),
                  UriBuilder
                      .fromPath(serviceRegistration.getPath())
                     .host(serviceRegistration.getHost())
                     .build().toString()))
          .collect(
              Collectors.groupingBy(
                  Map.Entry::getKey,
                  Collectors.mapping(Map.Entry::getValue, Collectors.toList())));

      return Response.ok(gson.toJson(ingestEndpoints)).build();
    } catch (ServiceRegistryException e) {
      logger.error("Unable to get ingest endpoints from the service registry", e);
      return Response.serverError().status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  /**
   * Callback from OSGi that is called when this service is activated.
   *
   * @param cc
   *          OSGi component context
   */
  @Activate
  public void activate(ComponentContext cc) {
    logger.info("Capture Agent Rest Service activated");
  }

  @Reference(
      cardinality = ReferenceCardinality.MANDATORY,
      policy = ReferencePolicy.DYNAMIC,
      unbind = "unsetCaptureAgentStateService"
  )
  public void setCaptureAgentStateService(CaptureAgentStateService service) {
    this.captureAgentStateService = service;
  }

  public void unsetCaptureAgentStateService(CaptureAgentStateService service) {
    if (this.captureAgentStateService == service) {
      this.captureAgentStateService = null;
    }
  }

  @Reference(
      cardinality = ReferenceCardinality.MANDATORY,
      policy = ReferencePolicy.DYNAMIC,
      unbind = "unsetSchedulerService"
  )
  public void setSchedulerService(SchedulerService schedulerService) {
    this.schedulerService = schedulerService;
  }

  public void unsetSchedulerService(SchedulerService service) {
    if (this.schedulerService == service) {
      this.schedulerService = null;
    }
  }

  @Reference(
      cardinality = ReferenceCardinality.MANDATORY,
      policy = ReferencePolicy.DYNAMIC,
      unbind = "unsetServiceRegistry"
  )
  public void setServiceRegistry(ServiceRegistry serviceRegistry) {
    this.serviceRegistry = serviceRegistry;
  }

  public void unsetServiceRegistry(ServiceRegistry service) {
    if (this.serviceRegistry == service) {
      this.serviceRegistry = null;
    }
  }
}
