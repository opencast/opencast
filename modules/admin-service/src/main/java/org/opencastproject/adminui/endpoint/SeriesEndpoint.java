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

package org.opencastproject.adminui.endpoint;

import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
import static javax.servlet.http.HttpServletResponse.SC_NOT_FOUND;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static javax.servlet.http.HttpServletResponse.SC_SERVICE_UNAVAILABLE;
import static javax.servlet.http.HttpServletResponse.SC_UNAUTHORIZED;
import static javax.ws.rs.core.Response.Status.BAD_REQUEST;
import static javax.ws.rs.core.Response.Status.NOT_FOUND;
import static javax.ws.rs.core.Response.Status.NO_CONTENT;
import static org.apache.commons.lang3.StringUtils.trimToNull;
import static org.opencastproject.adminui.endpoint.EndpointUtil.fromJettison;
import static org.opencastproject.adminui.endpoint.EndpointUtil.transformAccessControList;
import static org.opencastproject.index.service.util.JSONUtils.collectionToJsonArray;
import static org.opencastproject.index.service.util.JSONUtils.safeString;
import static org.opencastproject.index.service.util.RestUtils.notFound;
import static org.opencastproject.index.service.util.RestUtils.okJson;
import static org.opencastproject.index.service.util.RestUtils.okJsonList;
import static org.opencastproject.util.DateTimeSupport.toUTC;
import static org.opencastproject.util.RestUtil.R.badRequest;
import static org.opencastproject.util.RestUtil.R.conflict;
import static org.opencastproject.util.RestUtil.R.forbidden;
import static org.opencastproject.util.RestUtil.R.notFound;
import static org.opencastproject.util.RestUtil.R.ok;
import static org.opencastproject.util.RestUtil.R.serverError;
import static org.opencastproject.util.RestUtil.R.unauthorized;
import static org.opencastproject.util.doc.rest.RestParameter.Type.BOOLEAN;
import static org.opencastproject.util.doc.rest.RestParameter.Type.INTEGER;
import static org.opencastproject.util.doc.rest.RestParameter.Type.STRING;
import static org.opencastproject.util.doc.rest.RestParameter.Type.TEXT;

import org.opencastproject.adminui.impl.AdminUIConfiguration;
import org.opencastproject.adminui.tobira.TobiraException;
import org.opencastproject.adminui.tobira.TobiraService;
import org.opencastproject.authorization.xacml.manager.api.AclService;
import org.opencastproject.authorization.xacml.manager.api.AclServiceFactory;
import org.opencastproject.authorization.xacml.manager.api.ManagedAcl;
import org.opencastproject.authorization.xacml.manager.util.AccessInformationUtil;
import org.opencastproject.index.service.api.IndexService;
import org.opencastproject.index.service.exception.IndexServiceException;
import org.opencastproject.index.service.util.RestUtils;
import org.opencastproject.list.api.ListProviderException;
import org.opencastproject.list.api.ListProvidersService;
import org.opencastproject.list.common.provider.SeriesListProvider;
import org.opencastproject.list.common.query.SeriesListQuery;
import org.opencastproject.metadata.dublincore.DublinCore;
import org.opencastproject.metadata.dublincore.DublinCoreMetadataCollection;
import org.opencastproject.metadata.dublincore.MetadataField;
import org.opencastproject.metadata.dublincore.MetadataJson;
import org.opencastproject.metadata.dublincore.MetadataList;
import org.opencastproject.metadata.dublincore.SeriesCatalogUIAdapter;
import org.opencastproject.opensearch.api.SearchIndexException;
import org.opencastproject.opensearch.api.SearchResult;
import org.opencastproject.opensearch.api.SearchResultItem;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.opensearch.index.objects.event.EventSearchQuery;
import org.opencastproject.opensearch.index.objects.series.Series;
import org.opencastproject.opensearch.index.objects.series.SeriesIndexSchema;
import org.opencastproject.opensearch.index.objects.series.SeriesSearchQuery;
import org.opencastproject.rest.BulkOperationResult;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AccessControlParser;
import org.opencastproject.security.api.Permissions;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.series.api.SeriesException;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.systems.OpencastConstants;
import org.opencastproject.themes.Theme;
import org.opencastproject.themes.ThemesServiceDatabase;
import org.opencastproject.themes.persistence.ThemesServiceDatabaseException;
import org.opencastproject.util.GsonUtil;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.RestUtil;
import org.opencastproject.util.UrlSupport;
import org.opencastproject.util.data.Tuple;
import org.opencastproject.util.doc.rest.RestParameter;
import org.opencastproject.util.doc.rest.RestParameter.Type;
import org.opencastproject.util.doc.rest.RestQuery;
import org.opencastproject.util.doc.rest.RestResponse;
import org.opencastproject.util.doc.rest.RestService;
import org.opencastproject.util.requests.SortCriterion;
import org.opencastproject.util.requests.SortCriterion.Order;
import org.opencastproject.workflow.api.WorkflowInstance;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.propertytypes.JaxrsResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import javax.servlet.http.HttpServletResponse;
import javax.ws.rs.DELETE;
import javax.ws.rs.DefaultValue;
import javax.ws.rs.FormParam;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.Response.Status;

@Path("/admin-ng/series")
@RestService(
    name = "SeriesProxyService",
    title = "UI Series",
    abstractText = "This service provides the series data for the UI.",
    notes = { "This service offers the series CRUD Operations for the admin UI.",
              "<strong>Important:</strong> "
                + "<em>This service is for exclusive use by the module admin-ui. Its API might change "
                + "anytime without prior notice. Any dependencies other than the admin UI will be strictly ignored. "
                + "DO NOT use this for integration of third-party applications.<em>"})
@Component(
    immediate = true,
    service = SeriesEndpoint.class,
    property = {
        "service.description=Admin UI - SeriesEndpoint Endpoint",
        "opencast.service.type=org.opencastproject.adminui.SeriesEndpoint",
    }
)
@JaxrsResource
public class SeriesEndpoint {

  private static final Logger logger = LoggerFactory.getLogger(SeriesEndpoint.class);

  private static final int CREATED_BY_UI_ORDER = 9;

  /** Default number of items on page */
  private static final int DEFAULT_LIMIT = 100;

  public static final String THEME_KEY = "theme";

  private Boolean deleteSeriesWithEventsAllowed = true;
  private Boolean onlySeriesWithWriteAccessSeriesTab = false;
  private Boolean onlySeriesWithWriteAccessEventsFilter = false;

  public static final String SERIES_HASEVENTS_DELETE_ALLOW_KEY = "series.hasEvents.delete.allow";
  public static final String SERIESTAB_ONLYSERIESWITHWRITEACCESS_KEY = "seriesTab.onlySeriesWithWriteAccess";
  public static final String EVENTSFILTER_ONLYSERIESWITHWRITEACCESS_KEY = "eventsFilter.onlySeriesWithWriteAccess";
  public static final Pattern TOBIRA_CONFIG =
      Pattern.compile("^tobira\\.(?<organization>.*)\\.(?<key>origin|trustedKey)$");

  private SeriesService seriesService;
  private SecurityService securityService;
  private AclServiceFactory aclServiceFactory;
  private IndexService indexService;
  private ListProvidersService listProvidersService;
  private OpenSearchIndex searchIndex;
  private AdminUIConfiguration adminUIConfiguration;
  private ThemesServiceDatabase themesServiceDatabase;
  private UserDirectoryService userDirectoryService;

  /** Default server URL */
  private String serverUrl = "http://localhost:8080";

  /** OSGi callback for the series service. */
  @Reference
  public void setSeriesService(SeriesService seriesService) {
    this.seriesService = seriesService;
  }

  /** OSGi callback for the search index. */
  @Reference
  public void setIndex(OpenSearchIndex index) {
    this.searchIndex = index;
  }

  /** OSGi DI. */
  @Reference
  public void setIndexService(IndexService indexService) {
    this.indexService = indexService;
  }

  /** OSGi callback for the list provider service */
  @Reference
  public void setListProvidersService(ListProvidersService listProvidersService) {
    this.listProvidersService = listProvidersService;
  }

  /** OSGi callback for the security service */
  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  /** OSGi callback for the acl service factory */
  @Reference
  public void setAclServiceFactory(AclServiceFactory aclServiceFactory) {
    this.aclServiceFactory = aclServiceFactory;
  }

  private AclService getAclService() {
    return aclServiceFactory.serviceFor(securityService.getOrganization());
  }


  /** OSGi DI. */
  @Reference
  public void setAdminUIConfiguration(AdminUIConfiguration adminUIConfiguration) {
    this.adminUIConfiguration = adminUIConfiguration;
  }

  /** OSGi callback for the themes service database. */
  @Reference
  public void setThemesServiceDatabase(ThemesServiceDatabase themesServiceDatabase) {
    this.themesServiceDatabase = themesServiceDatabase;
  }

  /** Sets the user directory service */
  @Reference
  public void setUserDirectoryService(UserDirectoryService userDirectoryService) {
    this.userDirectoryService = userDirectoryService;
  }

  @Activate
  protected void activate(ComponentContext cc, Map<String, Object> properties) {
    if (cc != null) {
      String ccServerUrl = cc.getBundleContext().getProperty(OpencastConstants.SERVER_URL_PROPERTY);
      logger.debug("Configured server url is {}", ccServerUrl);
      if (ccServerUrl != null) {
        this.serverUrl = ccServerUrl;
      }

      modified(properties);
    }
    logger.info("Activate series endpoint");
  }

  /** OSGi callback if properties file is present */
  @Modified
  public void modified(Map<String, Object> properties) {
    if (properties == null) {
      logger.info("No configuration available, using defaults");
      return;
    }

    Object mapValue = properties.get(SERIES_HASEVENTS_DELETE_ALLOW_KEY);
    if (mapValue != null) {
      deleteSeriesWithEventsAllowed = BooleanUtils.toBoolean(mapValue.toString());
    }

    mapValue = properties.get(SERIESTAB_ONLYSERIESWITHWRITEACCESS_KEY);
    onlySeriesWithWriteAccessSeriesTab = BooleanUtils.toBoolean(Objects.toString(mapValue, "true"));

    mapValue = properties.get(EVENTSFILTER_ONLYSERIESWITHWRITEACCESS_KEY);
    onlySeriesWithWriteAccessEventsFilter = BooleanUtils.toBoolean(Objects.toString(mapValue, "true"));

    properties.forEach((key, value) -> {
      var matches = TOBIRA_CONFIG.matcher(key);
      if (!matches.matches()) {
        return;
      }
      var tobira = TobiraService.getTobira(matches.group("organization"));
      switch (matches.group("key")) {
        case "origin":
          tobira.setOrigin((String) value);
          break;
        case "trustedKey":
          tobira.setTrustedKey((String) value);
          break;
        default:
          throw new RuntimeException("unhandled Tobira config key");
      }
    });

    logger.info("Configuration updated");
  }

  @GET
  @Path("{seriesId}/access.json")
  @SuppressWarnings("unchecked")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getseriesaccessinformation",
      description = "Get the access information of a series",
      returnDescription = "The access information",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier",
              type = Type.STRING)
      }, responses = {
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "The required form params were missing in the "
              + "request."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "If the series has not been found."),
          @RestResponse(responseCode = SC_OK, description = "The access information "),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response getSeriesAccessInformation(@PathParam("seriesId") String seriesId) throws NotFoundException {
    if (StringUtils.isBlank(seriesId)) {
      return RestUtil.R.badRequest("Path parameter series ID is missing");
    }

    boolean hasProcessingEvents = hasProcessingEvents(seriesId);

    // Add all available ACLs to the response
    JsonArray systemAclsJson = new JsonArray();
    List<ManagedAcl> acls = getAclService().getAcls();
    for (ManagedAcl acl : acls) {
      systemAclsJson.add(fromJettison(AccessInformationUtil.serializeManagedAcl(acl)));
    }

    JsonObject seriesAccessJson = new JsonObject();
    try {
      AccessControlList seriesAccessControl = seriesService.getSeriesAccessControl(seriesId);
      Optional<ManagedAcl> currentAcl = AccessInformationUtil.matchAclsLenient(acls, seriesAccessControl,
              adminUIConfiguration.getMatchManagedAclRolePrefixes());
      seriesAccessJson.addProperty("current_acl", currentAcl.isPresent() ? currentAcl.get().getId() : 0);
      seriesAccessJson.add("privileges",
              fromJettison(AccessInformationUtil.serializePrivilegesByRole(seriesAccessControl)));
      seriesAccessJson.add("acl", transformAccessControList(seriesAccessControl, userDirectoryService));
      seriesAccessJson.addProperty("locked", hasProcessingEvents);
    } catch (SeriesException e) {
      logger.error("Unable to get ACL from series {}", seriesId, e);
      return RestUtil.R.serverError();
    } catch (UnauthorizedException e) {
      return unauthorized(String.format("Unauthorized to access series %s", seriesId));
    }

    JsonObject jsonReturnObj = new JsonObject();
    jsonReturnObj.add("system_acls", systemAclsJson);
    jsonReturnObj.add("series_access", seriesAccessJson);

    return Response.ok(jsonReturnObj.toString()).build();
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("{seriesId}/metadata.json")
  @RestQuery(
      name = "getseriesmetadata",
      description = "Returns the series metadata as JSON",
      returnDescription = "Returns the series metadata as JSON",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The series metadata as JSON."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series has not been found"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response getSeriesMetadata(@PathParam("seriesId") String series) throws UnauthorizedException,
          NotFoundException, SearchIndexException {
    Optional<Series> optSeries = searchIndex.getSeries(series, securityService.getOrganization(),
        securityService.getUser());
    if (optSeries.isEmpty()) {
      return notFound("Cannot find a series with id '%s'.", series);
    }

    MetadataList metadataList = new MetadataList();
    List<SeriesCatalogUIAdapter> catalogUIAdapters = indexService.getSeriesCatalogUIAdapters();
    catalogUIAdapters.remove(indexService.getCommonSeriesCatalogUIAdapter());
    for (SeriesCatalogUIAdapter adapter : catalogUIAdapters) {
      final Optional<DublinCoreMetadataCollection> optSeriesMetadata = adapter.getFields(series);
      if (optSeriesMetadata.isPresent()) {
        metadataList.add(adapter.getFlavor().toString(), adapter.getUITitle(), optSeriesMetadata.get());
      }
    }
    metadataList.add(indexService.getCommonSeriesCatalogUIAdapter(), getSeriesMetadata(optSeries.get()));
    return okJson(MetadataJson.listToJson(metadataList, true, false));
  }

  /**
   * Loads the metadata for the given series
   *
   * @param series
   *          the source {@link Series}
   * @return a {@link DublinCoreMetadataCollection} instance with all the series metadata
   */
  private DublinCoreMetadataCollection getSeriesMetadata(Series series) {
    DublinCoreMetadataCollection metadata = indexService.getCommonSeriesCatalogUIAdapter().getRawFields();

    MetadataField title = metadata.getOutputFields().get(DublinCore.PROPERTY_TITLE.getLocalName());
    metadata.removeField(title);
    MetadataField newTitle = new MetadataField(title);
    newTitle.setValue(series.getTitle());
    metadata.addField(newTitle);

    MetadataField subject = metadata.getOutputFields().get(DublinCore.PROPERTY_SUBJECT.getLocalName());
    metadata.removeField(subject);
    MetadataField newSubject = new MetadataField(subject);
    newSubject.setValue(series.getSubject());
    metadata.addField(newSubject);

    MetadataField description = metadata.getOutputFields().get(DublinCore.PROPERTY_DESCRIPTION.getLocalName());
    metadata.removeField(description);
    MetadataField newDescription = new MetadataField(description);
    newDescription.setValue(series.getDescription());
    metadata.addField(newDescription);

    MetadataField language = metadata.getOutputFields().get(DublinCore.PROPERTY_LANGUAGE.getLocalName());
    metadata.removeField(language);
    MetadataField newLanguage = new MetadataField(language);
    newLanguage.setValue(series.getLanguage());
    metadata.addField(newLanguage);

    MetadataField rightsHolder = metadata.getOutputFields().get(DublinCore.PROPERTY_RIGHTS_HOLDER.getLocalName());
    metadata.removeField(rightsHolder);
    MetadataField newRightsHolder = new MetadataField(rightsHolder);
    newRightsHolder.setValue(series.getRightsHolder());
    metadata.addField(newRightsHolder);

    MetadataField license = metadata.getOutputFields().get(DublinCore.PROPERTY_LICENSE.getLocalName());
    metadata.removeField(license);
    MetadataField newLicense = new MetadataField(license);
    newLicense.setValue(series.getLicense());
    metadata.addField(newLicense);

    MetadataField organizers = metadata.getOutputFields().get(DublinCore.PROPERTY_CREATOR.getLocalName());
    metadata.removeField(organizers);
    MetadataField newOrganizers = new MetadataField(organizers);
    newOrganizers.setValue(series.getOrganizers());
    metadata.addField(newOrganizers);

    MetadataField contributors = metadata.getOutputFields().get(DublinCore.PROPERTY_CONTRIBUTOR.getLocalName());
    metadata.removeField(contributors);
    MetadataField newContributors = new MetadataField(contributors);
    newContributors.setValue(series.getContributors());
    metadata.addField(newContributors);

    MetadataField publishers = metadata.getOutputFields().get(DublinCore.PROPERTY_PUBLISHER.getLocalName());
    metadata.removeField(publishers);
    MetadataField newPublishers = new MetadataField(publishers);
    newPublishers.setValue(series.getPublishers());
    metadata.addField(newPublishers);

    // Admin UI only field
    MetadataField createdBy = new MetadataField(
        "createdBy",
        null,
        "EVENTS.SERIES.DETAILS.METADATA.CREATED_BY",
        true,
        false,
        null,
        null,
        MetadataField.Type.TEXT,
        null,
        null,
        CREATED_BY_UI_ORDER,
        null,
        null,
        null,
        null);
    createdBy.setValue(series.getCreator());
    metadata.addField(createdBy);

    MetadataField uid = metadata.getOutputFields().get(DublinCore.PROPERTY_IDENTIFIER.getLocalName());
    metadata.removeField(uid);
    MetadataField newUID = new MetadataField(uid);
    newUID.setValue(series.getIdentifier());
    metadata.addField(newUID);

    return metadata;
  }

  @PUT
  @Path("{seriesId}/metadata")
  @RestQuery(
      name = "updateseriesmetadata",
      description = "Update the series metadata with the one given JSON",
      returnDescription = "Returns OK if the metadata have been saved.",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      restParameters = {
          @RestParameter(name = "metadata", isRequired = true, type = RestParameter.Type.TEXT, description = "The list "
              + "of metadata to update")
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The series metadata as JSON."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series has not been found"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response updateSeriesMetadata(@PathParam("seriesId") String seriesID,
          @FormParam("metadata") String metadataJSON) throws UnauthorizedException, NotFoundException,
          SearchIndexException {
    try {
      MetadataList metadataList = indexService.updateAllSeriesMetadata(seriesID, metadataJSON, searchIndex);
      return okJson(MetadataJson.listToJson(metadataList, true, false));
    } catch (IllegalArgumentException e) {
      return RestUtil.R.badRequest(e.getMessage());
    } catch (IndexServiceException e) {
      return RestUtil.R.serverError();
    }
  }

  @GET
  @Path("new/metadata")
  @RestQuery(
      name = "getNewMetadata",
      description = "Returns all the data related to the metadata tab in the new series modal as JSON",
      returnDescription = "All the data related to the series metadata tab as JSON",
      responses = {
          @RestResponse(responseCode = SC_OK, description = "Returns all the data related to the series metadata tab "
              + "as JSON")
      })
  public Response getNewMetadata() {
    MetadataList metadataList = indexService.getMetadataListWithAllSeriesCatalogUIAdapters();
    final DublinCoreMetadataCollection metadataByAdapter = metadataList
            .getMetadataByAdapter(indexService.getCommonSeriesCatalogUIAdapter());
    if (metadataByAdapter != null) {
      DublinCoreMetadataCollection collection = metadataByAdapter;
      safelyRemoveField(collection, "identifier");
      metadataList.add(indexService.getCommonSeriesCatalogUIAdapter(), collection);
    }
    return okJson(MetadataJson.listToJson(metadataList, true, false));
  }

  private void safelyRemoveField(DublinCoreMetadataCollection collection, String fieldName) {
    MetadataField metadataField = collection.getOutputFields().get(fieldName);
    if (metadataField != null) {
      collection.removeField(metadataField);
    }
  }

  @GET
  @Path("new/themes")
  @SuppressWarnings("unchecked")
  @RestQuery(
      name = "getNewThemes",
      description = "Returns all the data related to the themes tab in the new series modal as JSON",
      returnDescription = "All the data related to the series themes tab as JSON",
      responses = {
          @RestResponse(responseCode = SC_OK, description = "Returns all the data related to the series themes tab as "
              + "JSON")
      })
  public Response getNewThemes() {
    SortCriterion sortCriterion = new SortCriterion("name", Order.Ascending);
    ArrayList<SortCriterion> sortCriteria = new ArrayList<>();
    sortCriteria.add(sortCriterion);
    List<Theme> results = themesServiceDatabase.findThemes(
        Optional.ofNullable(Integer.MAX_VALUE),
        Optional.ofNullable(0),
        sortCriteria,
        Optional.empty(),
        Optional.empty()
    );

    JsonObject themesJson = new JsonObject();
    for (Theme theme : results) {
      JsonObject themeInfoJson = new JsonObject();
      themeInfoJson.addProperty("name", theme.getName());
      themeInfoJson.addProperty("description", theme.getDescription());
      themesJson.add(String.valueOf(theme.getId().get()), themeInfoJson);
    }

    return Response.ok(themesJson.toString()).build();
  }

  private TobiraService getTobira() {
    return TobiraService.getTobira(securityService.getOrganization().getId());
  }

  @GET
  @Path("new/tobira/page")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getTobiraPage",
      description = "Returns data about the page tree of a connected Tobira instance for use in the series creation "
          + "wizard",
      returnDescription = "Information about a given page in Tobira, and its direct children",
      restParameters = {
          @RestParameter(
              name = "path",
              isRequired = true,
              type = STRING,
              description = "The path of the page you want information about"
      )},
      responses = {
              @RestResponse(
                  responseCode = SC_OK,
                  description = "Data about the given page in Tobira. Note that this does not mean the page exists!"),
              @RestResponse(
                  responseCode = SC_NOT_FOUND,
                  description = "Nonexistent `path`"),
              @RestResponse(
                  responseCode = SC_BAD_REQUEST,
                  description = "missing `path`"),
              @RestResponse(
                  responseCode = SC_SERVICE_UNAVAILABLE,
                  description = "Tobira is not configured (correctly)")
      })
  public Response getTobiraPage(@QueryParam("path") String path) throws IOException, InterruptedException {
    if (path == null) {
      throw new WebApplicationException("`path` missing", BAD_REQUEST);
    }

    var tobira = getTobira();
    if (!tobira.ready()) {
      return Response.status(Status.SERVICE_UNAVAILABLE)
              .entity("Tobira is not configured (correctly)")
              .build();
    }

    try {
      var page = tobira.getPage(path).getAsJsonObject("page");
      if (page == null) {
        throw new WebApplicationException(NOT_FOUND);
      }
      return Response.ok(page.toString()).build();
    } catch (TobiraException e) {
      throw new WebApplicationException(e, Status.INTERNAL_SERVER_ERROR);
    }
  }

  @POST
  @Path("new")
  @RestQuery(
      name = "createNewSeries",
      description = "Creates a new series by the given metadata as JSON",
      returnDescription = "The created series id",
      restParameters = {
          @RestParameter(name = "metadata", isRequired = true, description = "The metadata as JSON",
              type = RestParameter.Type.TEXT)
      },
      responses = {
          @RestResponse(responseCode = HttpServletResponse.SC_CREATED, description = "Returns the created series id"),
          @RestResponse(responseCode = HttpServletResponse.SC_BAD_REQUEST, description = "he request could not be "
              + "fulfilled due to the incorrect syntax of the request"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If user doesn't have rights to create the "
              + "series")
      })
  public Response createNewSeries(@FormParam("metadata") String metadata) throws UnauthorizedException {
    try {
      JsonObject metadataJson;
      try {
        metadataJson = GsonUtil.parse(metadata).getAsJsonObject();
      } catch (Exception e) {
        throw new IllegalArgumentException("Unable to parse metadata " + metadata, e);
      }

      if (metadataJson == null) {
        throw new IllegalArgumentException("No metadata set to create series");
      }

      String seriesId = indexService.createSeries(metadataJson);

      var mounted = mountSeriesInTobira(seriesId, metadataJson);

      var responseObject = new JsonObject();
      responseObject.addProperty("id", seriesId);
      responseObject.addProperty("mounted", mounted);

      return Response.created(URI.create(UrlSupport.concat(serverUrl, "admin-ng/series/", seriesId, "metadata.json")))
              .entity(responseObject.toString()).build();
    } catch (IllegalArgumentException e) {
      return RestUtil.R.badRequest(e.getMessage());
    } catch (IndexServiceException e) {
      return RestUtil.R.serverError();
    }
  }

  private boolean mountSeriesInTobira(String seriesId, JsonObject params) {
    var tobira = getTobira();
    if (!tobira.ready()) {
      return false;
    }

    var tobiraParams = params.get("tobira");
    if (tobiraParams == null || !tobiraParams.isJsonObject()) {
      return false;
    }
    var tobiraParamsObject = tobiraParams.getAsJsonObject();

    var metadataCatalogs = params.getAsJsonArray("metadata");
    var firstCatalog = metadataCatalogs.get(0).getAsJsonObject();
    var metadataFields = firstCatalog.getAsJsonArray("fields");
    var title = StreamSupport.stream(metadataFields.spliterator(), false)
            .map(JsonElement::getAsJsonObject)
            .filter(field -> field.has("id") && "title".equals(field.get("id").getAsString()))
            .findAny()
            .map(field -> field.get("value").getAsString())
            .get();

    var series = new JsonObject();
    series.addProperty("opencastId", seriesId);
    series.addProperty("title", title);
    tobiraParamsObject.add("series", series);

    try {
      // TobiraService speaks plain collections, so hand it the tree converted into one
      tobira.mount(GsonUtil.gson().fromJson(tobiraParamsObject, Map.class));
    } catch (TobiraException e) {
      return false;
    }

    return true;
  }

  @DELETE
  @Path("{seriesId}")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "deleteseries",
      description = "Delete a series.",
      returnDescription = "Ok if the series has been deleted.",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The id of the series to delete.",
              type = STRING),
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The series has been deleted."),
          @RestResponse(responseCode = HttpServletResponse.SC_NOT_FOUND, description = "The series could not be found.")
      })
  public Response deleteSeries(@PathParam("seriesId") String id) throws NotFoundException {
    try {
      indexService.removeSeries(id);
      return Response.ok().build();
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Unable to delete the series '{}' due to", id, e);
      return Response.serverError().build();
    }
  }

  @POST
  @Path("deleteSeries")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "deletemultipleseries",
      description = "Deletes a json list of series by their given ids e.g. [\"Series-1\", \"Series-2\"]",
      returnDescription = "A JSON object with arrays that show whether a series was deleted, was not found or there "
          + "was an error deleting it.",
      responses = {
          @RestResponse(description = "Series have been deleted", responseCode = HttpServletResponse.SC_OK),
          @RestResponse(description = "The list of ids could not be parsed into a json list.",
              responseCode = HttpServletResponse.SC_BAD_REQUEST)
      })
  public Response deleteMultipleSeries(String seriesIdsContent) throws NotFoundException {
    if (StringUtils.isBlank(seriesIdsContent)) {
      return Response.status(Status.BAD_REQUEST).build();
    }

    JsonArray seriesIdsArray;
    try {
      seriesIdsArray = GsonUtil.gson().fromJson(seriesIdsContent, JsonArray.class);
    } catch (JsonParseException e) {
      logger.error("Unable to parse '{}'", seriesIdsContent, e);
      return Response.status(Status.BAD_REQUEST).build();
    } catch (ClassCastException | IllegalStateException e) {
      logger.error("Unable to cast '{}' to a JSON array", seriesIdsContent, e);
      return Response.status(Status.BAD_REQUEST).build();
    }

    BulkOperationResult result = new BulkOperationResult();
    for (Object seriesId : seriesIdsArray) {
      try {
        indexService.removeSeries(seriesId.toString());
        result.addOk(seriesId.toString());
      } catch (NotFoundException e) {
        result.addNotFound(seriesId.toString());
      } catch (Exception e) {
        logger.error("Unable to remove the series '{}'", seriesId.toString(), e);
        result.addServerError(seriesId.toString());
      }
    }
    return Response.ok(result.toJson()).build();
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("series.json")
  @RestQuery(
      name = "listSeriesAsJson",
      description = "Returns the series matching the query parameters",
      returnDescription = "Returns the series search results as JSON",
      restParameters = {
          @RestParameter(name = "sortorganizer", isRequired = false, description = "The sort type to apply to the "
              + "series organizer or organizers either Ascending or Descending.", type = STRING),
          @RestParameter(name = "sort", description = "The order instructions used to sort the query result. Must be "
              + "in the form '<field name>:(ASC|DESC)'", isRequired = false, type = STRING),
          @RestParameter(name = "filter", isRequired = false, description = "The filter used for the query. They "
              + "should be formated like that: 'filter1:value1,filter2,value2'", type = STRING),
          @RestParameter(name = "offset", isRequired = false, description = "The page offset", type = INTEGER,
              defaultValue = "0"),
          @RestParameter(name = "limit", isRequired = false, description = "The limit to define the number of "
              + "returned results (-1 for all)", type = INTEGER, defaultValue = "100")
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The access control list."),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response getSeries(@QueryParam("filter") String filter, @QueryParam("sort") String sort,
      @QueryParam("offset") int offset, @QueryParam("limit") int limit)
          throws UnauthorizedException {
    try {
      logger.debug("Requested series list");
      SeriesSearchQuery query = new SeriesSearchQuery(securityService.getOrganization().getId(),
              securityService.getUser());
      Optional<String> optSort = Optional.ofNullable(trimToNull(sort));

      if (offset != 0) {
        query.withOffset(offset);
      }

      // If limit is 0, we set the default limit
      query.withLimit(limit == 0 ? DEFAULT_LIMIT : limit);

      Map<String, String> filters = RestUtils.parseFilter(filter);
      for (String name : filters.keySet()) {
        if (SeriesListQuery.FILTER_ACL_NAME.equals(name)) {
          query.withManagedAcl(filters.get(name));
        } else if (SeriesListQuery.FILTER_CONTRIBUTORS_NAME.equals(name)) {
          query.withContributor(filters.get(name));
        } else if (SeriesListQuery.FILTER_CREATIONDATE_NAME.equals(name)) {
          try {
            Tuple<Date, Date> fromAndToCreationRange = RestUtils.getFromAndToDateRange(filters.get(name));
            query.withCreatedFrom(fromAndToCreationRange.getA());
            query.withCreatedTo(fromAndToCreationRange.getB());
          } catch (IllegalArgumentException e) {
            return RestUtil.R.badRequest(e.getMessage());
          }
        } else if (SeriesListQuery.FILTER_CREATOR_NAME.equals(name)) {
          query.withCreator(filters.get(name));
        } else if (SeriesListQuery.FILTER_TEXT_NAME.equals(name)) {
          query.withText(filters.get(name));
        } else if (SeriesListQuery.FILTER_LANGUAGE_NAME.equals(name)) {
          query.withLanguage(filters.get(name));
        } else if (SeriesListQuery.FILTER_LICENSE_NAME.equals(name)) {
          query.withLicense(filters.get(name));
        } else if (SeriesListQuery.FILTER_ORGANIZERS_NAME.equals(name)) {
          query.withOrganizer(filters.get(name));
        } else if (SeriesListQuery.FILTER_SUBJECT_NAME.equals(name)) {
          query.withSubject(filters.get(name));
        } else if (SeriesListQuery.FILTER_TITLE_NAME.equals(name)) {
          query.withTitle(filters.get(name));
        } else if (SeriesListQuery.FILTER_READ_ACCESS_NAME.equals(name)) {
          query.withAccessControlEntry(filters.get(name), Permissions.Action.READ);
        } else if (SeriesListQuery.FILTER_WRITE_ACCESS_NAME.equals(name)) {
          query.withAccessControlEntry(filters.get(name), Permissions.Action.WRITE);
        }
      }

      if (optSort.isPresent()) {
        ArrayList<SortCriterion> sortCriteria = RestUtils.parseSortQueryParameter(optSort.get());
        for (SortCriterion criterion : sortCriteria) {

          switch (criterion.getFieldName()) {
            case SeriesIndexSchema.TITLE:
              query.sortByTitle(criterion.getOrder());
              break;
            case SeriesIndexSchema.CONTRIBUTORS:
              query.sortByContributors(criterion.getOrder());
              break;
            case SeriesIndexSchema.ORGANIZERS:
              query.sortByOrganizers(criterion.getOrder());
              break;
            case SeriesIndexSchema.CREATED_DATE_TIME:
              query.sortByCreatedDateTime(criterion.getOrder());
              break;
            case SeriesIndexSchema.MANAGED_ACL:
              query.sortByManagedAcl(criterion.getOrder());
              break;
            default:
              logger.info("Unknown filter criteria {}", criterion.getFieldName());
              return Response.status(SC_BAD_REQUEST).build();
          }
        }
      }

      // We search for write actions
      if (onlySeriesWithWriteAccessSeriesTab) {
        query.withoutActions();
        query.withAction(Permissions.Action.WRITE);
        query.withAction(Permissions.Action.READ);
      }

      logger.trace("Using Query: " + query.toString());

      SearchResult<Series> result = searchIndex.getByQuery(query);
      if (logger.isDebugEnabled()) {
        logger.debug("Found {} results in {} ms", result.getDocumentCount(), result.getSearchTime());
      }

      List<JsonObject> series = new ArrayList<>();
      for (SearchResultItem<Series> item : result.getItems()) {
        JsonObject sJson = new JsonObject();
        Series s = item.getSource();

        sJson.addProperty("id", s.getIdentifier());
        sJson.addProperty("title", safeString(s.getTitle()));
        sJson.add("organizers", collectionToJsonArray(s.getOrganizers()));
        sJson.add("contributors", collectionToJsonArray(s.getContributors()));
        if (s.getCreator() != null) {
          sJson.addProperty("createdBy", s.getCreator());
        }
        if (s.getCreatedDateTime() != null) {
          sJson.addProperty("creation_date", toUTC(s.getCreatedDateTime().getTime()));
        }
        if (s.getLanguage() != null) {
          sJson.addProperty("language", s.getLanguage());
        }
        if (s.getLicense() != null) {
          sJson.addProperty("license", s.getLicense());
        }
        if (s.getRightsHolder() != null) {
          sJson.addProperty("rightsHolder", s.getRightsHolder());
        }
        if (StringUtils.isNotBlank(s.getManagedAcl())) {
          sJson.addProperty("managedAcl", s.getManagedAcl());
        }

        series.add(sJson);
      }

      logger.debug("Request done");

      return okJsonList(series, offset, limit, result.getHitCount());
    } catch (Exception e) {
      logger.warn("Could not perform search query", e);
      throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
    }
  }

  /**
   * Search all user series with write or read-only permissions.
   *
   * @param writeAccess
   *         true: write access
   *         false: read-only access
   * @return user series with write or read-only access,
   *         depending on the parameter
   */
  public Map<String, String> getUserSeriesByAccess(boolean writeAccess) {
    SeriesListQuery query = new SeriesListQuery();
    if (writeAccess) {
      query.withoutPermissions();
      query.withReadPermission(true);
      query.withWritePermission(true);
    }
    try {
      return listProvidersService.getList(SeriesListProvider.PROVIDER_PREFIX, query, true);
    } catch (ListProviderException e) {
      logger.warn("Could not perform search query.", e);
      throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
    }
  }

  @SuppressWarnings("unchecked")
  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("{id}/properties")
  @RestQuery(
      name = "getSeriesProperties",
      description = "Returns the series properties",
      returnDescription = "Returns the series properties as JSON",
      pathParameters = {
          @RestParameter(name = "id", description = "ID of series", isRequired = true, type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The access control list."),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response getSeriesPropertiesAsJson(@PathParam("id") String seriesId) throws UnauthorizedException,
          NotFoundException {
    if (StringUtils.isBlank(seriesId)) {
      logger.warn("Series id parameter is blank '{}'.", seriesId);
      return Response.status(BAD_REQUEST).build();
    }
    try {
      Map<String, String> properties = seriesService.getSeriesProperties(seriesId);
      JsonArray jsonProperties = new JsonArray();
      for (String name : properties.keySet()) {
        JsonObject property = new JsonObject();
        property.addProperty(name, properties.get(name));
        jsonProperties.add(property);
      }
      return Response.ok(jsonProperties.toString()).build();
    } catch (UnauthorizedException e) {
      throw e;
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.warn("Could not perform search query: {}", e.getMessage());
    }
    throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("{seriesId}/property/{propertyName}.json")
  @RestQuery(
      name = "getSeriesProperty",
      description = "Returns a series property value",
      returnDescription = "Returns the series property value",
      pathParameters = {
          @RestParameter(name = "seriesId", description = "ID of series", isRequired = true, type = Type.STRING),
          @RestParameter(name = "propertyName", description = "Name of series property", isRequired = true,
              type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The access control list."),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response getSeriesProperty(@PathParam("seriesId") String seriesId,
      @PathParam("propertyName") String propertyName) throws UnauthorizedException, NotFoundException {
    if (StringUtils.isBlank(seriesId)) {
      logger.warn("Series id parameter is blank '{}'.", seriesId);
      return Response.status(BAD_REQUEST).build();
    }
    if (StringUtils.isBlank(propertyName)) {
      logger.warn("Series property name parameter is blank '{}'.", propertyName);
      return Response.status(BAD_REQUEST).build();
    }
    try {
      String propertyValue = seriesService.getSeriesProperty(seriesId, propertyName);
      return Response.ok(propertyValue).build();
    } catch (UnauthorizedException e) {
      throw e;
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.warn("Could not perform search query", e);
    }
    throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
  }

  @POST
  @Path("/{seriesId}/property")
  @RestQuery(
      name = "updateSeriesProperty",
      description = "Updates a series property",
      returnDescription = "No content.",
      restParameters = {
          @RestParameter(name = "name", isRequired = true, description = "The property's name", type = TEXT),
          @RestParameter(name = "value", isRequired = true, description = "The property's value", type = TEXT)
      },
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_NOT_FOUND, description = "No series with this identifier was found."),
          @RestResponse(responseCode = SC_NO_CONTENT, description = "The access control list has been updated."),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action"),
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "The required path or form params were missing "
              + "in the request.")
      })
  public Response updateSeriesProperty(@PathParam("seriesId") String seriesId, @FormParam("name") String name,
      @FormParam("value") String value) throws UnauthorizedException {
    if (StringUtils.isBlank(seriesId)) {
      logger.warn("Series id parameter is blank '{}'.", seriesId);
      return Response.status(BAD_REQUEST).build();
    }
    if (StringUtils.isBlank(name)) {
      logger.warn("Name parameter is blank '{}'.", name);
      return Response.status(BAD_REQUEST).build();
    }
    if (StringUtils.isBlank(value)) {
      logger.warn("Series id parameter is blank '{}'.", value);
      return Response.status(BAD_REQUEST).build();
    }
    try {
      seriesService.updateSeriesProperty(seriesId, name, value);
      return Response.status(NO_CONTENT).build();
    } catch (NotFoundException e) {
      return Response.status(NOT_FOUND).build();
    } catch (SeriesException e) {
      logger.warn("Could not update series property for series {} property {}:{}", seriesId, name, value, e);
    }
    throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
  }

  @DELETE
  @Path("{seriesId}/property/{propertyName}")
  @RestQuery(
      name = "deleteSeriesProperty",
      description = "Deletes a series property",
      returnDescription = "No Content",
      pathParameters = {
          @RestParameter(name = "seriesId", description = "ID of series", isRequired = true, type = Type.STRING),
          @RestParameter(name = "propertyName", description = "Name of series property", isRequired = true,
              type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_NO_CONTENT, description = "The series property has been deleted."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series or property has not been found."),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response deleteSeriesProperty(@PathParam("seriesId") String seriesId,
      @PathParam("propertyName") String propertyName) throws UnauthorizedException, NotFoundException {
    if (StringUtils.isBlank(seriesId)) {
      logger.warn("Series id parameter is blank '{}'.", seriesId);
      return Response.status(BAD_REQUEST).build();
    }
    if (StringUtils.isBlank(propertyName)) {
      logger.warn("Series property name parameter is blank '{}'.", propertyName);
      return Response.status(BAD_REQUEST).build();
    }
    try {
      seriesService.deleteSeriesProperty(seriesId, propertyName);
      return Response.status(NO_CONTENT).build();
    } catch (UnauthorizedException | NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.warn("Could not delete series '{}' property '{}' query", seriesId, propertyName, e);
    }
    throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
  }

  /**
   * Creates an ok response with the entity being the theme id and name.
   *
   * @param theme
   *          The theme to get the id and name from.
   * @return A {@link Response} with the theme id and name as json contents
   */
  private Response getSimpleThemeJsonResponse(Theme theme) {
    JsonObject json = new JsonObject();
    json.addProperty(Long.toString(theme.getId().get()), theme.getName());
    return okJson(json);
  }

  @GET
  @Produces(MediaType.APPLICATION_JSON)
  @Path("{seriesId}/theme.json")
  @RestQuery(
      name = "getSeriesTheme",
      description = "Returns the series theme id and name as JSON",
      returnDescription = "Returns the series theme name and id as JSON",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The series theme id and name as JSON."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series or theme has not been found")
      })
  public Response getSeriesTheme(@PathParam("seriesId") String seriesId) {
    Long themeId;
    try {
      Optional<Series> series = searchIndex.getSeries(seriesId, securityService.getOrganization(),
          securityService.getUser());
      if (series.isEmpty()) {
        return notFound("Cannot find a series with id {}", seriesId);
      }

      themeId = series.get().getTheme();
    } catch (SearchIndexException e) {
      if (e.isBadRequest()) {
        logger.warn("Unable to get series {}: {}", seriesId, e.getMessage());
        throw new WebApplicationException(Status.BAD_REQUEST);
      }
      logger.error("Unable to get series {}", seriesId, e);
      throw new WebApplicationException(e);
    }

    // If no theme is set return empty JSON
    if (themeId == null) {
      return okJson(new JsonObject());
    }

    try {
      Theme theme = themesServiceDatabase.getTheme(themeId);
      return getSimpleThemeJsonResponse(theme);
    } catch (NotFoundException e) {
      return notFound("Cannot find a theme with id {}", themeId);
    } catch (ThemesServiceDatabaseException e) {
      logger.error("Unable to get theme {}", themeId, e);
      throw new WebApplicationException(e);
    }
  }

  @PUT
  @Path("{seriesId}/theme")
  @RestQuery(
      name = "updateSeriesTheme",
      description = "Update the series theme id",
      returnDescription = "Returns the id and name of the theme.",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      restParameters = {
          @RestParameter(name = "themeId", isRequired = true, type = RestParameter.Type.INTEGER, description = "The "
              + "id of the theme for this series")
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The series theme has been updated and the theme id and "
              + "name are returned as JSON."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series or theme has not been found"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response updateSeriesTheme(@PathParam("seriesId") String seriesID, @FormParam("themeId") long themeId)
          throws UnauthorizedException, NotFoundException {
    try {
      Theme theme = themesServiceDatabase.getTheme(themeId);
      seriesService.updateSeriesProperty(seriesID, THEME_KEY, Long.toString(themeId));
      return getSimpleThemeJsonResponse(theme);
    } catch (SeriesException e) {
      logger.error("Unable to update series theme {}", themeId, e);
      throw new WebApplicationException(e);
    } catch (ThemesServiceDatabaseException e) {
      logger.error("Unable to get theme {}", themeId, e);
      throw new WebApplicationException(e);
    }
  }

  @DELETE
  @Path("{seriesId}/theme")
  @RestQuery(
      name = "deleteSeriesTheme",
      description = "Removes the theme from the series",
      returnDescription = "Returns no content",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier", type = STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_NO_CONTENT, description = "The series theme has been removed"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series has not been found"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response deleteSeriesTheme(@PathParam("seriesId") String seriesID) throws UnauthorizedException,
          NotFoundException {
    try {
      seriesService.deleteSeriesProperty(seriesID, THEME_KEY);
      return Response.noContent().build();
    } catch (SeriesException e) {
      logger.error("Unable to remove theme from series {}", seriesID, e);
      throw new WebApplicationException(e);
    }
  }

  @GET
  @Path("{seriesId}/tobira/pages")
  @RestQuery(
      name = "getSeriesHostPages",
      description = "Returns the pages of a connected Tobira instance that contain the given series",
      returnDescription = "The Tobira pages that contain the given series",
      pathParameters = {
          @RestParameter(
              name = "seriesId",
              isRequired = true,
              description = "The series identifier",
              type = STRING) },
      responses = {
          @RestResponse(
              responseCode = SC_OK,
              description = "The Tobira pages containing the given series"),
          @RestResponse(
              responseCode = SC_NOT_FOUND,
              description = "Tobira doesn't know about the given series"),
          @RestResponse(
              responseCode = SC_SERVICE_UNAVAILABLE,
              description = "Tobira is not configured (correctly)") })
public Response getSeriesHostPages(@PathParam("seriesId") String seriesId) {
    var tobira = getTobira();
    if (!tobira.ready()) {
      return Response.status(Status.SERVICE_UNAVAILABLE)
              .entity("Tobira is not configured (correctly)")
              .build();
    }

    try {
      var seriesData = tobira.getHostPages(seriesId);
      if (seriesData == null) {
        throw new WebApplicationException(NOT_FOUND);
      }
      seriesData.addProperty("baseURL", tobira.getOrigin());
      return Response.ok(seriesData.toString()).build();
    } catch (TobiraException e) {
      throw new WebApplicationException(e, Status.INTERNAL_SERVER_ERROR);
    }
  }

  @POST
  @Path("{seriesId}/tobira/path")
  @RestQuery(
      name = "updateSeriesTobiraPath",
      description = "Updates the path of the given series in a connected Tobira instance",
      returnDescription = "Status code",
      pathParameters = {
          @RestParameter(
              name = "seriesId",
              isRequired = true,
              description = "The series id",
              type = STRING) },
      restParameters = {
          @RestParameter(
              name = "pathComponents",
              isRequired = true,
              description = "List of realms with name and path segment on path to series.",
              type = TEXT),
          @RestParameter(
              name = "currentPath",
              isRequired = false,
              description = "Path where the series is currently mounted.",
              type = STRING),
          @RestParameter(
              name = "targetPath",
              isRequired = true,
              description = "Path where the series will be mounted.",
              type = STRING) },
      responses = {
          @RestResponse(
              responseCode = SC_OK,
              description = "The path of the series has successfully been updated in Tobira."),
          @RestResponse(
              responseCode = SC_NOT_FOUND,
              description = "Tobira doesn't know about the given series"),
          @RestResponse(
              responseCode = SC_SERVICE_UNAVAILABLE,
              description = "Tobira is not configured (correctly)") })
  public Response updateSeriesTobiraPath(
      @PathParam("seriesId") String seriesId,
      @FormParam("pathComponents") String pathComponents,
      @FormParam("currentPath") String currentPath,
      @FormParam("targetPath") String targetPath
  ) throws IOException, InterruptedException {
    if (targetPath == null) {
      throw new WebApplicationException("target path is missing", BAD_REQUEST);
    }

    var tobira = getTobira();
    if (!tobira.ready()) {
      return Response.status(Status.SERVICE_UNAVAILABLE)
              .entity("Tobira is not configured (correctly)")
              .build();
    }

    try {
      var paths = new ArrayList<JsonObject>();
      GsonUtil.gson().fromJson(pathComponents, JsonArray.class)
              .forEach(component -> paths.add(component.getAsJsonObject()));

      var mountParams = new HashMap<String, Object>();
      mountParams.put("seriesId", seriesId);
      mountParams.put("targetPath", targetPath);

      tobira.createRealmLineage(paths);
      tobira.addSeriesMountPoint(mountParams);

      if (currentPath != null && !currentPath.trim().isEmpty()) {
        var unmountParams = new HashMap<String, Object>();
        unmountParams.put("seriesId", seriesId);
        unmountParams.put("currentPath", currentPath);
        tobira.removeSeriesMountPoint(unmountParams);
      }

      return ok();
    } catch (Exception e) {
      return Response.status(Status.INTERNAL_SERVER_ERROR)
              .entity("Internal server error: " + e.getMessage())
              .build();
    }
  }

  @DELETE
  @Path("{seriesId}/tobira/{currentPath}")
  @RestQuery(
      name = "removeSeriesTobiraPath",
      description = "Removes the path of the given series in a connected Tobira instance",
      returnDescription = "Status code",
      pathParameters = {
          @RestParameter(
              name = "seriesId",
              isRequired = true,
              description = "The series id",
              type = STRING),
          @RestParameter(
              name = "currentPath",
              isRequired = true,
              description = "URL encoded path where the series is currently mounted.",
              type = STRING) },
      responses = {
          @RestResponse(
              responseCode = SC_OK,
              description = "The path of the series has successfully been removed in Tobira."),
          @RestResponse(
              responseCode = SC_NOT_FOUND,
              description = "Tobira doesn't know about the given series"),
          @RestResponse(
              responseCode = SC_SERVICE_UNAVAILABLE,
              description = "Tobira is not configured (correctly)") })
  public Response removeSeriesTobiraPath(
      @PathParam("seriesId") String seriesId,
      @PathParam("currentPath") String currentPath
  ) throws IOException, InterruptedException {
    var tobira = getTobira();
    if (!tobira.ready()) {
      return Response.status(Status.SERVICE_UNAVAILABLE)
              .entity("Tobira is not configured (correctly)")
              .build();
    }

    try {
      if (currentPath != null && !currentPath.trim().isEmpty()) {
        var unmountParams = new HashMap<String, Object>();
        unmountParams.put("seriesId", seriesId);
        unmountParams.put("currentPath", currentPath);
        tobira.removeSeriesMountPoint(unmountParams);
      }

      return ok();
    } catch (Exception e) {
      return Response.status(Status.INTERNAL_SERVER_ERROR)
              .entity("Internal server error: " + e.getMessage())
              .build();
    }
  }

  @POST
  @Path("/{seriesId}/access")
  @RestQuery(
      name = "applyAclToSeries",
      description = "Immediate application of an ACL to a series",
      returnDescription = "Status code",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series ID", type = STRING)
      },
      restParameters = {
          @RestParameter(name = "acl", isRequired = true, description = "The ACL to apply", type = STRING),
          @RestParameter(name = "override", isRequired = false, defaultValue = "false", description = "If true the "
              + "series ACL will take precedence over any existing episode ACL", type = BOOLEAN)
      },
      responses = {
          @RestResponse(responseCode = SC_OK, description = "The ACL has been successfully applied"),
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "Unable to parse the given ACL"),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "The series has not been found"),
          @RestResponse(responseCode = SC_INTERNAL_SERVER_ERROR, description = "Internal error"),
          @RestResponse(responseCode = SC_UNAUTHORIZED, description = "If the current user is not authorized to "
              + "perform this action")
      })
  public Response applyAclToSeries(@PathParam("seriesId") String seriesId, @FormParam("acl") String acl,
      @DefaultValue("false") @FormParam("override") boolean override) throws SearchIndexException {

    AccessControlList accessControlList;
    try {
      accessControlList = AccessControlParser.parseAcl(acl);
    } catch (Exception e) {
      logger.warn("Unable to parse ACL '{}'", acl);
      return badRequest();
    }

    if (!accessControlList.isValid()) {
      logger.debug("POST api/series/{}/access: Invalid series ACL detected", seriesId);
      return badRequest();
    }

    Optional<Series> series = searchIndex.getSeries(seriesId, securityService.getOrganization(),
        securityService.getUser());
    if (series.isEmpty()) {
      return notFound("Cannot find a series with id {}", seriesId);
    }

    if (hasProcessingEvents(seriesId)) {
      logger.warn("Can not update the ACL from series {}. Events being part of the series are currently processed.",
              seriesId);
      return conflict();
    }

    try {
      seriesService.updateAccessControl(seriesId, accessControlList, override);
      return ok();
    } catch (NotFoundException e) {
      logger.warn("Unable to find series '{}' to apply the ACL.", seriesId);
      return notFound();
    } catch (UnauthorizedException e) {
      return forbidden();
    } catch (SeriesException e) {
      logger.error("Error applying acl to series {}", seriesId);
      return serverError();
    }
  }

  /**
   * Check if the series with the given Id has events being currently processed
   *
   * @param seriesId
   *          the series Id
   * @return true if events being part of the series are currently processed
   */
  private boolean hasProcessingEvents(String seriesId) {
    EventSearchQuery query = new EventSearchQuery(securityService.getOrganization().getId(), securityService.getUser());
    long elementsCount = 0;
    query.withSeriesId(seriesId);

    try {
      query.withWorkflowState(WorkflowInstance.WorkflowState.RUNNING.toString());
      SearchResult<Event> events = searchIndex.getByQuery(query);
      elementsCount = events.getHitCount();
      query.withWorkflowState(WorkflowInstance.WorkflowState.INSTANTIATED.toString());
      events = searchIndex.getByQuery(query);
      elementsCount += events.getHitCount();
    } catch (SearchIndexException e) {
      if (e.isBadRequest()) {
        logger.warn("Could not perform search query: {}", e.getMessage());
        throw new WebApplicationException(Status.BAD_REQUEST);
      }
      logger.warn("Could not perform search query", e);
      throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
    }

    return elementsCount > 0;
  }

  @GET
  @Path("{seriesId}/hasEvents.json")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "hasEvents",
      description = "Check if given series has events",
      returnDescription = "true if series has events, otherwise false",
      pathParameters = {
          @RestParameter(name = "seriesId", isRequired = true, description = "The series identifier",
              type = Type.STRING)
      },
      responses = {
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "The required form params were missing in the "
              + "request."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "If the series has not been found."),
          @RestResponse(responseCode = SC_OK, description = "The access information ")
      })
  public Response getSeriesEvents(@PathParam("seriesId") String seriesId) throws Exception {
    if (StringUtils.isBlank(seriesId)) {
      return RestUtil.R.badRequest("Path parameter series ID is missing");
    }

    long elementsCount = 0;

    try {
      EventSearchQuery query = new EventSearchQuery(securityService.getOrganization().getId(),
          securityService.getUser());
      query.withSeriesId(seriesId);
      SearchResult<Event> result = searchIndex.getByQuery(query);
      elementsCount = result.getHitCount();
    } catch (SearchIndexException e) {
      if (e.isBadRequest()) {
        logger.warn("Could not perform search query: {}", e.getMessage());
        throw new WebApplicationException(Status.BAD_REQUEST);
      }
      logger.warn("Could not perform search query", e);
      throw new WebApplicationException(Status.INTERNAL_SERVER_ERROR);
    }

    JsonObject jsonReturnObj = new JsonObject();
    jsonReturnObj.addProperty("hasEvents", elementsCount > 0);
    return Response.ok(jsonReturnObj.toString()).build();
  }

  @GET
  @Path("configuration.json")
  @Produces(MediaType.APPLICATION_JSON)
  @RestQuery(
      name = "getseriesconfiguration",
      description = "Get the series configuration",
      returnDescription = "List of configuration keys",
      responses = {
          @RestResponse(responseCode = SC_BAD_REQUEST, description = "The required form params were missing in the "
              + "request."),
          @RestResponse(responseCode = SC_NOT_FOUND, description = "If the series has not been found."),
          @RestResponse(responseCode = SC_OK, description = "The access information ")
      })
  public Response getSeriesOptions() {
    JsonObject jsonReturnObj = new JsonObject();
    jsonReturnObj.addProperty("deleteSeriesWithEventsAllowed", deleteSeriesWithEventsAllowed);
    return Response.ok(jsonReturnObj.toString()).build();
  }

  public Boolean getOnlySeriesWithWriteAccessSeriesTab() {
    return onlySeriesWithWriteAccessSeriesTab;
  }

  public Boolean getOnlySeriesWithWriteAccessEventsFilter() {
    return onlySeriesWithWriteAccessEventsFilter;
  }
}
