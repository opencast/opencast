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

package org.opencastproject.index.service.impl;

import static org.opencastproject.metadata.dublincore.DublinCore.PROPERTY_IDENTIFIER;
import static org.opencastproject.security.api.DefaultOrganization.DEFAULT_ORGANIZATION_ID;
import static org.opencastproject.workflow.api.ConfiguredWorkflow.workflow;

import org.opencastproject.assetmanager.api.AssetManager;
import org.opencastproject.assetmanager.api.AssetManagerException;
import org.opencastproject.assetmanager.api.Snapshot;
import org.opencastproject.assetmanager.util.WorkflowPropertiesUtil;
import org.opencastproject.assetmanager.util.Workflows;
import org.opencastproject.authorization.xacml.manager.api.AclService;
import org.opencastproject.authorization.xacml.manager.api.AclServiceFactory;
import org.opencastproject.capture.CaptureParameters;
import org.opencastproject.capture.admin.api.Agent;
import org.opencastproject.capture.admin.api.AgentVersion;
import org.opencastproject.capture.admin.api.CaptureAgentStateService;
import org.opencastproject.event.comment.EventComment;
import org.opencastproject.event.comment.EventCommentException;
import org.opencastproject.event.comment.EventCommentParser;
import org.opencastproject.event.comment.EventCommentService;
import org.opencastproject.index.service.api.IndexService;
import org.opencastproject.index.service.catalog.adapter.DublinCoreMetadataUtil;
import org.opencastproject.index.service.catalog.adapter.MetadataUtils;
import org.opencastproject.index.service.catalog.adapter.events.CommonEventCatalogUIAdapter;
import org.opencastproject.index.service.catalog.adapter.series.CommonSeriesCatalogUIAdapter;
import org.opencastproject.index.service.exception.IndexServiceException;
import org.opencastproject.index.service.exception.UnsupportedAssetException;
import org.opencastproject.index.service.impl.util.EventHttpServletRequest;
import org.opencastproject.index.service.impl.util.EventUtils;
import org.opencastproject.index.service.impl.util.Retraction;
import org.opencastproject.index.service.impl.util.RetractionListener;
import org.opencastproject.index.service.util.JSONUtils;
import org.opencastproject.index.service.util.RequestUtils;
import org.opencastproject.index.service.util.RestUtils;
import org.opencastproject.ingest.api.IngestException;
import org.opencastproject.ingest.api.IngestService;
import org.opencastproject.list.api.ListProvidersService;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.EName;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElement.Type;
import org.opencastproject.mediapackage.MediaPackageElementBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.mediapackage.Publication;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.metadata.dublincore.DCMIPeriod;
import org.opencastproject.metadata.dublincore.DublinCore;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCoreMetadataCollection;
import org.opencastproject.metadata.dublincore.DublinCoreUtil;
import org.opencastproject.metadata.dublincore.DublinCoreValue;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.metadata.dublincore.EncodingSchemeUtils;
import org.opencastproject.metadata.dublincore.EventCatalogUIAdapter;
import org.opencastproject.metadata.dublincore.MetadataField;
import org.opencastproject.metadata.dublincore.MetadataJson;
import org.opencastproject.metadata.dublincore.MetadataList;
import org.opencastproject.metadata.dublincore.Precision;
import org.opencastproject.metadata.dublincore.SeriesCatalogUIAdapter;
import org.opencastproject.opensearch.api.SearchIndexException;
import org.opencastproject.opensearch.api.SearchResult;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.opensearch.index.objects.event.EventSearchQuery;
import org.opencastproject.opensearch.index.objects.series.Series;
import org.opencastproject.scheduler.api.SchedulerException;
import org.opencastproject.scheduler.api.SchedulerService;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AccessControlParser;
import org.opencastproject.security.api.AclScope;
import org.opencastproject.security.api.AuthorizationService;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.Permissions;
import org.opencastproject.security.api.SecurityConstants;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.security.util.SecurityContext;
import org.opencastproject.security.util.SecurityUtil;
import org.opencastproject.series.api.SeriesException;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.util.Checksum;
import org.opencastproject.util.ChecksumType;
import org.opencastproject.util.DateTimeSupport;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.XmlNamespaceBinding;
import org.opencastproject.util.XmlNamespaceContext;
import org.opencastproject.util.data.Tuple;
import org.opencastproject.workflow.api.ConfiguredWorkflow;
import org.opencastproject.workflow.api.WorkflowDatabaseException;
import org.opencastproject.workflow.api.WorkflowDefinition;
import org.opencastproject.workflow.api.WorkflowException;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowInstance.WorkflowState;
import org.opencastproject.workflow.api.WorkflowParsingException;
import org.opencastproject.workflow.api.WorkflowService;
import org.opencastproject.workspace.api.Workspace;

import com.google.common.net.MediaType;

import net.fortuna.ical4j.model.Period;
import net.fortuna.ical4j.model.property.RRule;

import org.apache.commons.fileupload.FileItemIterator;
import org.apache.commons.fileupload.FileItemStream;
import org.apache.commons.fileupload.FileUploadException;
import org.apache.commons.fileupload.servlet.ServletFileUpload;
import org.apache.commons.fileupload.util.Streams;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.codehaus.jettison.json.JSONException;
import org.joda.time.DateTimeZone;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.servlet.http.HttpServletRequest;

@Component(
    immediate = true,
    service = IndexService.class,
    property = {
        "service.description=Index Services Implementation"
    }
)
public class IndexServiceImpl implements IndexService {

  private static final String WORKFLOW_CONFIG_PREFIX = "org.opencastproject.workflow.config.";

  public static final String THEME_PROPERTY_NAME = "theme";

  /** The logging facility */
  private static final Logger logger = LoggerFactory.getLogger(IndexServiceImpl.class);

  private final List<EventCatalogUIAdapter> eventCatalogUIAdapters = new ArrayList<>();
  private final List<SeriesCatalogUIAdapter> seriesCatalogUIAdapters = new ArrayList<>();

  /** A parser for handling JSON documents inside the body of a request. **/
  private static final JSONParser parser = new JSONParser();

  private String attachmentRegex = "^attachment.*";
  private String catalogRegex = "^catalog.*";
  private String trackRegex = "^track.*";
  private String numberedAssetRegex = "^\\*$";

  private Pattern patternAttachment = Pattern.compile(attachmentRegex);
  private Pattern patternCatalog = Pattern.compile(catalogRegex);
  private Pattern patternTrack = Pattern.compile(trackRegex);
  private Pattern patternNumberedAsset = Pattern.compile(numberedAssetRegex);

  private AclServiceFactory aclServiceFactory;
  private AuthorizationService authorizationService;
  private CaptureAgentStateService captureAgentStateService;
  private EventCommentService eventCommentService;
  private IngestService ingestService;
  private ListProvidersService listProvidersService;
  private AssetManager assetManager;
  private SchedulerService schedulerService;
  private SecurityService securityService;
  private SeriesService seriesService;
  private UserDirectoryService userDirectoryService;
  private WorkflowService workflowService;
  private Workspace workspace;
  private OpenSearchIndex opensearchIndex;

  /** The single thread executor service */
  private ExecutorService executorService = Executors.newSingleThreadExecutor();

  private Map<Long, Retraction> retractions = new ConcurrentHashMap<>();

  /**
   * OSGi DI.
   *
   * @param aclServiceFactory
   *          the factory to set
   */
  @Reference
  public void setAclServiceFactory(AclServiceFactory aclServiceFactory) {
    this.aclServiceFactory = aclServiceFactory;
  }

  @Reference
  public void setOpenSearchIndex(OpenSearchIndex opensearchIndex) {
    this.opensearchIndex = opensearchIndex;
  }

  /**
   * OSGi DI.
   *
   * @param authorizationService
   *          the service to set
   */
  @Reference
  public void setAuthorizationService(AuthorizationService authorizationService) {
    this.authorizationService = authorizationService;
  }

  /**
   * OSGi DI.
   *
   * @param captureAgentStateService
   *          the service to set
   */
  @Reference
  public void setCaptureAgentStateService(CaptureAgentStateService captureAgentStateService) {
    this.captureAgentStateService = captureAgentStateService;
  }

  /**
   * OSGi callback for the event comment service.
   *
   * @param eventCommentService
   *          the service to set
   */
  @Reference
  public void setEventCommentService(EventCommentService eventCommentService) {
    this.eventCommentService = eventCommentService;
  }

  /**
   * OSGi callback to add {@link EventCatalogUIAdapter} instance.
   *
   * @param catalogUIAdapter
   *          the adapter to add
   */
  @Reference(
      name = "EventCatalogUIAdapter",
      cardinality = ReferenceCardinality.MULTIPLE,
      policy = ReferencePolicy.DYNAMIC,
      unbind = "removeCatalogUIAdapter"
  )
  public void addCatalogUIAdapter(EventCatalogUIAdapter catalogUIAdapter) {
    eventCatalogUIAdapters.add(catalogUIAdapter);
  }

  /**
   * OSGi callback to remove {@link EventCatalogUIAdapter} instance.
   *
   * @param catalogUIAdapter
   *          the adapter to remove
   */
  public void removeCatalogUIAdapter(EventCatalogUIAdapter catalogUIAdapter) {
    eventCatalogUIAdapters.remove(catalogUIAdapter);
  }

  /**
   * OSGi callback to add {@link SeriesCatalogUIAdapter} instance.
   *
   * @param catalogUIAdapter
   *          the adapter to add
   */
  @Reference(
      name = "SeriesCatalogUIAdapter",
      cardinality = ReferenceCardinality.MULTIPLE,
      policy = ReferencePolicy.DYNAMIC,
      unbind = "removeCatalogUIAdapter"
  )
  public void addCatalogUIAdapter(SeriesCatalogUIAdapter catalogUIAdapter) {
    seriesCatalogUIAdapters.add(catalogUIAdapter);
  }

  /**
   * OSGi callback to remove {@link SeriesCatalogUIAdapter} instance.
   *
   * @param catalogUIAdapter
   *          the adapter to remove
   */
  public void removeCatalogUIAdapter(SeriesCatalogUIAdapter catalogUIAdapter) {
    seriesCatalogUIAdapters.remove(catalogUIAdapter);
  }

  /**
   * OSGi DI.
   *
   * @param ingestService
   *          the service to set
   */
  @Reference
  public void setIngestService(IngestService ingestService) {
    this.ingestService = ingestService;
  }

  /**
   * OSGi DI.
   *
   * @param listProvidersService
   *          the service to set
   */
  @Reference
  public void setListProvidersService(ListProvidersService listProvidersService) {
    this.listProvidersService = listProvidersService;
  }

  /**
   * OSGi DI.
   *
   * @param assetManager
   *          the manager to set
   */
  @Reference
  public void setAssetManager(AssetManager assetManager) {
    this.assetManager = assetManager;
  }

  /**
   * OSGi DI.
   *
   * @param schedulerService
   *          the service to set
   */
  @Reference
  public void setSchedulerService(SchedulerService schedulerService) {
    this.schedulerService = schedulerService;
  }

  /**
   * OSGi DI.
   *
   * @param securityService
   *          the service to set
   */
  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  /**
   * OSGi DI.
   *
   * @param seriesService
   *          the service to set
   */
  @Reference
  public void setSeriesService(SeriesService seriesService) {
    this.seriesService = seriesService;
  }

  /**
   * OSGi DI.
   *
   * @param workflowService
   *          the service to set
   */
  @Reference
  public void setWorkflowService(WorkflowService workflowService) {
    this.workflowService = workflowService;
  }

  /**
   * OSGi DI.
   *
   * @param workspace
   *          the workspace to set
   */
  @Reference
  public void setWorkspace(Workspace workspace) {
    this.workspace = workspace;
  }

  /**
   * OSGi DI.
   *
   * @param userDirectoryService
   *          the service to set
   */
  @Reference
  public void setUserDirectoryService(UserDirectoryService userDirectoryService) {
    this.userDirectoryService = userDirectoryService;
  }

  /**
   *
   * @return the acl service
   */
  public AclService getAclService() {
    return aclServiceFactory.serviceFor(securityService.getOrganization());
  }

  public List<EventCatalogUIAdapter> getEventCatalogUIAdapters(String organization) {
    return eventCatalogUIAdapters.stream().filter(a -> a.handlesOrganization(organization))
            .collect(Collectors.toList());
  }

  /**
   * @param organization
   *          The organization to filter the results with.
   * @return A {@link List} of {@link SeriesCatalogUIAdapter} that provide the metadata to the front end.
   */
  public List<SeriesCatalogUIAdapter> getSeriesCatalogUIAdapters(String organization) {
    return seriesCatalogUIAdapters.stream().filter(a -> a.handlesOrganization(organization))
            .collect(Collectors.toList());
  }

  public EventCatalogUIAdapter getCommonEventCatalogUIAdapter(String organization) {
    Optional<EventCatalogUIAdapter> orgEventCatalogUIAdapter = eventCatalogUIAdapters.stream()
            .filter(a -> a instanceof CommonEventCatalogUIAdapter)
            .filter(a -> a.handlesOrganization(organization))
            .findFirst();

    if (orgEventCatalogUIAdapter.isPresent()) {
      return orgEventCatalogUIAdapter.get();
    } else if (!organization.equals(DEFAULT_ORGANIZATION_ID)) {
      return getCommonEventCatalogUIAdapter(DEFAULT_ORGANIZATION_ID);
    } else {
      throw new IllegalStateException("Common event metadata for " + DEFAULT_ORGANIZATION_ID + " needs to be "
               + "configured!");
    }
  }

  public SeriesCatalogUIAdapter getCommonSeriesCatalogUIAdapter(String organization) {
    Optional<SeriesCatalogUIAdapter> orgSeriesCatalogUIAdapter = seriesCatalogUIAdapters.stream()
            .filter(a -> a instanceof CommonSeriesCatalogUIAdapter)
            .filter(a -> a.handlesOrganization(organization))
            .findFirst();

    if (orgSeriesCatalogUIAdapter.isPresent()) {
      return orgSeriesCatalogUIAdapter.get();
    } else if (!organization.equals(DEFAULT_ORGANIZATION_ID)) {
      return getCommonSeriesCatalogUIAdapter(DEFAULT_ORGANIZATION_ID);
    } else {
      throw new IllegalStateException("Common series metadata for " + DEFAULT_ORGANIZATION_ID + " needs to be "
              + "configured!");
    }
  }

  @Override
  public List<EventCatalogUIAdapter> getEventCatalogUIAdapters() {
    return new ArrayList<>(getEventCatalogUIAdapters(securityService.getOrganization().getId()));
  }

  @Override
  public List<EventCatalogUIAdapter> getExtendedEventCatalogUIAdapters() {
    String organization = securityService.getOrganization().getId();
    return eventCatalogUIAdapters.stream().filter(a -> !(a instanceof CommonEventCatalogUIAdapter))
            .filter(a -> a.handlesOrganization(organization)).collect(Collectors.toList());
  }

  @Override
  public List<SeriesCatalogUIAdapter> getSeriesCatalogUIAdapters() {
    return new LinkedList<>(getSeriesCatalogUIAdapters(securityService.getOrganization().getId()));
  }

  @Override
  public List<SeriesCatalogUIAdapter> getExtendedSeriesCatalogUIAdapters() {
    String organization = securityService.getOrganization().getId();
    return seriesCatalogUIAdapters.stream().filter(a -> !(a instanceof CommonSeriesCatalogUIAdapter))
        .filter(a -> a.handlesOrganization(organization)).collect(Collectors.toList());
  }

  @Override
  public EventCatalogUIAdapter getCommonEventCatalogUIAdapter() {
    return getCommonEventCatalogUIAdapter(securityService.getOrganization().getId());
  }

  @Override
  public SeriesCatalogUIAdapter getCommonSeriesCatalogUIAdapter() {
    return getCommonSeriesCatalogUIAdapter(securityService.getOrganization().getId());
  }

  @Activate
  public void activate(ComponentContext cc) {
    workflowService.addWorkflowListener(new RetractionListener(this, securityService, retractions));
  }

  @Deactivate
  public void deactivate(ComponentContext cc) {
    executorService.shutdown();
  }

  @Override
  public String createEvent(HttpServletRequest request) throws IndexServiceException, UnsupportedAssetException {
    JSONObject metadataJson = null;
    MediaPackage mp = null;
    // regex for form field name matching an attachment or a catalog
    // The first sub items identifies if the file is an attachment or catalog
    // The second is the item flavor
    // Example form field names:  "catalog/captions/timedtext" and "attachment/captions/vtt"
    // The prefix of field name for attachment and catalog
    List<String> assetList = new LinkedList<String>();
    try {
      if (ServletFileUpload.isMultipartContent(request)) {
        mp = ingestService.createMediaPackage();

        for (FileItemIterator iter = new ServletFileUpload().getItemIterator(request); iter.hasNext();) {
          FileItemStream item = iter.next();

          String fieldName = item.getFieldName();
          if (item.isFormField()) {
            if ("metadata".equals(fieldName)) {
              String metadata = Streams.asString(item.openStream());
              try {
                metadataJson = (JSONObject) new JSONParser().parse(metadata);
                // in case of scheduling: Check if user has access to the CA
                if (metadataJson.containsKey("source")) {
                  final JSONObject sourceJson = (JSONObject) metadataJson.get("source");
                  if (sourceJson.containsKey("metadata")) {
                    final JSONObject sourceMetadataJson = (JSONObject) sourceJson.get("metadata");
                    if (sourceMetadataJson.containsKey("device")) {
                      SecurityUtil.checkAgentAccess(securityService, (String) sourceMetadataJson.get("device"));
                    }
                  }
                }
              } catch (Exception e) {
                logger.warn("Unable to parse metadata {}", metadata);
                throw new IllegalArgumentException("Unable to parse metadata");
              }
            }
          } else {
            // AngularJS file upload lib appends ".0" to field name, so we cut that off
            fieldName = fieldName.substring(0, fieldName.lastIndexOf("."));
            final MediaType mediaType = MediaType.parse(item.getContentType());
            final boolean accepted = RequestUtils.typeIsAccepted(item.getName(), fieldName, mediaType,
                    listProvidersService);
            if (!accepted) {
              throw new UnsupportedAssetException("Provided file format " + mediaType.toString() + " not allowed.");
            }
            if ("presenter".equals(item.getFieldName())) {
              mp = ingestService.addTrack(item.openStream(), item.getName(), MediaPackageElements.PRESENTER_SOURCE, mp);
            } else if ("presentation".equals(item.getFieldName())) {
              mp = ingestService.addTrack(item.openStream(), item.getName(), MediaPackageElements.PRESENTATION_SOURCE,
                      mp);
            } else if ("audio".equals(item.getFieldName())) {
              mp = ingestService.addTrack(item.openStream(), item.getName(),
                      new MediaPackageElementFlavor("presenter-audio", "source"), mp);
              // For dynamic uploads, cannot get flavor at this point, so saving with temporary flavor
            } else if (item.getFieldName().toLowerCase().matches(attachmentRegex)) {
              assetList.add(item.getFieldName());
              mp =  ingestService.addAttachment(item.openStream(), item.getName(),
                      new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
            } else if (item.getFieldName().toLowerCase().matches(catalogRegex)) {
              // Cannot get flavor at this point, so saving with temporary flavor
              assetList.add(item.getFieldName());
              mp =  ingestService.addCatalog(item.openStream(), item.getName(),
                      new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
            } else if (item.getFieldName().toLowerCase().matches(trackRegex)) {
              // Cannot get flavor at this point, so saving with temporary flavor
              assetList.add(item.getFieldName());
              mp = ingestService.addTrack(item.openStream(), item.getName(),
                      new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
            } else {
              logger.warn("Unknown field name found {}", item.getFieldName());
            }
          }
        }
        // MH-12085 update the flavors of any newly added assets.
        try {
          JSONArray assetMetadata = (JSONArray)((JSONObject) metadataJson.get("assets")).get("options");
          if (assetMetadata != null) {
            mp = updateMpAssetFlavor(assetList, mp, assetMetadata);
          }
        } catch (Exception e) {
          // Assuming a parse error versus a file error and logging the error type
          logger.warn("Unable to process asset metadata {}", metadataJson.get("assets"), e);
          throw new IllegalArgumentException("Unable to parse metadata", e);
        }

      } else {
        throw new IllegalArgumentException("No multipart content");
      }

      // MH-10834 If there is only an audio track, change the flavor from presenter-audio/source to presenter/source.
      if (mp.getTracks().length == 1
              && mp.getTracks()[0].getFlavor().equals(new MediaPackageElementFlavor("presenter-audio", "source"))) {
        Track audioTrack = mp.getTracks()[0];
        mp.remove(audioTrack);
        audioTrack.setFlavor(MediaPackageElements.PRESENTER_SOURCE);
        mp.add(audioTrack);
      }

      return createEvent(metadataJson, mp);
    } catch (FileUploadException | UnauthorizedException | ParseException | IngestException | SchedulerException
        | MediaPackageException | IOException | NotFoundException e) {
      logger.error("Unable to create event:", e);
      throw new IndexServiceException("Unable to create event", e);
    }
  }

  @Override
  public String updateEventAssets(MediaPackage mp, HttpServletRequest request)
          throws IndexServiceException, UnsupportedAssetException {
    JSONObject metadataJson = null;
    // regex for form field name matching an attachment or a catalog
    // The first sub items identifies if the file is an attachment or catalog
    // The second is the item flavor
    // Example form field names:  "catalog/captions/timedtext" and "attachment/captions/vtt"
    // The prefix of field name for attachment and catalog
    // The metadata is expected to contain a workflow definition id and
    // asset metadata mapped to the asset field id.
    List<String> assetList = new LinkedList<String>();
    // 1. save assets with temporary flavors
    try {
      if (!ServletFileUpload.isMultipartContent(request)) {
        throw new IllegalArgumentException("No multipart content");
      }
      for (FileItemIterator iter = new ServletFileUpload().getItemIterator(request); iter.hasNext();) {
        FileItemStream item = iter.next();
        String fieldName = item.getFieldName();
        if (item.isFormField()) {
          if ("metadata".equals(fieldName)) {
            String metadata = Streams.asString(item.openStream());
            try {
              metadataJson = (JSONObject) parser.parse(metadata);
            } catch (Exception e) {
              logger.warn("Unable to parse metadata {}", metadata);
              throw new IllegalArgumentException("Unable to parse metadata");
            }
          }
        } else {
          // AngularJS file upload lib appends ".0" to field name, so we cut that off
          fieldName = fieldName.substring(0, fieldName.lastIndexOf("."));
          final MediaType mediaType = MediaType.parse(item.getContentType());
          final boolean accepted = RequestUtils.typeIsAccepted(item.getName(), fieldName, mediaType,
                  listProvidersService);
          if (!accepted) {
            throw new UnsupportedAssetException("Provided file format " + mediaType.toString() + " not allowed.");
          }
          if (item.getFieldName().toLowerCase().matches(attachmentRegex)) {
            assetList.add(item.getFieldName());
            // Add attachment with field name as temporary flavor
            mp =  ingestService.addAttachment(item.openStream(), item.getName(),
                    new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
          } else if (item.getFieldName().toLowerCase().matches(catalogRegex)) {
            assetList.add(item.getFieldName());
            // Add catalog with field name as temporary flavor
            mp = ingestService.addCatalog(item.openStream(), item.getName(),
                new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
          } else if (item.getFieldName().toLowerCase().matches(trackRegex)) {
            // Cannot get flavor at this point, so saving with temporary flavor
            assetList.add(item.getFieldName());
            mp = ingestService.addTrack(item.openStream(), item.getName(),
                new MediaPackageElementFlavor(item.getFieldName(), "*"), mp);
          } else {
            logger.warn("Unknown field name found {}", item.getFieldName());
          }
        }
      }
      // 2. remove existing assets of the new flavor
      // and correct the temporary flavor to the new flavor.
      try {
        JSONArray assetMetadata = (JSONArray)((JSONObject) metadataJson.get("assets")).get("options");
        if (assetMetadata != null) {
          mp = updateMpAssetFlavor(assetList, mp, assetMetadata);
        } else {
          logger.warn("The asset option mapping parameter was not found");
          throw new IndexServiceException("The asset option mapping parameter was not found");
        }
      } catch (Exception e) {
        // Assuming a parse error versus a file error and logging the error type
        logger.warn("Unable to process asset metadata {}", metadataJson.get("assets"), e);
        throw new IllegalArgumentException("Unable to parse metadata", e);
      }

      return startAddAssetWorkflow(metadataJson, mp);
    } catch (MediaPackageException | FileUploadException | IOException | IngestException e) {
      logger.error("Unable to create event:", e);
      throw new IndexServiceException("Unable to create event", e);
    }
  }

  /**
   * Parses the processing information, including the workflowDefinitionId, from the metadataJson and starts the
   * workflow with the passed mediapackage.
   * Example of processing json:
   * ...., "processing": { "workflow": "full", "configuration": { "videoPreview": "false", "trimHold": "false",
   * "captionHold": "false", "archiveOp": "true", "publishEngage": "true", "publishHarvesting": "true" } }, ....
   *
   * @param metadataJson
   * @param mediaPackage
   * @return the created workflow instance id
   * @throws IndexServiceException
   */
  private String startAddAssetWorkflow(JSONObject metadataJson, MediaPackage mediaPackage)
          throws IndexServiceException {
    String wfId = null;
    String mpId = mediaPackage.getIdentifier().toString();

    JSONObject processing = (JSONObject) metadataJson.get("processing");
    if (processing == null) {
      throw new IllegalArgumentException("No processing field in metadata");
    }

    String workflowDefId = (String) processing.get("workflow");
    if (workflowDefId == null) {
      throw new IllegalArgumentException("No workflow definition field in processing metadata");
    }

    JSONObject configJson = (JSONObject) processing.get("configuration");

    try {
      // Start the new workflow on the snapshot
      // Workflow params are assumed to be String (not mixed with Number)
      Map<String, String> params = new HashMap<String, String>();
      if (configJson != null) {
        for (Object key: configJson.keySet()) {
          params.put((String)key, (String) configJson.get(key));
        }
      }

      WorkflowInstance workflowInstance = workflowService.start(
              workflowService.getWorkflowDefinitionById(workflowDefId), mediaPackage, params);
      logger.info("Asset update and publish workflow {} scheduled for mp {}", workflowInstance.getId(), mpId);
    } catch (AssetManagerException | WorkflowParsingException | UnauthorizedException e) {
      throw new IndexServiceException("Unable to start workflow " + workflowDefId + " on " + mpId);
    } catch (WorkflowDatabaseException e) {
      logger.warn("Unable to load workflow '{}' from workflow service:", wfId, e);
    } catch (NotFoundException e) {
      logger.warn("Workflow '{}' not found", wfId);
    }
    return wfId;
  }

  /**
   * Get the type of the source that is creating the event.
   *
   * @param source
   *          The source of the event e.g. upload, single scheduled, multi scheduled
   * @return The type of the source
   * @throws IllegalArgumentException
   *           Thrown if unable to get the source from the json object.
   */
  private SourceType getSourceType(JSONObject source) {
    SourceType type;
    try {
      type = SourceType.valueOf((String) source.get("type"));
    } catch (Exception e) {
      logger.error("Unknown source type '{}'", source.get("type"));
      throw new IllegalArgumentException("Unknown source type");
    }
    return type;
  }

  /**
   * Get the access control list from a JSON representation
   *
   * @param metadataJson
   *          The {@link JSONObject} that has the access json
   * @return An {@link AccessControlList}
   * @throws IllegalArgumentException
   *           Thrown if unable to parse the access control list
   */
  private AccessControlList getAccessControlList(JSONObject metadataJson) {
    AccessControlList acl = new AccessControlList();
    JSONObject accessJson = (JSONObject) metadataJson.get("access");
    if (accessJson != null) {
      try {
        acl = AccessControlParser.parseAcl(accessJson.toJSONString());
      } catch (Exception e) {
        throw new IllegalArgumentException("Unable to parse access control list: " + accessJson.toJSONString());
      }
    }
    return acl;
  }

  public String createEvent(JSONObject metadataJson, MediaPackage mp) throws ParseException, IOException,
          MediaPackageException, IngestException, NotFoundException, SchedulerException, UnauthorizedException {
    if (metadataJson == null) {
      throw new IllegalArgumentException("No metadata set");
    }

    JSONObject source = (JSONObject) metadataJson.get("source");
    if (source == null) {
      throw new IllegalArgumentException("No source field in metadata");
    }

    JSONObject processing = (JSONObject) metadataJson.get("processing");
    if (processing == null) {
      throw new IllegalArgumentException("No processing field in metadata");
    }

    JSONArray allEventMetadataJson = (JSONArray) metadataJson.get("metadata");
    if (allEventMetadataJson == null) {
      throw new IllegalArgumentException("No metadata field in metadata");
    }

    AccessControlList acl = getAccessControlList(metadataJson);

    MetadataList metadataList = getMetadataListWithAllEventCatalogUIAdapters();
    MetadataJson.fillListFromJson(metadataList, allEventMetadataJson);

    EventHttpServletRequest eventHttpServletRequest = new EventHttpServletRequest();
    eventHttpServletRequest.setAcl(acl);
    eventHttpServletRequest.setMetadataList(metadataList);
    eventHttpServletRequest.setMediaPackage(mp);
    eventHttpServletRequest.setProcessing(processing);
    eventHttpServletRequest.setSource(source);

    return createEvent(eventHttpServletRequest);
  }

  @Override
  public String createEvent(EventHttpServletRequest eventHttpServletRequest) throws ParseException, IOException,
          MediaPackageException, IngestException, NotFoundException, SchedulerException, UnauthorizedException {
    // Preconditions
    if (eventHttpServletRequest.getAcl().isEmpty()) {
      throw new IllegalArgumentException("No access control list available to create new event.");
    }
    if (eventHttpServletRequest.getMediaPackage().isEmpty()) {
      throw new IllegalArgumentException("No mediapackage available to create new event.");
    }
    if (eventHttpServletRequest.getMetadataList().isEmpty()) {
      throw new IllegalArgumentException("No metadata list available to create new event.");
    }
    if (eventHttpServletRequest.getProcessing().isEmpty()) {
      throw new IllegalArgumentException("No processing metadata available to create new event.");
    }
    if (eventHttpServletRequest.getSource().isEmpty()) {
      throw new IllegalArgumentException("No source field metadata available to create new event.");
    }

    // Get Workflow
    String workflowTemplate = (String) eventHttpServletRequest.getProcessing().get().get("workflow");
    if (workflowTemplate == null) {
      throw new IllegalArgumentException("No workflow template in metadata");
    }

    // Get Type of Source
    SourceType type = getSourceType(eventHttpServletRequest.getSource().get());

    DublinCoreMetadataCollection eventMetadata = eventHttpServletRequest.getMetadataList().get()
            .getMetadataByAdapter(getCommonEventCatalogUIAdapter());
    if (eventMetadata == null) {
      // No common event metadata catalog was submitted at all, e.g. an empty metadata list.
      // Fall back to the raw (empty) fields so that missing required fields (e.g. title) are rejected below
      // instead of silently creating an event without them.
      eventMetadata = getCommonEventCatalogUIAdapter().getRawFields();
    }
    DublinCoreMetadataUtil.validateRequiredFieldsPresent(eventMetadata);

    Date currentStartDate = null;
    Properties sourceMetadata = new Properties();
    JSONObject jsonMetadata = (JSONObject) eventHttpServletRequest.getSource().get().get("metadata");
    if (null != jsonMetadata) {
      sourceMetadata.putAll(jsonMetadata);
    }
    if (type.equals(SourceType.SCHEDULE_SINGLE) || type.equals(SourceType.SCHEDULE_MULTIPLE)) {
      try {
        MetadataField current = eventMetadata.getOutputFields().get("location");
        eventMetadata.updateStringField(current, sourceMetadata.getProperty("device"));
      } catch (Exception e) {
        logger.warn("Unable to parse device {}", sourceMetadata.getProperty("device"));
        throw new IllegalArgumentException("Unable to parse device");
      }
      if (StringUtils.isNotEmpty(sourceMetadata.getProperty("start"))) {
        currentStartDate = EncodingSchemeUtils.decodeDate(sourceMetadata.getProperty("start"));
      }
    }

    MetadataField startDate = eventMetadata.getOutputFields().get("startDate");
    if (startDate != null && startDate.isUpdated() && startDate.getValue() != null) {
      SimpleDateFormat sdf = MetadataField.getSimpleDateFormatter(startDate.getPattern());
      currentStartDate = sdf.parse((String) startDate.getValue());
    } else if (currentStartDate != null) {
      eventMetadata.removeField(startDate);
      MetadataField newStartDate = new MetadataField(startDate);
      newStartDate.setValue(EncodingSchemeUtils.encodeDate(currentStartDate, Precision.Fraction).getValue());
      eventMetadata.addField(newStartDate);
    }

    // This field is null when it is not used in the Admin UI event details metadata tab.
    // If used, set it to the the start Date or a new date.
    // Note, even though this field borrows the DublinCore.PROPERTY_CREATED key,
    // the startDate is used to update the DublinCore catalog PROPERTY_CREATED field,
    // event, and mediapackage start fields.
    MetadataField created = eventMetadata.getOutputFields().get(DublinCore.PROPERTY_CREATED.getLocalName());
    if (created != null && (!created.isUpdated() || created.getValue() == null)) {
      eventMetadata.removeField(created);
      MetadataField newCreated = new MetadataField(created);
      if (currentStartDate != null) {
        newCreated.setValue(EncodingSchemeUtils.encodeDate(currentStartDate, Precision.Second).getValue());
      } else {
        newCreated.setValue(EncodingSchemeUtils.encodeDate(new Date(), Precision.Second).getValue());
      }
      eventMetadata.addField(newCreated);
    }

    // Get presenter usernames for use as technical presenters
    Set<String> presenterUsernames = new HashSet<>();
    Optional<Set<String>> technicalPresenters = updatePresenters(eventMetadata);
    if (technicalPresenters.isPresent()) {
      presenterUsernames = technicalPresenters.get();
    }

    eventHttpServletRequest.getMetadataList().get().add(getCommonEventCatalogUIAdapter(), eventMetadata);
    updateMediaPackageMetadata(eventHttpServletRequest.getMediaPackage().get(),
            eventHttpServletRequest.getMetadataList().get());

    DublinCoreCatalog dc = getDublinCoreCatalog(eventHttpServletRequest);
    String captureAgentId = null;
    TimeZone tz = null;
    org.joda.time.DateTime start = null;
    org.joda.time.DateTime end = null;
    long duration = 0L;
    Properties caProperties = new Properties();
    RRule<ZonedDateTime> rRule = null;
    Agent agent = null;
    if (type.equals(SourceType.SCHEDULE_SINGLE) || type.equals(SourceType.SCHEDULE_MULTIPLE)) {
      try {
        captureAgentId = sourceMetadata.getProperty("device");
        agent = captureAgentStateService.getAgent(captureAgentId);
        caProperties.putAll(agent.getConfiguration());
      } catch (NotFoundException e) {
        logger.warn("Agent {} not registered", captureAgentId);
        throw new IllegalArgumentException("Agent " + captureAgentId + " not registered");
      }

      String durationString = sourceMetadata.getProperty("duration");
      if (StringUtils.isBlank(durationString)) {
        throw new IllegalArgumentException("No duration in source metadata");
      }

      // Create timezone based on CA's reported TZ.
      String agentTimeZone = agent.getConfiguration().getProperty(CaptureParameters.AGENT_TIMEZONE);
      if (StringUtils.isNotBlank(agentTimeZone)) {
        tz = TimeZone.getTimeZone(agentTimeZone);
        dc.set(DublinCores.OC_PROPERTY_AGENT_TIMEZONE, tz.getID());
      } else { // No timezone was present, assume the serve's local timezone.
        tz = TimeZone.getDefault();
        logger.debug("The field 'capture.device.timezone' has not been set in the agent configuration. The default "
            + "server timezone will be used.");
      }

      org.joda.time.DateTime now = new org.joda.time.DateTime(DateTimeZone.UTC);
      start = now.withMillis(DateTimeSupport.fromUTC(sourceMetadata.getProperty("start")));
      end = now.withMillis(DateTimeSupport.fromUTC(sourceMetadata.getProperty("end")));
      duration = Long.parseLong(durationString);
      DublinCoreValue period = EncodingSchemeUtils
              .encodePeriod(new DCMIPeriod(start.toDate(), start.plus(duration).toDate()), Precision.Second);
      dc.set(DublinCore.PROPERTY_TEMPORAL, period);

      // Extended API fields

      // Set the CA's capture inputs based on the user's input.
      String inputs = sourceMetadata.getProperty("inputs");
      if (inputs != null) {
        caProperties.put(CaptureParameters.CAPTURE_DEVICE_NAMES, inputs);
      }

      if (agent.getVersion().equals(AgentVersion.VERSION_2)) {
        // Get the scheduler's local and streaming flags.  Make hopefully sane assumptions if they're missing
        boolean localCapture = Boolean.parseBoolean(sourceMetadata.getProperty(
            CaptureParameters.CAPTURE_LOCAL_ENABLE, "false"));
        boolean localStartPaused = Boolean.parseBoolean(sourceMetadata.getProperty(
            CaptureParameters.CAPTURE_LOCAL_AUTOSTART, "false"));
        if (!agent.canCaptureLocal() && localCapture) {
          throw new IllegalArgumentException("Capture device does not support local capture");
        } else if (!agent.canStartLocalPaused() && localStartPaused) {
          throw new IllegalArgumentException("Capture device does not support paused local start capture");
        } else if (!localCapture && localStartPaused) {
          throw new IllegalArgumentException("Local capture specified to start paused, but local capture is disabled");
        }
        caProperties.put(CaptureParameters.CAPTURE_LOCAL_ENABLE, Boolean.toString(localCapture));
        if (localCapture) {
          // Only include this if local capture is enabled
          caProperties.put(CaptureParameters.CAPTURE_LOCAL_AUTOSTART, Boolean.toString(localStartPaused));
        }

        boolean streamCapture = Boolean.parseBoolean(sourceMetadata.getProperty(
            CaptureParameters.CAPTURE_STREAM_ENABLE, "false"));
        boolean streamStartPaused = Boolean.parseBoolean(sourceMetadata.getProperty(
            CaptureParameters.CAPTURE_STREAM_AUTOSTART, "false"));
        if (!agent.canStream() && streamCapture) {
          throw new IllegalArgumentException("Capture device does not support streaming");
        } else if (!agent.canStartStreamPaused() && streamStartPaused) {
          throw new IllegalArgumentException("Capture device does not support paused stream start capture");
        } else if (!streamCapture && streamStartPaused) {
          throw new IllegalArgumentException("Streaming capture specified to start paused, but streaming is disabled");
        }
        caProperties.put(CaptureParameters.CAPTURE_STREAM_ENABLE, Boolean.toString(streamCapture));
        if (streamCapture) {
          // Only include this if streaming is enabled
          caProperties.put(CaptureParameters.CAPTURE_STREAM_AUTOSTART, Boolean.toString(streamStartPaused));
        }

        // Reminder: defaults are required, so if there is a default we should consider what to do
        // and if there *isn't* a default, then the agent does not support this but must still handle it - we are just
        // free to omit it.  Future work will be adding overrides but that's not present in the code yet.
        if (caProperties.containsKey(CaptureParameters.CAPTURE_STREAM_CONFIGURATION_DEFAULT)) {
          String stream = sourceMetadata.getProperty(CaptureParameters.CAPTURE_STREAM_CONFIGURATION);
          if (null != stream) {
            if (stream.isBlank()) {
              throw new IllegalArgumentException("Stream configuration key is present but blank");
            // This key is returned by the core as a list of options, make sure we get only *one* back
            } else if (stream.contains(",")) {
              throw new IllegalArgumentException("Stream configuration key contains multiple values");
            }

            caProperties.put(CaptureParameters.CAPTURE_STREAM_CONFIGURATION, stream);
          } else {
            caProperties.put(CaptureParameters.CAPTURE_STREAM_CONFIGURATION,
                caProperties.getProperty(CaptureParameters.CAPTURE_STREAM_CONFIGURATION_DEFAULT));
          }
        }

        if (caProperties.containsKey(CaptureParameters.CAPTURE_PTZ_POSITIONS_DEFAULT)) {
          String position = sourceMetadata.getProperty(CaptureParameters.CAPTURE_PTZ_POSITIONS);
          if (null != position) {
            if (position.isBlank()) {
              throw new IllegalArgumentException("PTZ position key is present but blank");
              // This key is returned by the core as a list of options, make sure we get only *one* back
            } else if (position.contains(",")) {
              throw new IllegalArgumentException("PTZ position key contains multiple values");
            }

            caProperties.put(CaptureParameters.CAPTURE_PTZ_POSITIONS, position);
          } else {
            caProperties.put(CaptureParameters.CAPTURE_PTZ_POSITIONS,
                caProperties.getProperty(CaptureParameters.CAPTURE_PTZ_POSITIONS_DEFAULT));
          }
        }

        if (caProperties.containsKey(CaptureParameters.CAPTURE_CONTENT_CONFIG_DEFAULT)) {
          String content = sourceMetadata.getProperty(CaptureParameters.CAPTURE_CONTENT_CONFIG);
          if (null != content) {
            if (content.isBlank()) {
              throw new IllegalArgumentException("Content configuration key is present but blank");
            } else if (content.contains(",")) {
              throw new IllegalArgumentException("Content configuration key contains multiple values");
            }

            caProperties.put(CaptureParameters.CAPTURE_CONTENT_CONFIG, content);

            // If there is a content configuration specified, we override the user's input and select *all* inputs.
            // This is a fallback for cases where a 1.x agent gets subbed into for a 2.x agent.
            // This is obviously not optimal, but it's the least-bad option.
            caProperties.put(CaptureParameters.CAPTURE_DEVICE_NAMES, String.join(",", agent.getInputs()));
          } else {
            caProperties.put(CaptureParameters.CAPTURE_CONTENT_CONFIG,
                caProperties.getProperty(CaptureParameters.CAPTURE_CONTENT_CONFIG_DEFAULT));
          }
        }

        sourceMetadata.stringPropertyNames().stream()
            .filter(key -> key.startsWith(CaptureParameters.CAPTURE_EXTENSION_PREFIX))
            .forEach(key -> caProperties.put(key, sourceMetadata.getProperty(key)));
      }
    }

    if (type.equals(SourceType.SCHEDULE_MULTIPLE)) {
      rRule = new RRule<>(sourceMetadata.getProperty("rrule"));
    }

    Map<String, String> configuration = new HashMap<>();
    if (eventHttpServletRequest.getProcessing().get().get("configuration") != null) {
      configuration = new HashMap<>((JSONObject) eventHttpServletRequest.getProcessing().get().get("configuration"));

    }
    for (Entry<String, String> entry : configuration.entrySet()) {
      caProperties.put(WORKFLOW_CONFIG_PREFIX.concat(entry.getKey()), entry.getValue());
    }
    caProperties.put(CaptureParameters.INGEST_WORKFLOW_DEFINITION, workflowTemplate);

    eventHttpServletRequest.setMediaPackage(authorizationService.setAcl(eventHttpServletRequest.getMediaPackage().get(),
            AclScope.Episode, eventHttpServletRequest.getAcl().get()).getA());

    MediaPackage mediaPackage;
    switch (type) {
      case UPLOAD:
      case UPLOAD_LATER:
        eventHttpServletRequest
                .setMediaPackage(updateDublincCoreCatalog(eventHttpServletRequest.getMediaPackage().get(), dc));
        configuration.put("workflowDefinitionId", workflowTemplate);
        WorkflowInstance ingest = ingestService.ingest(eventHttpServletRequest.getMediaPackage().get(),
                workflowTemplate, configuration);
        return eventHttpServletRequest.getMediaPackage().get().getIdentifier().toString();
      case SCHEDULE_SINGLE:
        mediaPackage = updateDublincCoreCatalog(eventHttpServletRequest.getMediaPackage().get(), dc);
        eventHttpServletRequest.setMediaPackage(mediaPackage);
        try {
          schedulerService.addEvent(start.toDate(), start.plus(duration).toDate(), captureAgentId, presenterUsernames,
                  mediaPackage, configuration, (Map) caProperties, Optional.empty());
        } finally {
          for (MediaPackageElement mediaPackageElement : mediaPackage.getElements()) {
            try {
              workspace.delete(mediaPackage.getIdentifier().toString(), mediaPackageElement.getIdentifier());
            } catch (NotFoundException | IOException e) {
              logger.warn("Failed to delete media package element", e);
            }
          }
        }
        return mediaPackage.getIdentifier().toString();
      case SCHEDULE_MULTIPLE:
        final Map<String, Period<ZonedDateTime>> scheduled = schedulerService.addMultipleEvents(rRule,
            start.toDate(), end.toDate(), duration, tz, captureAgentId, presenterUsernames,
            eventHttpServletRequest.getMediaPackage().get(), configuration, (Map) caProperties, Optional.empty());
        return StringUtils.join(scheduled.keySet(), ",");
      default:
        throw new IllegalArgumentException("Unknown source type: " + type);
    }
  }

  /**
   * Get the {@link DublinCoreCatalog} from an {@link EventHttpServletRequest}.
   *
   * @param eventHttpServletRequest
   *          The request to extract the {@link DublinCoreCatalog} from.
   * @return The {@link DublinCoreCatalog}
   */
  private DublinCoreCatalog getDublinCoreCatalog(EventHttpServletRequest eventHttpServletRequest) {
    DublinCoreCatalog dc;
    Optional<DublinCoreCatalog> dcOpt = DublinCoreUtil.loadEpisodeDublinCore(workspace,
            eventHttpServletRequest.getMediaPackage().get());
    if (dcOpt.isPresent()) {
      dc = dcOpt.get();
      // make sure to bind the OC_PROPERTY namespace
      dc.addBindings(XmlNamespaceContext
              .mk(XmlNamespaceBinding.mk(DublinCores.OC_PROPERTY_NS_PREFIX, DublinCores.OC_PROPERTY_NS_URI)));
    } else {
      dc = DublinCores.mkOpencastEpisode().getCatalog();
    }
    return dc;
  }

  /**
   * Update the presenters field in the event {@link DublinCoreMetadataCollection} to have friendly names loaded by the
   * {@link UserDirectoryService} and return the usernames of the presenters.
   *
   * @param eventMetadata
   *          The {@link DublinCoreMetadataCollection} to update the presenters (creator field) with full names.
   * @return If the presenters (creator) field has been updated, the set of user names, if any, of the presenters. None
   *         if it wasn't updated.
   */
  private Optional<Set<String>> updatePresenters(DublinCoreMetadataCollection eventMetadata) {
    MetadataField presentersMetadataField = eventMetadata.getOutputFields()
            .get(DublinCore.PROPERTY_CREATOR.getLocalName());
    if (presentersMetadataField.isUpdated()) {
      Tuple<List<String>, Set<String>> updatedPresenters = getTechnicalPresenters(eventMetadata);
      Set<String> presenterUsernames = updatedPresenters.getB();
      eventMetadata.removeField(presentersMetadataField);
      MetadataField newPresentersMetadataField = new MetadataField(presentersMetadataField);
      newPresentersMetadataField.setValue(updatedPresenters.getA());
      eventMetadata.addField(newPresentersMetadataField);
      return Optional.of(presenterUsernames);
    } else {
      return Optional.empty();
    }
  }

  /**
   *
   * @param mp
   *          the mediapackage to update
   * @param dc
   *          the dublincore metadata to use to update the mediapackage
   * @return the updated mediapackage
   * @throws IOException
   *           Thrown if an IO error occurred adding the dc catalog file
   * @throws MediaPackageException
   *           Thrown if an error occurred updating the mediapackage
   * @throws IngestException
   *           Thrown if an error occurred attaching the catalog to the mediapackage
   */
  private MediaPackage updateDublincCoreCatalog(MediaPackage mp, DublinCoreCatalog dc)
          throws IOException, MediaPackageException, IngestException {
    try (InputStream inputStream = IOUtils.toInputStream(dc.toXmlString(), "UTF-8")) {
      // Update dublincore catalog
      Catalog[] catalogs = mp.getCatalogs(MediaPackageElements.EPISODE);
      if (catalogs.length > 0) {
        Catalog catalog = catalogs[0];
        URI uri = workspace.put(mp.getIdentifier().toString(), catalog.getIdentifier(), "dublincore.xml", inputStream);
        catalog.setURI(uri);
        // setting the URI to a new source so the checksum will most like be invalid
        catalog.setChecksum(null);
      } else {
        mp = ingestService.addCatalog(inputStream, "dublincore.xml", MediaPackageElements.EPISODE, mp);
      }
    }
    return mp;
  }

  /**
   * Update the flavor of newly added asset with the passed metadata
   *
   * @param assetList
   *          the list of assets to update
   * @param mp
   *          the mediapackage to update
   * @param assetMetadata
   *          a set of mapping metadata for the asset list
   * @return mediapackage updated with assets
   */
  @SuppressWarnings("unchecked")
  protected MediaPackage updateMpAssetFlavor(List<String> assetList, MediaPackage mp, JSONArray assetMetadata) {
    // Create JSONObject data map
    JSONObject assetDataMap = new JSONObject();
    for (int i = 0; i < assetMetadata.size(); i++) {
      try {
        assetDataMap.put(((JSONObject) assetMetadata.get(i)).get("id"), assetMetadata.get(i));
      } catch (Exception e) {
        throw new IllegalArgumentException("Unable to parse metadata", e);
      }
    }
    // Find the correct flavor for each asset.
    for (String assetOrig: assetList) {
      // expecting file assets to contain postfix "track_trackpart.0"
      String asset = assetOrig;
      String assetNumber = null;
      String[] assetNameParts = asset.split(Pattern.quote("."));
      if (assetNameParts.length > 1) {
        asset = assetNameParts[0];
        assetNumber = assetNameParts[1];
      }
      try {
        if ((assetMetadata != null) && (assetDataMap.get(asset) != null)) {
          String type = (String)((JSONObject) assetDataMap.get(asset)).get("type");
          String flavorType = (String)((JSONObject) assetDataMap.get(asset)).get("flavorType");
          String flavorSubType = (String)((JSONObject) assetDataMap.get(asset)).get("flavorSubType");
          String tags = (String)((JSONObject) assetDataMap.get(asset)).get("tags");
          String[] tagsArray = null;
          // Captions may have lang:LANG_CODE tag set.
          String langTag = null;
          if (tags != null) {
            tagsArray = tags.split(",");
            for (String tag : tagsArray) {
              if (Strings.CS.startsWith(StringUtils.trimToEmpty(tag), "lang:")) {
                langTag = StringUtils.trimToEmpty(tag);
                break;
              }
            }
          }
          // Use 'multiple' setting to allow multiple elements with same flavor or not.
          boolean overwriteExisting = !(Boolean) ((JSONObject) assetDataMap.get(asset)).getOrDefault("multiple", false);
          if (patternNumberedAsset.matcher(flavorSubType).matches() && (assetNumber != null)) {
            flavorSubType = assetNumber;
          }
          MediaPackageElementFlavor newElemflavor = new MediaPackageElementFlavor(flavorType, flavorSubType);
          if (patternAttachment.matcher(type).matches()) {
            if (overwriteExisting) {
              // remove existing attachments of the new flavor
              Attachment[] existing = mp.getAttachments(newElemflavor);
              for (int i = 0; i < existing.length; i++) {
                // if lang tag is set, we should only remove elements with the same lang tag
                if (null == langTag || existing[i].containsTag(langTag)) {
                  mp.remove(existing[i]);
                  logger.info("Overwriting existing asset {} {}", type, newElemflavor);
                }
              }
            }
            // correct the flavor of the new attachment
            Attachment[] elArray = mp.getAttachments(new MediaPackageElementFlavor(assetOrig, "*"));
            elArray[0].setFlavor(newElemflavor);
            if (tags != null && tagsArray.length > 0) {
              for (String tag : tagsArray) {
                elArray[0].addTag(tag);
              }
            }
            logger.info("Updated asset {} {}", type, newElemflavor);
          } else if (patternCatalog.matcher(type).matches()) {
            if (overwriteExisting) {
              // remove existing catalogs of the new flavor
              Catalog[] existing = mp.getCatalogs(newElemflavor);
              for (int i = 0; i < existing.length; i++) {
                // if lang tag is set, we should only remove elements with the same lang tag
                if (null == langTag || existing[i].containsTag(langTag)) {
                  mp.remove(existing[i]);
                  logger.info("Overwriting existing asset {} {}", type, newElemflavor);
                }
              }
            }
            Catalog[] catArray = mp.getCatalogs(new MediaPackageElementFlavor(assetOrig, "*"));
            if (catArray.length > 1) {
              throw new IllegalArgumentException("More than one " + asset + " found, only one expected.");
            }
            catArray[0].setFlavor(newElemflavor);
            if (tags != null && tagsArray.length > 0) {
              for (String tag : tagsArray) {
                catArray[0].addTag(tag);
              }
            }
            logger.info("Update asset {} {}", type, newElemflavor);
          } else if (patternTrack.matcher(type).matches()) {
            if (overwriteExisting) {
              // remove existing catalogs of the new flavor
              Track[] existing = mp.getTracks(newElemflavor);
              for (int i = 0; i < existing.length; i++) {
                // if lang tag is set, we should only remove elements with the same lang tag
                if (null == langTag || existing[i].containsTag(langTag)) {
                  mp.remove(existing[i]);
                  logger.info("Overwriting existing asset {} {}", type, newElemflavor);
                }
              }
            }
            Track[]  trackArray = mp.getTracks(new MediaPackageElementFlavor(assetOrig, "*"));
            if (trackArray.length > 1) {
              throw new IllegalArgumentException("More than one " + asset + " found, only one expected.");
            }
            trackArray[0].setFlavor(newElemflavor);
            if (tags != null && tagsArray.length > 0) {
              for (String tag : tagsArray) {
                trackArray[0].addTag(tag);
              }
            }
            logger.info("Update asset {} {}", type, newElemflavor);
          } else {
            logger.warn("Unknown asset type {} {} for field {}", type, newElemflavor, asset);
          }
        }
      } catch (Exception e) {
        // Assuming a parse error versus a file error and logging the error type
        throw new IllegalArgumentException("Unable to parse metadata: " + assetMetadata.toJSONString(), e);
      }
    }
    return mp;
  }

  @Override
  public MetadataList updateAllEventMetadata(
          final String id, final String metadataJSON, final OpenSearchIndex index)
          throws IllegalArgumentException, IndexServiceException, NotFoundException, SearchIndexException,
          UnauthorizedException {
    return updateEventMetadata(id, parseMetadataListFromJson(metadataJSON), index);
  }

  @Override
  public MetadataList updateMediaPackageMetadata(final MediaPackage mediaPackage, final String metadataJSON)
          throws IllegalArgumentException {
    final MetadataList metadataList = parseMetadataListFromJson(metadataJSON);
    updateMediaPackageMetadata(mediaPackage, metadataList);
    return metadataList;
  }

  private MetadataList parseMetadataListFromJson(final String metadataJSON) throws IllegalArgumentException {
    final MetadataList metadataList;
    try {
      metadataList = getMetadataListWithAllEventCatalogUIAdapters();
      MetadataJson.fillListFromJson(metadataList, (JSONArray) new JSONParser().parse(metadataJSON));
    } catch (final org.json.simple.parser.ParseException e) {
      throw new IllegalArgumentException("Not able to parse the event metadata " + metadataJSON, e);
    }
    return metadataList;
  }

  @Override
  public void removeCatalogByFlavor(Event event, MediaPackageElementFlavor flavor)
          throws IndexServiceException, NotFoundException, UnauthorizedException {
    MediaPackage mediaPackage = getEventMediapackage(event);
    Catalog[] catalogs = mediaPackage.getCatalogs(flavor);
    if (catalogs.length == 0) {
      throw new NotFoundException(String.format("Cannot find a catalog with flavor '%s' for event with id '%s'.",
              flavor.toString(), event.getIdentifier()));
    }
    for (Catalog catalog : catalogs) {
      mediaPackage.remove(catalog);
    }
    switch (getEventSource(event)) {
      case WORKFLOW:
        try {
          Optional<WorkflowInstance> workflowInstance = workflowService.
                  getRunningWorkflowInstanceByMediaPackage(event.getIdentifier(), Permissions.Action.WRITE.toString());
          if (workflowInstance.isEmpty()) {
            throw new IndexServiceException("No workflow instance found for event " + event.getIdentifier());
          }
          WorkflowInstance instance = workflowInstance.get();
          instance.setMediaPackage(mediaPackage);
          updateWorkflowInstance(instance);
        } catch (WorkflowException e) {
          throw new IndexServiceException("Unable to remove catalog with flavor '" + flavor
              + "' by updating workflow event " + event.getIdentifier(), e);
        }
        break;
      case ARCHIVE:
        assetManager.takeSnapshot(mediaPackage);
        break;
      case SCHEDULE:
        try {
          schedulerService.updateEvent(event.getIdentifier(), Optional.empty(), Optional.empty(), Optional.empty(),
              Optional.empty(), Optional.of(mediaPackage), Optional.empty(), Optional.empty());
        } catch (SchedulerException e) {
          throw new IndexServiceException("Unable to remove catalog with flavor " + flavor + " by updating scheduled "
              + "event " + event.getIdentifier(), e);
        }
        break;
      default:
        throw new IndexServiceException(
                String.format("Unable to handle event source type '%s'", getEventSource(event)));
    }
  }

  @Override
  public void removeCatalogByFlavor(Series series, MediaPackageElementFlavor flavor)
          throws NotFoundException, IndexServiceException {
    if (series == null) {
      throw new IllegalArgumentException("The series cannot be null.");
    }
    if (flavor == null) {
      throw new IllegalArgumentException("The flavor cannot be null.");
    }
    boolean found = false;
    try {
      found = seriesService.deleteSeriesElement(series.getIdentifier(), flavor.getType());
    } catch (SeriesException e) {
      throw new IndexServiceException(String.format("Unable to delete catalog from series '%s' with type '%s'",
              series.getIdentifier(), flavor.getType()), e);
    }

    if (!found) {
      throw new NotFoundException(String.format("Unable to find a catalog for series '%s' with flavor '%s'",
              series.getIdentifier(), flavor));
    }
  }

  @Override
  public MetadataList updateEventMetadata(String id, MetadataList metadataList, OpenSearchIndex index)
          throws IndexServiceException, SearchIndexException, NotFoundException, UnauthorizedException {
    Optional<Event> optEvent = getEvent(id, index);
    if (optEvent.isEmpty()) {
      throw new NotFoundException("Cannot find an event with id " + id);
    }

    Event event = optEvent.get();
    MediaPackage mediaPackage = getEventMediapackage(event);
    updateMediaPackageMetadata(mediaPackage, metadataList);
    switch (getEventSource(event)) {
      case WORKFLOW:
        try {
          Optional<WorkflowInstance> workflowInstance = workflowService.
                  getRunningWorkflowInstanceByMediaPackage(event.getIdentifier(), Permissions.Action.WRITE.toString());
          if (workflowInstance.isEmpty()) {
            throw new IndexServiceException("No workflow instance found for event " + event.getIdentifier());
          }
          WorkflowInstance instance = workflowInstance.get();
          instance.setMediaPackage(mediaPackage);
          updateWorkflowInstance(instance);
        } catch (WorkflowException e) {
          throw new IndexServiceException("Unable to update workflow event " + id + " with metadata "
              + RestUtils.getJsonStringSilent(MetadataJson.listToJson(metadataList, true, false)), e);
        }
        break;
      case ARCHIVE:
        assetManager.takeSnapshot(mediaPackage);
        break;
      case SCHEDULE:
        DublinCoreMetadataCollection eventCatalog = metadataList.getMetadataByAdapter(getCommonEventCatalogUIAdapter());
        Optional<Set<String>> presenters = eventCatalog == null ? Optional.empty() : updatePresenters(eventCatalog);
        try {
          schedulerService.updateEvent(id, Optional.empty(), Optional.empty(), Optional.empty(), presenters,
              Optional.of(mediaPackage), Optional.empty(), Optional.empty());
        } catch (SchedulerException e) {
          throw new IndexServiceException("Unable to update scheduled event " + id + " with metadata "
              + RestUtils.getJsonStringSilent(MetadataJson.listToJson(metadataList, true, false)), e);
        }
        break;
      default:
        logger.error("Unknown event source!");
    }
    return metadataList;
  }

  /**
   * Processes the combined usernames and free text entries of the presenters (creator) field into a list of presenters
   * using the full names of the users if available and adds the usernames to a set of technical presenters.
   *
   * @param eventMetadata
   *          The metadata list that has the presenter (creator) field to pull the list of presenters from.
   * @return A {@link Tuple} with a list of friendly presenter names and a set of user names if available for the
   *         presenters.
   */
  protected Tuple<List<String>, Set<String>> getTechnicalPresenters(DublinCoreMetadataCollection eventMetadata) {
    MetadataField presentersMetadataField = eventMetadata.getOutputFields()
            .get(DublinCore.PROPERTY_CREATOR.getLocalName());
    List<String> presenters = new ArrayList<>();
    Set<String> technicalPresenters = new HashSet<>();
    for (String presenter : MetadataUtils.getIterableStringMetadata(presentersMetadataField)) {
      User user = userDirectoryService.loadUser(presenter);
      if (user == null) {
        presenters.add(presenter);
      } else {
        String fullname = StringUtils.isNotBlank(user.getName()) ? user.getName() : user.getUsername();
        presenters.add(fullname);
        technicalPresenters.add(user.getUsername());
      }
    }
    return Tuple.tuple(presenters, technicalPresenters);
  }

  @Override
  public AccessControlList updateEventAcl(String id, AccessControlList acl, OpenSearchIndex index)
          throws IllegalArgumentException, IndexServiceException, SearchIndexException, NotFoundException,
          UnauthorizedException {
    Optional<Event> optEvent = getEvent(id, index);
    if (optEvent.isEmpty()) {
      throw new NotFoundException("Cannot find an event with id " + id);
    }

    Event event = optEvent.get();
    MediaPackage mediaPackage = getEventMediapackage(event);
    switch (getEventSource(event)) {
      case WORKFLOW:
        // Not updating the acl as the workflow might have already passed the point of distribution.
        throw new IllegalArgumentException("Unable to update the ACL of this event as it is currently processing.");
      case ARCHIVE:
        try {
          mediaPackage = authorizationService.setAcl(mediaPackage, AclScope.Episode, acl).getA();
        } catch (MediaPackageException e) {
          throw new IndexServiceException("Unable to update  acl", e);
        }
        assetManager.takeSnapshot(mediaPackage);
        return acl;
      case SCHEDULE:
        try {
          mediaPackage = authorizationService.setAcl(mediaPackage, AclScope.Episode, acl).getA();
          schedulerService.updateEvent(id, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
              Optional.of(mediaPackage), Optional.empty(), Optional.empty());
        } catch (SchedulerException | MediaPackageException e) {
          throw new IndexServiceException("Unable to update the acl for the scheduled event", e);
        }
        return acl;
      default:
        throw new IndexServiceException(
                String.format("Unable to update the ACL as '%s' is an unknown event source.", getEventSource(event)));
    }
  }

  private boolean hasSnapshots(String eventId) {
    return assetManager.snapshotExists(eventId);
  }

  @Override
  public Map<String, Map<String, String>> getEventWorkflowProperties(final List<String> eventIds) {
    return WorkflowPropertiesUtil.getLatestWorkflowPropertiesForEvents(assetManager, eventIds);
  }

  @Override
  public Optional<Event> getEvent(String id, OpenSearchIndex index) throws SearchIndexException {
    SearchResult<Event> result = index
            .getByQuery(new EventSearchQuery(securityService.getOrganization().getId(), securityService.getUser())
                    .withIdentifier(id));
    // If the results list if empty, we return already a response.
    if (result.getPageSize() == 0) {
      logger.debug("Didn't find event with id {}", id);
      return Optional.empty();
    }
    return Optional.of(result.getItems()[0].getSource());
  }

  @Override
  public EventRemovalResult removeEvent(Event event, String retractWorkflowId)
          throws UnauthorizedException, WorkflowDatabaseException, NotFoundException {
    assertCanDeleteEvent(event.getIdentifier());

    Set<Publication> filteredPublications = event.getPublications().stream()
        .filter(pub -> !pub.getChannel().equals(EventUtils.ENGAGE_LIVE_CHANNEL_ID))
        .collect(Collectors.toSet());

    if (!filteredPublications.isEmpty() && this.hasSnapshots(event.getIdentifier())) {
      retractAndRemoveEvent(event.getIdentifier(), retractWorkflowId);
      return EventRemovalResult.RETRACTING;
    } else {
      try {
        final boolean success = removeEventUnchecked(event.getIdentifier());
        return success ? EventRemovalResult.SUCCESS : EventRemovalResult.GENERAL_FAILURE;
      } catch (NotFoundException e) {
        return EventRemovalResult.NOT_FOUND;
      }
    }
  }

  private boolean isAdmin() {
    final User currentUser = securityService.getUser();

    // Global admin
    if (currentUser.hasRole(SecurityConstants.GLOBAL_ADMIN_ROLE)) {
      return true;
    }

    // Organization admin
    final Organization currentOrg = securityService.getOrganization();
    return currentUser.getOrganization().getId().equals(currentOrg.getId()) && currentUser.hasRole(
        currentOrg.getAdminRole());
  }

  /**
   * Ensure the current user is allowed to delete the given event.
   * <p>
   * The media package is resolved through the asset manager rather than through
   * {@link #getEventMediapackage(Event)} on purpose: every event has a snapshot (the scheduler takes one when an event
   * is scheduled, ingest takes one straight away), and unlike the index, publications or workflow state, that snapshot
   * is still available while an event is being retracted. This keeps the check working for the deferred deletion done
   * by {@link org.opencastproject.index.service.impl.util.RetractionListener}.
   *
   * @param id
   *          the media package identifier of the event to delete
   * @throws UnauthorizedException
   *           if the current user may not delete the event
   */
  private void assertCanDeleteEvent(String id) throws UnauthorizedException {

    if (isAdmin()) {
      return;
    }

    Optional<MediaPackage> mediaPackage = assetManager.getMediaPackage(id);
    if (mediaPackage.isPresent()) {
      if (!authorizationService.hasPermission(mediaPackage.get(), Permissions.Action.WRITE.toString())) {
        throw new UnauthorizedException(securityService.getUser(), Permissions.Action.WRITE.toString());
      }
    } else {
      // don't tell non-admin if they just don't have access or mp doesn't exist to prevent information leakage
      throw new UnauthorizedException(securityService.getUser(), Permissions.Action.WRITE.toString());
    }
  }

  private void retractAndRemoveEvent(String id, String retractWorkflowId)
          throws WorkflowDatabaseException, NotFoundException {
    final WorkflowDefinition wfd = workflowService.getWorkflowDefinitionById(retractWorkflowId);
    final Workflows workflows = new Workflows(assetManager, workflowService);
    final ConfiguredWorkflow workflow = workflow(wfd);
    final List<WorkflowInstance> result = workflows.applyWorkflowToLatestVersion(Collections.singleton(id), workflow);
    if (result.size() != 1) {
      throw new IllegalStateException("Couldn't start workflow to retract media package" + id);
    }
    this.retractions.put(
        result.get(0).getId(),
        new Retraction(securityService.getUser(), securityService.getOrganization())
    );
  }

  @Override
  public boolean removeEvent(String id) throws NotFoundException, UnauthorizedException {
    assertCanDeleteEvent(id);
    return removeEventUnchecked(id);
  }

  /**
   * Remove an event without checking whether the current user is allowed to do so. Callers are responsible for having
   * performed that check, see {@link #assertCanDeleteEvent(String)}.
   *
   * @param id
   *          the media package identifier of the event to delete
   * @return true if the event was removed from all services which still knew about it
   */
  private boolean removeEventUnchecked(String id) throws NotFoundException, UnauthorizedException {
    boolean unauthorizedWorkflow = false;
    boolean notFoundWorkflow = false;
    boolean removedWorkflow = false;
    try {
      List<WorkflowInstance> workflowInstances = workflowService.getWorkflowInstancesByMediaPackage(id);
      if (workflowInstances.isEmpty()) {
        notFoundWorkflow = true;
      } else {
        var toRemove = workflowInstances.size();
        for (WorkflowInstance instance : workflowInstances) {
          try {
            workflowService.stop(instance.getId());
            workflowService.remove(instance.getId());
            toRemove--;
          } catch (WorkflowDatabaseException e) {
            if (e.getCause() instanceof  NotFoundException) {
              // Someone already removed this. That's fine. Continue with the next workflow
              logger.warn("Workflow {} has already been removed", instance.getId());
            } else {
              throw e;
            }
          }
        }
        removedWorkflow = toRemove == 0;
        notFoundWorkflow = toRemove >= 1;
      }
    } catch (UnauthorizedException e) {
      unauthorizedWorkflow = true;
    } catch (WorkflowException e) {
      logger.error("Unable to remove the event '{}' because removing workflow failed:", id, e);
    }

    boolean unauthorizedScheduler = false;
    boolean notFoundScheduler = false;
    boolean removedScheduler = false;
    try {
      schedulerService.removeEvent(id);
      removedScheduler = true;
    } catch (NotFoundException e) {
      notFoundScheduler = true;
    } catch (UnauthorizedException e) {
      unauthorizedScheduler = true;
    } catch (SchedulerException e) {
      logger.error("Unable to remove the event '{}' from scheduler service:", id, e);
    }

    boolean unauthorizedArchive = false;
    boolean notFoundArchive = false;
    boolean removedArchive = false;
    try {
      List<Snapshot> snapshots = assetManager.getSnapshotsById(id);
      if (snapshots.size() > 0) {
        // deleteSnapshots() does not throw if the user is not allowed to delete. It just does not delete anything,
        // so the number of deleted snapshots is what tells us whether the deletion actually happened.
        removedArchive = assetManager.deleteSnapshots(id) > 0;
        unauthorizedArchive = !removedArchive;
      } else if (assetManager.snapshotExists(id, securityService.getOrganization().getId())) {
        // The event has snapshots, but none of them could be loaded (e.g. because the stored
        // media package can no longer be parsed). Deleting works by identifier and does not
        // need to load them. Reporting such an event as not found would remove it from the
        // index while leaving its snapshots and files in the archive.
        removedArchive = assetManager.deleteSnapshots(id) > 0;
        unauthorizedArchive = !removedArchive;
      } else {
        notFoundArchive = true;
      }
    } catch (AssetManagerException e) {
      if (e.getCause() instanceof UnauthorizedException) {
        unauthorizedArchive = true;
      } else if (e.getCause() instanceof NotFoundException) {
        notFoundArchive = true;
      } else {
        logger.error("Unable to remove the event '{}' from the archive:", id, e);
      }
    }

    if (unauthorizedScheduler || unauthorizedWorkflow || unauthorizedArchive) {
      throw new UnauthorizedException("Not authorized to remove event id " + id);
    }

    // if all three services either removed the event successfully or couldn't find it, make sure it's also removed
    // from the index
    if ((removedScheduler || notFoundScheduler) && (removedWorkflow || notFoundWorkflow)
            && (removedArchive || notFoundArchive)) {
      try {
        opensearchIndex.deleteEvent(id, securityService.getOrganization());
      } catch (SearchIndexException e) {
        logger.error("Removing event {} from the {} index failed", id, opensearchIndex.getIndexName(), e);
      }
    }

    try {
      eventCommentService.deleteComments(id);
    } catch (EventCommentException e) {
      logger.error("Unable to remove comments for event '{}':", id, e);
    }

    if (notFoundScheduler && notFoundWorkflow && notFoundArchive) {
      throw new NotFoundException("Event id " + id + " not found.");
    }

    return ((removedScheduler || notFoundScheduler) && (removedWorkflow || notFoundWorkflow)
            && (removedArchive || notFoundArchive));
  }

  private void updateWorkflowInstance(WorkflowInstance workflowInstance)
          throws WorkflowException, UnauthorizedException {
    // Only update the workflow if the instance is in a working state
    if (WorkflowInstance.WorkflowState.FAILED.equals(workflowInstance.getState())
            || WorkflowInstance.WorkflowState.FAILING.equals(workflowInstance.getState())
            || WorkflowInstance.WorkflowState.STOPPED.equals(workflowInstance.getState())
            || WorkflowInstance.WorkflowState.SUCCEEDED.equals(workflowInstance.getState())) {
      logger.info("Skip updating {} workflow mediapackage {} with updated comments catalog",
              workflowInstance.getState(), workflowInstance.getMediaPackage().getIdentifier().toString());
      return;
    }
    workflowService.update(workflowInstance);
  }

  @Override
  public MediaPackage getEventMediapackage(Event event) throws IndexServiceException {
    switch (getEventSource(event)) {
      case WORKFLOW:
        try {
          Optional<WorkflowInstance> currentWorkflowInstance = workflowService.
                  getRunningWorkflowInstanceByMediaPackage(event.getIdentifier(), Permissions.Action.READ.toString());
          if (currentWorkflowInstance.isEmpty()) {
            throw new IndexServiceException("No workflow instance found for event " + event.getIdentifier());
          }
          return currentWorkflowInstance.get().getMediaPackage();
        } catch (WorkflowDatabaseException e) {
          throw new IndexServiceException("Unable to get current workflow instance for event with id "
              + event.getIdentifier() + " from workflow service", e);
        } catch (UnauthorizedException e) {
          throw new IndexServiceException("Not authorized to read media package " + event.getIdentifier()
              + " from workflow", e);
        } catch (WorkflowException e) {
          throw new IndexServiceException("Unable to get event media package " + event.getIdentifier()
              + " from WorkflowService because", e);
        }
      case ARCHIVE:
        Optional<MediaPackage> mpOpt = assetManager.getMediaPackage(event.getIdentifier());
        if (mpOpt.isPresent()) {
          logger.debug("Found event in archive with id {}", event.getIdentifier());
          return mpOpt.get();
        }
        throw new IndexServiceException("No archived event found with id " + event.getIdentifier());
      case SCHEDULE:
        try {
          MediaPackage mediaPackage = schedulerService.getMediaPackage(event.getIdentifier());
          logger.debug("Found event in scheduler with id {}", event.getIdentifier());
          return mediaPackage;
        } catch (NotFoundException e) {
          throw new IndexServiceException("No scheduled event with id " + event.getIdentifier(), e);
        } catch (UnauthorizedException e) {
          throw new IndexServiceException("Unauthorized to get event " + event.getIdentifier() + " from scheduler", e);
        } catch (SchedulerException e) {
          throw new IndexServiceException("Unable to get event " + event.getIdentifier() + " from scheduler", e);
        }
      default:
        throw new IllegalStateException("Unknown event type!");
    }
  }

  /**
   * Determines in a very basic way what kind of source the event is
   *
   * @param event
   *          the event
   * @return the source type
   */
  @Override
  public Source getEventSource(Event event) {
    if (event.getWorkflowId() != null && isWorkflowActive(event.getWorkflowState())) {
      return Source.WORKFLOW;
    } else if (event.isScheduledEvent() && !event.hasRecordingStarted()) {
      return Source.SCHEDULE;
    } else if (event.getArchiveVersion() != null) {
      return Source.ARCHIVE;
    } else if (event.getWorkflowId() != null) {
      return Source.WORKFLOW;
    } else {
      return Source.SCHEDULE;
    }
  }

  private void updateMediaPackageMetadata(MediaPackage mp, MetadataList metadataList) {
    String oldSeriesId = mp.getSeries();
    for (EventCatalogUIAdapter catalogUIAdapter : getEventCatalogUIAdapters()) {
      final DublinCoreMetadataCollection metadata = metadataList.getMetadataByAdapter(catalogUIAdapter);
      if (metadata != null && metadata.isUpdated()) {
        catalogUIAdapter.storeFields(mp, metadata);
      }
    }

    // update series catalogs
    if (!Strings.CS.equals(oldSeriesId, mp.getSeries())) {
      List<String> seriesDcTags = new ArrayList<>();
      List<String> seriesAclTags = new ArrayList<>();
      Map<String, List<String>> seriesExtDcTags = new HashMap<>();
      if (StringUtils.isNotBlank(oldSeriesId)) {
        // remove series dublincore from the media package
        for (MediaPackageElement mpe : mp.getElementsByFlavor(MediaPackageElements.SERIES)) {
          mp.remove(mpe);
          seriesDcTags.addAll(Arrays.asList(mpe.getTags()));
        }
        if (mp.getSeries() != null || mp.getElementsByFlavor(MediaPackageElements.XACML_POLICY_EPISODE).length > 0) {
          // a new series was set or the series was unset and episode ACL exists
          // remove series ACL from the media package
          for (MediaPackageElement mpe : mp.getElementsByFlavor(MediaPackageElements.XACML_POLICY_SERIES)) {
            mp.remove(mpe);
            seriesAclTags.addAll(Arrays.asList(mpe.getTags()));
          }
        } else {
          // series was unset but episode don't have an episode ACL
          // in this case user may lose access to the episode if we delete the series ACL
          // but, we also shouldn't keep the series ACL because the series was unset
          // let's keep the series ACL as episode ACL and provide same access rights as before
          Tuple<AccessControlList, AclScope> activeAcl = authorizationService.getActiveAcl(mp);
          try {
            authorizationService.setAcl(mp, AclScope.Episode, activeAcl.getA());
            authorizationService.removeAcl(mp, AclScope.Series);
          } catch (MediaPackageException e) {
            throw new IllegalStateException("Unable to set episode ACL on media package", e);
          }
        }
        // remove series extended metadata from the media package
        try {
          Optional<Map<String, byte[]>> oldSeriesElementsOpt = seriesService.getSeriesElements(oldSeriesId);
          if (oldSeriesElementsOpt.isPresent()) {
            var oldSeriesElements = oldSeriesElementsOpt.get();
            for (String oldSeriesElementType : oldSeriesElements.keySet()) {
              for (MediaPackageElement mpe : mp
                      .getElementsByFlavor(MediaPackageElementFlavor.flavor(oldSeriesElementType, "series"))) {
                mp.remove(mpe);
                String elementType = mpe.getFlavor().getType();
                if (StringUtils.isNotBlank(elementType)) {
                  // remember the tags for this type of element
                  if (!seriesExtDcTags.containsKey(elementType)) {
                    // initialize the tags list on the first occurrence of this element type
                    seriesExtDcTags.put(elementType, new ArrayList<>());
                  }
                  for (String tag : mpe.getTags()) {
                    seriesExtDcTags.get(elementType).add(tag);
                  }
                }
              }
            }
          }
        } catch (SeriesException e) {
          logger.info("Unable to retrieve series element types from series service for the series {}", oldSeriesId, e);
        }
      }

      if (StringUtils.isNotBlank(mp.getSeries())) {
        // add updated series dublincore to the media package
        try {
          DublinCoreCatalog seriesDC = seriesService.getSeries(mp.getSeries());
          if (seriesDC != null) {
            mp.setSeriesTitle(seriesDC.getFirst(DublinCore.PROPERTY_TITLE));
            try (InputStream in = IOUtils.toInputStream(seriesDC.toXmlString(), "UTF-8")) {
              String elementId = UUID.randomUUID().toString();
              URI catalogUrl = workspace.put(mp.getIdentifier().toString(), elementId, "dublincore.xml", in);
              MediaPackageElement mpe = mp.add(catalogUrl, MediaPackageElement.Type.Catalog,
                  MediaPackageElements.SERIES);
              mpe.setIdentifier(elementId);
              mpe.setChecksum(Checksum.create(ChecksumType.DEFAULT_TYPE, workspace.read(catalogUrl)));
              if (StringUtils.isNotBlank(oldSeriesId)) {
                for (String tag : seriesDcTags) {
                  mpe.addTag(tag);
                }
              } else {
                // add archive tag to the element if the media package had no series set before
                mpe.addTag("archive");
              }
            } catch (IOException e) {
              throw new IllegalStateException("Unable to add the series dublincore to the media package "
                  + mp.getIdentifier(), e);
            }
          }
        } catch (SeriesException e) {
          throw new IllegalStateException("Unable to retrieve series dublincore catalog for the series "
              + mp.getSeries(), e);
        } catch (NotFoundException | UnauthorizedException e) {
          throw new IllegalArgumentException("Unable to retrieve series dublincore catalog for the series "
              + mp.getSeries(), e);
        }
        // add updated series ACL to the media package
        try {
          AccessControlList seriesAccessControl = seriesService.getSeriesAccessControl(mp.getSeries());
          if (seriesAccessControl != null) {
            mp = authorizationService.setAcl(mp, AclScope.Series, seriesAccessControl).getA();
            for (MediaPackageElement seriesAclMpe : mp.getElementsByFlavor(MediaPackageElements.XACML_POLICY_SERIES)) {
              if (StringUtils.isNotBlank(oldSeriesId)) {
                for (String tag : seriesAclTags) {
                  seriesAclMpe.addTag(tag);
                }
              } else {
                // add archive tag to the element if the media package had no series set before
                seriesAclMpe.addTag("archive");
              }
            }
          }
        } catch (SeriesException | MediaPackageException e) {
          throw new IllegalStateException("Unable to retrieve series ACL for series " + oldSeriesId, e);
        } catch (NotFoundException e) {
          logger.debug("There is no ACL set for the series {}", mp.getSeries());
        }
        // add updated series extended metadata to the media package
        try {
          Optional<Map<String, byte[]>> seriesElementsOpt = seriesService.getSeriesElements(mp.getSeries());
          if (seriesElementsOpt.isPresent()) {
            var seriesElements = seriesElementsOpt.get();
            for (String seriesElementType : seriesElements.keySet()) {
              try (InputStream in = new ByteArrayInputStream(seriesElements.get(seriesElementType))) {
                String elementId = UUID.randomUUID().toString();
                URI catalogUrl = workspace.put(mp.getIdentifier().toString(), elementId, "dublincore.xml", in);
                MediaPackageElement mpe = mp.add(catalogUrl, MediaPackageElement.Type.Catalog,
                        MediaPackageElementFlavor.flavor(seriesElementType, "series"));
                mpe.setIdentifier(elementId);
                mpe.setChecksum(Checksum.create(ChecksumType.DEFAULT_TYPE, workspace.read(catalogUrl)));
                if (StringUtils.isNotBlank(oldSeriesId)) {
                  if (seriesExtDcTags.containsKey(seriesElementType)) {
                    for (String tag : seriesExtDcTags.get(seriesElementType)) {
                      mpe.addTag(tag);
                    }
                  }
                } else {
                  // add archive tag to the element if the media package had no series set before
                  mpe.addTag("archive");
                }
              } catch (IOException e) {
                throw new IllegalStateException(String.format("Unable to serialize series element %s for the series %s",
                        seriesElementType, mp.getSeries()), e);
              } catch (NotFoundException e) {
                throw new IllegalArgumentException("Unable to retrieve series element dublincore catalog for the "
                    + "series " + mp.getSeries(), e);
              }
            }
          }
        } catch (SeriesException e) {
          throw new IllegalStateException("Unable to retrieve series elements for the series " + mp.getSeries(), e);
        }
      }
    }
  }

  @Override
  public String createSeries(MetadataList metadataList, Map<String, String> options, Optional<AccessControlList> optAcl,
          Optional<Long> optThemeId) throws IndexServiceException {
    DublinCoreCatalog dc = DublinCores.mkOpencastSeries().getCatalog();
    dc.set(PROPERTY_IDENTIFIER, UUID.randomUUID().toString());
    dc.set(DublinCore.PROPERTY_CREATED, EncodingSchemeUtils.encodeDate(new Date(), Precision.Second));
    for (Entry<String, String> entry : options.entrySet()) {
      dc.set(new EName(DublinCores.OC_PROPERTY_NS_URI, entry.getKey()), entry.getValue());
    }

    DublinCoreMetadataCollection seriesMetadata = metadataList.getMetadataByFlavor(
        MediaPackageElements.SERIES.toString());
    if (seriesMetadata == null) {
      // No series metadata catalog was submitted at all, e.g. an empty metadata list.
      // Validate against the raw (empty) fields anyway so that missing required fields (e.g. title) are rejected
      // instead of silently creating a series without them.
      seriesMetadata = getCommonSeriesCatalogUIAdapter().getRawFields();
    }
    DublinCoreMetadataUtil.validateRequiredFieldsPresent(seriesMetadata);
    DublinCoreMetadataUtil.updateDublincoreCatalog(dc, seriesMetadata);

    AccessControlList acl;
    if (optAcl.isPresent()) {
      acl = optAcl.get();
    } else {
      acl = new AccessControlList();
    }

    String seriesId;
    try {
      DublinCoreCatalog createdSeries = seriesService.updateSeries(dc);
      seriesId = createdSeries.getFirst(PROPERTY_IDENTIFIER);
      seriesService.updateAccessControl(seriesId, acl);
      if (optThemeId.isPresent()) {
        seriesService.updateSeriesProperty(seriesId, THEME_PROPERTY_NAME, Long.toString(optThemeId.get()));
      }
    } catch (Exception e) {
      logger.error("Unable to create new series:", e);
      throw new IndexServiceException("Unable to create new series");
    }

    updateSeriesMetadata(seriesId, metadataList);

    return seriesId;
  }

  @Override
  public String createSeries(JSONObject metadata)
          throws IllegalArgumentException, IndexServiceException, UnauthorizedException {

    JSONArray seriesMetadataJson = (JSONArray) metadata.get("metadata");
    if (seriesMetadataJson == null) {
      throw new IllegalArgumentException("No metadata field in metadata");
    }

    JSONObject options = (JSONObject) metadata.get("options");
    if (options == null) {
      throw new IllegalArgumentException("No options field in metadata");
    }

    Optional<Long> themeId = Optional.empty();
    Long theme = (Long) metadata.get("theme");
    if (theme != null) {
      themeId = Optional.of(theme);
    }

    Map<String, String> optionsMap;
    try {
      optionsMap = JSONUtils.toMap(new org.codehaus.jettison.json.JSONObject(options.toJSONString()));
    } catch (JSONException e) {
      throw new IllegalArgumentException("Unable to parse options to map", e);
    }

    DublinCoreCatalog dc = DublinCores.mkOpencastSeries().getCatalog();
    dc.set(PROPERTY_IDENTIFIER, UUID.randomUUID().toString());
    dc.set(DublinCore.PROPERTY_CREATED, EncodingSchemeUtils.encodeDate(new Date(), Precision.Second));
    for (Entry<String, String> entry : optionsMap.entrySet()) {
      dc.set(new EName(DublinCores.OC_PROPERTY_NS_URI, entry.getKey()), entry.getValue());
    }

    final MetadataList metadataList = getMetadataListWithAllSeriesCatalogUIAdapters();
    MetadataJson.fillListFromJson(metadataList, seriesMetadataJson);

    DublinCoreMetadataCollection seriesMetadata = metadataList.getMetadataByFlavor(
        MediaPackageElements.SERIES.toString());
    if (seriesMetadata != null) {
      DublinCoreMetadataUtil.validateRequiredFieldsPresent(seriesMetadata);
      DublinCoreMetadataUtil.updateDublincoreCatalog(dc, seriesMetadata);
    }

    AccessControlList acl = getAccessControlList(metadata);

    String seriesId;
    try {
      DublinCoreCatalog createdSeries = seriesService.updateSeries(dc);
      seriesId = createdSeries.getFirst(PROPERTY_IDENTIFIER);
      seriesService.updateAccessControl(seriesId, acl);
      if (themeId.isPresent()) {
        seriesService.updateSeriesProperty(seriesId, THEME_PROPERTY_NAME, Long.toString(themeId.get()));
      }
    } catch (Exception e) {
      throw new IndexServiceException("Unable to create new series", e);
    }

    updateSeriesMetadata(seriesId, metadataList);

    return seriesId;
  }

  @Override
  public void removeSeries(String id) throws NotFoundException, SeriesException, UnauthorizedException {
    seriesService.deleteSeries(id);
  }

  @Override
  public MetadataList updateAllSeriesMetadata(String id, String metadataJSON, OpenSearchIndex index)
          throws IllegalArgumentException, IndexServiceException, NotFoundException {
    MetadataList metadataList = getMetadataListWithAllSeriesCatalogUIAdapters();
    return updateSeriesMetadata(id, metadataJSON, index, metadataList);
  }

  @Override
  public MetadataList updateAllSeriesMetadata(String id, MetadataList metadataList, OpenSearchIndex index)
          throws IndexServiceException, NotFoundException {
    checkSeriesExists(id, index);
    updateSeriesMetadata(id, metadataList);
    return metadataList;
  }

  @Override
  public void updateCommentCatalog(final Event event, final List<EventComment> comments) throws Exception {
    final SecurityContext securityContext = new SecurityContext(securityService, securityService.getOrganization(),
            securityService.getUser());
    executorService.execute(() -> securityContext.runInContext(() -> {
      try {
        MediaPackage mediaPackage = getEventMediapackage(event);
        updateMediaPackageCommentCatalog(mediaPackage, comments);
        switch (getEventSource(event)) {
          case WORKFLOW:
            logger.info("Update workflow media pacakge {} with updated comments catalog.", event.getIdentifier());
            Optional<WorkflowInstance> workflowInstance = workflowService.getRunningWorkflowInstanceByMediaPackage(
                event.getIdentifier(), Permissions.Action.WRITE.toString());
            if (workflowInstance.isEmpty()) {
              throw new IndexServiceException("No workflow instance found for event " + event.getIdentifier());
            }
            WorkflowInstance instance = workflowInstance.get();
            instance.setMediaPackage(mediaPackage);
            updateWorkflowInstance(instance);
            break;
          case ARCHIVE:
            logger.info("Update archive mediapacakge {} with updated comments catalog.", event.getIdentifier());
            assetManager.takeSnapshot(mediaPackage);
            break;
          case SCHEDULE:
            logger.info("Update scheduled mediapacakge {} with updated comments catalog.", event.getIdentifier());
            schedulerService.updateEvent(event.getIdentifier(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(mediaPackage), Optional.empty(), Optional.empty());
            break;
          default:
            logger.error("Unknown event source {}!", event.getSource());
        }
      } catch (Exception e) {
        logger.error("Unable to update event {} comment catalog", event.getIdentifier(), e);
      }
    }));
  }

  private void updateMediaPackageCommentCatalog(MediaPackage mediaPackage, List<EventComment> comments)
          throws EventCommentException, IOException {
    // Get the comments catalog
    Catalog[] commentCatalogs = mediaPackage.getCatalogs(MediaPackageElements.COMMENTS);
    Catalog c = null;
    if (commentCatalogs.length == 1) {
      c = commentCatalogs[0];
    }

    if (comments.size() > 0) {
      // If no comments catalog found, create a new one
      if (c == null) {
        c = (Catalog) MediaPackageElementBuilderFactory.newInstance().newElementBuilder().newElement(Type.Catalog,
                MediaPackageElements.COMMENTS);
        c.generateIdentifier();
        mediaPackage.add(c);
      }

      // Update comments catalog
      InputStream in = null;
      try {
        String commentCatalog = EventCommentParser.getAsXml(comments);
        in = IOUtils.toInputStream(commentCatalog, "UTF-8");
        URI uri = workspace.put(mediaPackage.getIdentifier().toString(), c.getIdentifier(), "comments.xml", in);
        c.setURI(uri);
        // setting the URI to a new source so the checksum will most like be invalid
        c.setChecksum(null);
      } finally {
        IOUtils.closeQuietly(in);
      }
    } else {
      // Remove comments catalog
      if (c != null) {
        mediaPackage.remove(c);
        try {
          workspace.delete(c.getURI());
        } catch (NotFoundException e) {
          logger.warn("Comments catalog {} not found to delete!", c.getURI());
        }
      }
    }
  }

  /**
   * Checks to see if a given series exists.
   *
   * @param seriesID
   *          The id of the series.
   * @param index
   *          The index to check for the particular series.
   * @throws NotFoundException
   *           Thrown if unable to find the series.
   * @throws IndexServiceException
   *           Thrown if unable to access the index to get the series.
   */
  private void checkSeriesExists(String seriesID, OpenSearchIndex index)
          throws NotFoundException, IndexServiceException {
    try {
      Optional<Series> optSeries = index.getSeries(seriesID, securityService.getOrganization(),
          securityService.getUser());
      if (optSeries.isEmpty()) {
        throw new NotFoundException("Cannot find a series with id " + seriesID);
      }
    } catch (SearchIndexException e) {
      throw new IndexServiceException("Unable to get a series with id: " + seriesID, e);
    }
  }

  private MetadataList updateSeriesMetadata(
          final String seriesID,
          final String metadataJSON,
          final OpenSearchIndex index,
          final MetadataList metadataList)
          throws IllegalArgumentException, IndexServiceException, NotFoundException {
    checkSeriesExists(seriesID, index);
    try {
      MetadataJson.fillListFromJson(metadataList, (JSONArray) new JSONParser().parse(metadataJSON));
    } catch (final org.json.simple.parser.ParseException e) {
      throw new IllegalArgumentException("Not able to parse the event metadata: " + metadataJSON, e);
    }

    updateSeriesMetadata(seriesID, metadataList);
    return metadataList;
  }

  /**
   * @return A {@link MetadataList} with all of the available CatalogUIAdapters empty
   *         {@link DublinCoreMetadataCollection} available
   */
  @Override
  public MetadataList getMetadataListWithAllSeriesCatalogUIAdapters() {
    MetadataList metadataList = new MetadataList();
    for (SeriesCatalogUIAdapter adapter : getSeriesCatalogUIAdapters()) {
      metadataList.add(adapter.getFlavor().toString(), adapter.getUITitle(), adapter.getRawFields());
    }
    return metadataList;
  }

  @Override
  public MetadataList getMetadataListWithAllEventCatalogUIAdapters() {
    MetadataList metadataList = new MetadataList();
    for (EventCatalogUIAdapter catalogUIAdapter : getEventCatalogUIAdapters()) {
      metadataList.add(catalogUIAdapter, catalogUIAdapter.getRawFields());
    }
    return metadataList;
  }

  /**
   * Checks the list of metadata for updated fields and stores/updates them in the respective metadata catalog.
   *
   * @param seriesId
   *          The series identifier
   * @param metadataList
   *          The metadata list
   */
  private void updateSeriesMetadata(String seriesId, MetadataList metadataList) {
    for (SeriesCatalogUIAdapter adapter : seriesCatalogUIAdapters) {
      final DublinCoreMetadataCollection metadata = metadataList.getMetadataByFlavor(adapter.getFlavor().toString());
      if (metadata != null && metadata.isUpdated()) {
        adapter.storeFields(seriesId, metadata);
      }
    }
  }

  public boolean isWorkflowActive(String workflowState) {
    return WorkflowState.INSTANTIATED.toString().equals(workflowState)
            || WorkflowState.RUNNING.toString().equals(workflowState)
            || WorkflowState.PAUSED.toString().equals(workflowState);
  }

}
