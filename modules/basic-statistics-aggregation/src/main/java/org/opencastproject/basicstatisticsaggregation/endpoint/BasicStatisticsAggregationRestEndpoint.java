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

package org.opencastproject.basicstatisticsaggregation.endpoint;

import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_CONFLICT;
import static javax.servlet.http.HttpServletResponse.SC_FORBIDDEN;
import static javax.servlet.http.HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static org.opencastproject.util.doc.rest.RestParameter.Type.INTEGER;
import static org.opencastproject.util.doc.rest.RestParameter.Type.STRING;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.persistence.BasicStatisticsDatabaseException;
import org.opencastproject.basicstatisticsaggregation.AggregatedEvent;
import org.opencastproject.basicstatisticsaggregation.AggregatedTotal;
import org.opencastproject.basicstatisticsaggregation.BasicStatisticsAggregationService;
import org.opencastproject.basicstatisticsaggregation.BasicStatisticsAggregationService.ReaggregationRunningException;
import org.opencastproject.basicstatisticsaggregation.BasicStatisticsAggregationService.SeriesTotal;
import org.opencastproject.basicstatisticsaggregation.persistence.BasicStatisticsAggregationDatabaseException;
import org.opencastproject.opensearch.api.SearchIndexException;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.User;
import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;
import org.opencastproject.util.doc.rest.RestService;

import com.google.gson.Gson;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.propertytypes.JaxrsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

@Component(
    property = {
        "service.description=Basic Statistics Aggregation REST Endpoint",
        "opencast.service.type=org.opencastproject.basicstatisticsaggregation",
        "opencast.service.path=/basic-statistics-aggregation",
        "opencast.service.jobproducer=false"
    },
    immediate = true,
    service = BasicStatisticsAggregationRestEndpoint.class
)
@Path("/basic-statistics-aggregation")
@RestService(
    name = "BasicStatisticsAggregationEndpoint",
    title = "Basic Statistics Aggregation Endpoint",
    abstractText = "Read access to aggregated basic statistics (views/watchtime)",
    notes = { "" }
)
@JaxrsResource
public class BasicStatisticsAggregationRestEndpoint {
  /** The logger */
  private static final Logger logger = LoggerFactory.getLogger(BasicStatisticsAggregationRestEndpoint.class);

  private static final Gson GSON = new Gson();

  /** The default and the maximum number of results of {@link #getChanged}. */
  private static final int DEFAULT_CHANGED_LIMIT = 1000;
  private static final int MAX_CHANGED_LIMIT = 10_000;

  /** The service */
  protected BasicStatisticsAggregationService basicStatisticsAggregationService;

  protected SecurityService securityService;

  @GET
  @Path("{itemType}/total")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getTotal",
      description = "Get the all-time view/watchtime total for an item. Administrators can read the statistics of "
          + "all items, other users only those of items they have write access to.",
      returnDescription = "A JSON object with the item's all-time views and watchtime (in seconds), and when they "
          + "last changed (lastChanged, omitted if they never did).",
      pathParameters = {
          @RestParameter(name = "itemType", isRequired = true, type = STRING, defaultValue = "video",
              description = "The item's type, e.g. video."),
      },
      restParameters = {
          @RestParameter(name = "itemId", isRequired = true, type = STRING,
              description = "The item's id."),
      },
      responses = {
          @RestResponse(description = "Returns the total.", responseCode = SC_OK),
          @RestResponse(description = "itemType is unknown or itemId is missing.", responseCode = SC_BAD_REQUEST),
          @RestResponse(description = "The current user may not read the statistics of this item, or it does not "
              + "exist.", responseCode = SC_FORBIDDEN),
          @RestResponse(description = "Could not fetch the total.", responseCode = SC_INTERNAL_SERVER_ERROR),
      })
  public Response getTotal(@PathParam("itemType") String itemTypeParam, @QueryParam("itemId") String itemId) {
    ItemType itemType = parseItemType(itemTypeParam);
    if (itemId == null || itemId.isBlank()) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("itemId is required")
          .build();
    }

    try {
      if (!basicStatisticsAggregationService.mayReadStatistics(itemType, itemId)) {
        return Response.status(Response.Status.FORBIDDEN).build();
      }
      AggregatedTotal total = basicStatisticsAggregationService.getTotal(itemType, itemId);
      return Response.ok(GSON.toJson(toDto(total)), MediaType.APPLICATION_JSON).build();
    } catch (BasicStatisticsAggregationDatabaseException | SearchIndexException e) {
      logger.warn("Could not fetch total for item {}", itemId, e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  @GET
  @Path("{itemType}/daily")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getDailyStats",
      description = "Get the hourly view/watchtime buckets for an item over a range of days. Only days with views "
          + "or watchtime are included. Administrators can read the statistics of all items, other users only those "
          + "of items they have write access to.",
      returnDescription = "A JSON array of per-day objects, each with 24 hourly view counts and 24 hourly "
          + "watchtime values (in seconds).",
      pathParameters = {
          @RestParameter(name = "itemType", isRequired = true, type = STRING, defaultValue = "video",
              description = "The item's type, e.g. video."),
      },
      restParameters = {
          @RestParameter(name = "itemId", isRequired = true, type = STRING,
              description = "The item's id."),
          @RestParameter(name = "from", isRequired = true, type = STRING,
              description = "The first day to include, as an ISO date, e.g. 2026-01-01."),
          @RestParameter(name = "to", isRequired = true, type = STRING,
              description = "The last day to include (inclusive), as an ISO date, e.g. 2026-01-31."),
      },
      responses = {
          @RestResponse(description = "Returns the daily stats.", responseCode = SC_OK),
          @RestResponse(description = "A parameter is missing or malformed.", responseCode = SC_BAD_REQUEST),
          @RestResponse(description = "The current user may not read the statistics of this item, or it does not "
              + "exist.", responseCode = SC_FORBIDDEN),
          @RestResponse(description = "Could not fetch the daily stats.", responseCode = SC_INTERNAL_SERVER_ERROR),
      })
  public Response getDailyStats(@PathParam("itemType") String itemTypeParam, @QueryParam("itemId") String itemId,
      @QueryParam("from") String fromParam, @QueryParam("to") String toParam) {
    ItemType itemType = parseItemType(itemTypeParam);
    if (itemId == null || itemId.isBlank()) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("itemId is required")
          .build();
    }

    if (fromParam == null || toParam == null) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("from and to are required")
          .build();
    }

    LocalDate from;
    LocalDate to;
    try {
      from = LocalDate.parse(fromParam);
      to = LocalDate.parse(toParam);
    } catch (DateTimeParseException e) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("from/to must be ISO dates, e.g. 2026-01-01")
          .build();
    }

    try {
      if (!basicStatisticsAggregationService.mayReadStatistics(itemType, itemId)) {
        return Response.status(Response.Status.FORBIDDEN).build();
      }
      List<AggregatedEvent> events = basicStatisticsAggregationService.getAggregatedEvents(itemType, itemId, from,
          to);

      List<DayStatsDto> dtos = new ArrayList<>();
      for (AggregatedEvent event : events) {
        dtos.add(new DayStatsDto(event.getDay().toString(), event.getViews(), event.getWatchtime()));
      }

      return Response.ok(GSON.toJson(dtos), MediaType.APPLICATION_JSON).build();
    } catch (BasicStatisticsAggregationDatabaseException | SearchIndexException e) {
      logger.warn("Could not fetch daily stats for item {}", itemId, e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  @GET
  @Path("{itemType}/changed")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getChanged",
      description = "Get the all-time totals of the items whose statistics changed since a given time, e.g. to keep "
          + "a copy of them up to date. The results are ordered by their last change and then by their id. To get "
          + "the next page, pass the lastChanged and the itemId of the last result as since and after. Changes are "
          + "only returned once they are a few seconds old. Admin only.",
      returnDescription = "A JSON array of totals, like those returned by the total endpoint.",
      pathParameters = {
          @RestParameter(name = "itemType", isRequired = true, type = STRING, defaultValue = "video",
              description = "The items' type, e.g. video."),
      },
      restParameters = {
          @RestParameter(name = "since", isRequired = true, type = STRING,
              description = "Only items whose statistics changed at or after this time are returned, as an ISO "
                  + "instant, e.g. 2026-01-01T00:00:00Z."),
          @RestParameter(name = "after", isRequired = false, type = STRING,
              description = "Of the items that changed exactly at since, only those whose id comes after this one "
                  + "are returned."),
          @RestParameter(name = "limit", isRequired = false, type = INTEGER, defaultValue = "" + DEFAULT_CHANGED_LIMIT,
              description = "The maximum number of results, at most " + MAX_CHANGED_LIMIT + "."),
      },
      responses = {
          @RestResponse(description = "Returns the totals.", responseCode = SC_OK),
          @RestResponse(description = "itemType is unknown, or since or limit is missing or malformed.",
              responseCode = SC_BAD_REQUEST),
          @RestResponse(description = "The current user is not an organization or system administrator.",
              responseCode = SC_FORBIDDEN),
          @RestResponse(description = "Could not fetch the totals.", responseCode = SC_INTERNAL_SERVER_ERROR),
      })
  public Response getChanged(@PathParam("itemType") String itemTypeParam, @QueryParam("since") String sinceParam,
      @QueryParam("after") String after, @QueryParam("limit") String limitParam) {
    if (!currentUserIsAdmin()) {
      return Response.status(Response.Status.FORBIDDEN).build();
    }
    ItemType itemType = parseItemType(itemTypeParam);
    if (sinceParam == null) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("since is required")
          .build();
    }
    Instant since;
    try {
      since = Instant.parse(sinceParam);
    } catch (DateTimeParseException e) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("since must be an ISO instant, e.g. 2026-01-01T00:00:00Z")
          .build();
    }
    String invalidLimit = "limit must be a number between 1 and " + MAX_CHANGED_LIMIT;
    int limit;
    try {
      limit = limitParam == null ? DEFAULT_CHANGED_LIMIT : Integer.parseInt(limitParam);
    } catch (NumberFormatException e) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity(invalidLimit)
          .build();
    }
    if (limit < 1 || limit > MAX_CHANGED_LIMIT) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity(invalidLimit)
          .build();
    }

    try {
      List<TotalDto> dtos = new ArrayList<>();
      for (AggregatedTotal total : basicStatisticsAggregationService.getChangedTotals(itemType, since, after,
          limit)) {
        dtos.add(toDto(total));
      }
      return Response.ok(GSON.toJson(dtos), MediaType.APPLICATION_JSON).build();
    } catch (BasicStatisticsAggregationDatabaseException e) {
      logger.warn("Could not fetch totals changed since {}", since, e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  @GET
  @Path("{itemType}/seriesTotal")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getSeriesTotal",
      description = "Get the sum of the all-time totals of all items of a series. Administrators can read the "
          + "statistics of all series, other users only those of series they have write access to.",
      returnDescription = "A JSON object with the number of items in the series, and the sum of their all-time "
          + "views and watchtime (in seconds).",
      pathParameters = {
          @RestParameter(name = "itemType", isRequired = true, type = STRING, defaultValue = "video",
              description = "The items' type, e.g. video."),
      },
      restParameters = {
          @RestParameter(name = "seriesId", isRequired = true, type = STRING,
              description = "The series' id."),
      },
      responses = {
          @RestResponse(description = "Returns the sum.", responseCode = SC_OK),
          @RestResponse(description = "itemType is unknown or seriesId is missing.", responseCode = SC_BAD_REQUEST),
          @RestResponse(description = "The current user may not read the statistics of this series, or it does not "
              + "exist.", responseCode = SC_FORBIDDEN),
          @RestResponse(description = "Could not fetch the sum.", responseCode = SC_INTERNAL_SERVER_ERROR),
      })
  public Response getSeriesTotal(@PathParam("itemType") String itemTypeParam,
      @QueryParam("seriesId") String seriesId) {
    ItemType itemType = parseItemType(itemTypeParam);
    if (seriesId == null || seriesId.isBlank()) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("seriesId is required")
          .build();
    }

    try {
      if (!basicStatisticsAggregationService.mayReadSeriesStatistics(seriesId)) {
        return Response.status(Response.Status.FORBIDDEN).build();
      }
      SeriesTotal total = basicStatisticsAggregationService.getSeriesTotal(itemType, seriesId);
      return Response.ok(GSON.toJson(new SeriesTotalDto(itemType.getApiName(), seriesId, total.items(),
          total.views(), total.watchtime())), MediaType.APPLICATION_JSON).build();
    } catch (BasicStatisticsAggregationDatabaseException | SearchIndexException e) {
      logger.warn("Could not fetch the total of series {}", seriesId, e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  private record SeriesTotalDto(String itemType, String seriesId, int items, long views, long watchtime) {
  }

  private static TotalDto toDto(AggregatedTotal total) {
    TotalDto dto = new TotalDto();
    dto.setItemType(total.getItemType().getApiName());
    dto.setItemId(total.getItemId());
    dto.setViews(total.getTotalViews());
    dto.setWatchtime(total.getTotalWatchtime());
    if (total.getLastChanged() != null) {
      dto.setLastChanged(total.getLastChanged().toString());
    }
    return dto;
  }

  @POST
  @Path("{itemType}/reaggregate")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "reaggregate",
      description = "Re-aggregate view/watchtime data for one item over a range of days (or, if from/to are "
          + "omitted, all recorded history). Admin only.",
      returnDescription = "A JSON object with the number of days recomputed.",
      pathParameters = {
          @RestParameter(name = "itemType", isRequired = true, type = STRING, defaultValue = "video",
              description = "The item's type, e.g. video."),
      },
      restParameters = {
          @RestParameter(name = "itemId", isRequired = true, type = STRING,
              description = "The item's id."),
          @RestParameter(name = "from", isRequired = false, type = STRING,
              description = "The first day to re-aggregate, as an ISO date, e.g. 2026-01-01. If omitted, starts "
                  + "from the beginning of recorded history."),
          @RestParameter(name = "to", isRequired = false, type = STRING,
              description = "The last day to re-aggregate (inclusive), as an ISO date, e.g. 2026-01-31. If "
                  + "omitted, re-aggregates up through today."),
      },
      responses = {
          @RestResponse(description = "Re-aggregation completed.", responseCode = SC_OK),
          @RestResponse(description = "itemType is unknown, itemId is missing, or from/to is malformed.",
              responseCode = SC_BAD_REQUEST),
          @RestResponse(description = "The current user is not an organization or system administrator.",
              responseCode = SC_FORBIDDEN),
          @RestResponse(description = "Another re-aggregation is running.", responseCode = SC_CONFLICT),
          @RestResponse(description = "Re-aggregation failed.", responseCode = SC_INTERNAL_SERVER_ERROR),
      })
  public Response reaggregate(@PathParam("itemType") String itemTypeParam, @QueryParam("itemId") String itemId,
      @QueryParam("from") String fromParam, @QueryParam("to") String toParam) {
    if (!currentUserIsAdmin()) {
      return Response.status(Response.Status.FORBIDDEN).build();
    }
    ItemType itemType = parseItemType(itemTypeParam);
    if (itemId == null || itemId.isBlank()) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("itemId is required")
          .build();
    }

    LocalDate from = null;
    LocalDate to = null;
    try {
      if (fromParam != null) {
        from = LocalDate.parse(fromParam);
      }
      if (toParam != null) {
        to = LocalDate.parse(toParam);
      }
    } catch (DateTimeParseException e) {
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("from/to must be ISO dates, e.g. 2026-01-01")
          .build();
    }

    try {
      int itemDaysReaggregated = basicStatisticsAggregationService.reaggregate(itemType, itemId, from, to);
      return Response.ok(GSON.toJson(new ReaggregationResultDto(itemDaysReaggregated)), MediaType.APPLICATION_JSON)
          .build();
    } catch (ReaggregationRunningException e) {
      return Response.status(Response.Status.CONFLICT).entity(e.getMessage()).build();
    } catch (BasicStatisticsDatabaseException | BasicStatisticsAggregationDatabaseException | IOException e) {
      logger.warn("Could not re-aggregate itemId={}", itemId, e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR).build();
    }
  }

  private boolean currentUserIsAdmin() {
    User user = securityService.getUser();
    String orgAdminRole = securityService.getOrganization().getAdminRole();
    return user.hasRole(SecurityConstants.GLOBAL_ADMIN_ROLE) || user.hasRole(orgAdminRole);
  }

  private record ReaggregationResultDto(int itemDaysReaggregated) {
  }

  /**
   * @return the parsed {@link ItemType}
   * @throws WebApplicationException with a BAD_REQUEST response if {@code itemTypeParam} doesn't match one
   */
  private static ItemType parseItemType(String itemTypeParam) {
    return ItemType.fromApiName(itemTypeParam)
        .orElseThrow(() -> new WebApplicationException(Response.status(Response.Status.BAD_REQUEST)
            .entity("Unknown itemType '" + itemTypeParam + "'")
            .build()));
  }

  @Reference
  public void setBasicStatisticsAggregationService(BasicStatisticsAggregationService service) {
    this.basicStatisticsAggregationService = service;
  }

  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }
}
