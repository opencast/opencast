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

package org.opencastproject.scheduler.impl;

import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.opencastproject.scheduler.impl.SchedulerUtil.calculateChecksum;
import static org.opencastproject.util.RequireUtil.notEmpty;
import static org.opencastproject.util.RequireUtil.notNull;
import static org.opencastproject.util.RequireUtil.requireTrue;

import org.opencastproject.assetmanager.api.Asset;
import org.opencastproject.assetmanager.api.AssetManager;
import org.opencastproject.assetmanager.api.Availability;
import org.opencastproject.assetmanager.api.Snapshot;
import org.opencastproject.liveschedule.api.LiveScheduleService;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElements;
import org.opencastproject.mediapackage.MediaPackageException;
import org.opencastproject.mediapackage.MediaPackageSupport;
import org.opencastproject.mediapackage.identifier.Id;
import org.opencastproject.mediapackage.identifier.IdImpl;
import org.opencastproject.metadata.dublincore.DCMIPeriod;
import org.opencastproject.metadata.dublincore.DublinCore;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCoreUtil;
import org.opencastproject.metadata.dublincore.DublinCoreValue;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.metadata.dublincore.EncodingSchemeUtils;
import org.opencastproject.metadata.dublincore.EventCatalogUIAdapter;
import org.opencastproject.metadata.dublincore.Precision;
import org.opencastproject.opensearch.api.SearchIndexException;
import org.opencastproject.opensearch.index.OpenSearchIndex;
import org.opencastproject.opensearch.index.objects.event.Event;
import org.opencastproject.opensearch.index.objects.event.EventIndexUtils;
import org.opencastproject.opensearch.index.rebuild.AbstractIndexProducer;
import org.opencastproject.opensearch.index.rebuild.IndexProducer;
import org.opencastproject.opensearch.index.rebuild.IndexRebuildException;
import org.opencastproject.opensearch.index.rebuild.IndexRebuildService;
import org.opencastproject.scheduler.api.Recording;
import org.opencastproject.scheduler.api.RecordingImpl;
import org.opencastproject.scheduler.api.RecordingState;
import org.opencastproject.scheduler.api.SchedulerConflictException;
import org.opencastproject.scheduler.api.SchedulerException;
import org.opencastproject.scheduler.api.SchedulerService;
import org.opencastproject.scheduler.api.TechnicalMetadata;
import org.opencastproject.scheduler.api.TechnicalMetadataImpl;
import org.opencastproject.scheduler.api.Util;
import org.opencastproject.scheduler.impl.persistence.ExtendedEventDto;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AccessControlParser;
import org.opencastproject.security.api.AccessControlUtil;
import org.opencastproject.security.api.AuthorizationService;
import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.Permissions;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.security.api.User;
import org.opencastproject.security.util.SecurityUtil;
import org.opencastproject.series.api.SeriesService;
import org.opencastproject.util.DateTimeSupport;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.OsgiUtil;
import org.opencastproject.util.XmlNamespaceBinding;
import org.opencastproject.util.XmlNamespaceContext;
import org.opencastproject.util.data.functions.Misc;
import org.opencastproject.workspace.api.Workspace;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import net.fortuna.ical4j.model.Period;
import net.fortuna.ical4j.model.property.RRule;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.osgi.service.cm.ConfigurationException;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.net.URI;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Implementation of {@link SchedulerService}.
 */
@Component(
    service = { SchedulerService.class, IndexProducer.class },
    property = {
        "service.description=Scheduler Service"
    }
)
public class SchedulerServiceImpl extends AbstractIndexProducer implements SchedulerService {

  /** The logger */
  private static final Logger logger = LoggerFactory.getLogger(SchedulerServiceImpl.class);

  /** The last modified cache configuration key */
  private static final String CFG_KEY_LAST_MODIFIED_CACHE_EXPIRE = "last_modified_cache_expire";

  /** The maintenance configuration key */
  private static final String CFG_KEY_MAINTENANCE = "maintenance";

  /** The default cache expire time in seconds */
  private static final int DEFAULT_CACHE_EXPIRE = 60;

  /** The Etag for an empty calendar */
  private static final String EMPTY_CALENDAR_ETAG = "mod0";

  private static final String SNAPSHOT_OWNER = SchedulerService.JOB_TYPE;

  private static final Gson gson = new Gson();
  /**
   * Deserializes properties stored in string columns of the extended event table
   * @param props Properties as retrieved from the DB
   * @return deserialized key-value pairs
   */
  private static Map<String,String> deserializeExtendedEventProperties(String props) {
    if (props == null || props.trim().isEmpty()) {
      return new HashMap<>();
    }
    Type type = new TypeToken<Map<String, String>>() { }.getType();
    return gson.fromJson(props, type);
  }

  /** The last modified cache */
  protected Cache<String, String> lastModifiedCache = CacheBuilder.newBuilder()
          .expireAfterWrite(DEFAULT_CACHE_EXPIRE, TimeUnit.SECONDS).build();

  /** Persistent storage for events */
  private SchedulerServiceDatabase persistence;

  /** The series service */
  private SeriesService seriesService;

  /** The security service used to run the security context with. */
  private SecurityService securityService;

  /** The asset manager */
  private AssetManager assetManager;

  /** The workspace */
  private Workspace workspace;

  /** The authorization service */
  private AuthorizationService authorizationService;

  /** The organization directory service */
  private OrganizationDirectoryService orgDirectoryService;

  /** The OpenSearch indices */
  private OpenSearchIndex index;

  /** The list of registered event catalog UI adapters */
  private List<EventCatalogUIAdapter> eventCatalogUIAdapters = new ArrayList<>();

  /** The live schedule service, keeping live publications of scheduled events up to date */
  private LiveScheduleService liveScheduleService;

  /** The system user name */
  private String systemUserName;

  private ComponentContext componentContext;

  /**
   * OSGi callback to set the live schedule service.
   *
   * @param liveScheduleService
   */
  @Reference
  public void setLiveScheduleService(LiveScheduleService liveScheduleService) {
    this.liveScheduleService = liveScheduleService;
  }

  /**
   * OSGi callback to set Persistence Service.
   *
   * @param persistence
   */
  @Reference
  public void setPersistence(SchedulerServiceDatabase persistence) {
    this.persistence = persistence;
  }

  /**
   * OSGi callback for setting Series Service.
   *
   * @param seriesService
   */
  @Reference
  public void setSeriesService(SeriesService seriesService) {
    this.seriesService = seriesService;
  }

  /**
   * OSGi callback to set security service.
   *
   * @param securityService
   */
  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  /**
   * OSGi callback to set the asset manager.
   *
   * @param assetManager
   */
  @Reference
  public void setAssetManager(AssetManager assetManager) {
    this.assetManager = assetManager;
  }

  /**
   * OSGi callback to set the workspace.
   *
   * @param workspace
   */
  @Reference
  public void setWorkspace(Workspace workspace) {
    this.workspace = workspace;
  }

  /**
   * OSGi callback to set the authorization service.
   *
   * @param authorizationService
   */
  @Reference
  public void setAuthorizationService(AuthorizationService authorizationService) {
    this.authorizationService = authorizationService;
  }

  /**
   * OSGi callback to set the organization directory service.
   *
   * @param orgDirectoryService
   */
  @Reference
  public void setOrgDirectoryService(OrganizationDirectoryService orgDirectoryService) {
    this.orgDirectoryService = orgDirectoryService;
  }

  /**
   * OSgi callback to set the OpenSearch index.
   *
   * @param index
   *          the OpenSearch index.
   */
  @Reference
  public void setIndex(OpenSearchIndex index) {
    this.index = index;
  }

  /** OSGi callback to add {@link EventCatalogUIAdapter} instance. */
  @Reference(
      cardinality = ReferenceCardinality.MULTIPLE,
      policy = ReferencePolicy.DYNAMIC,
      policyOption = ReferencePolicyOption.GREEDY,
      unbind = "removeCatalogUIAdapter"
  )
  public void addCatalogUIAdapter(EventCatalogUIAdapter catalogUIAdapter) {
    eventCatalogUIAdapters.add(catalogUIAdapter);
  }

  /** OSGi callback to remove {@link EventCatalogUIAdapter} instance. */
  public void removeCatalogUIAdapter(EventCatalogUIAdapter catalogUIAdapter) {
    eventCatalogUIAdapters.remove(catalogUIAdapter);
  }

  /**
   * Activates Scheduler Service.
   *
   * @param cc
   *          ComponentContext
   * @throws Exception
   */
  @Activate
  public void activate(ComponentContext cc, Map<String, Object> properties) throws Exception {
    this.componentContext = cc;
    systemUserName = SecurityUtil.getSystemUserName(cc);
    logger.info("Activating Scheduler Service");
    updated(properties);
  }

  @Modified
  public void updated(Map<String, Object> properties) throws ConfigurationException {
    final Optional<Integer> cacheExpireDuration =
        OsgiUtil.getOptCfgAsInt(properties, CFG_KEY_LAST_MODIFIED_CACHE_EXPIRE);
    if (cacheExpireDuration.isPresent()) {
      lastModifiedCache = CacheBuilder.newBuilder().expireAfterWrite(cacheExpireDuration.get(), TimeUnit.SECONDS)
              .build();
      logger.info("Set last modified cache to {}", DateTimeSupport.humanReadableTime(cacheExpireDuration.get()));
    } else {
      logger.info("Set last modified cache to default {}", DateTimeSupport.humanReadableTime(DEFAULT_CACHE_EXPIRE));
    }
    final Optional<Boolean> maintenance = OsgiUtil.getOptCfgAsBoolean(properties, CFG_KEY_MAINTENANCE);
    if (maintenance.orElse(false)) {
      final String name = SchedulerServiceImpl.class.getName();
      logger.warn("Putting scheduler into maintenance mode. This only makes sense when migrating data. If this is not"
              + " intended, edit the config file '{}.cfg' accordingly and restart opencast.", name);
      componentContext.disableComponent(name);
    }
  }

  @Override
  public void addEvent(Date startDateTime, Date endDateTime, String captureAgentId, Set<String> userIds,
          MediaPackage mediaPackage, Map<String, String> wfProperties, Map<String, String> caMetadata,
          Optional<String> schedulingSource)
                  throws UnauthorizedException, SchedulerException {
    addEventInternal(startDateTime, endDateTime, captureAgentId, userIds, mediaPackage, wfProperties, caMetadata,
            schedulingSource);
  }

  private void addEventInternal(Date startDateTime, Date endDateTime, String captureAgentId, Set<String> userIds,
          MediaPackage mediaPackage, Map<String, String> wfProperties, Map<String, String> caMetadata,
          Optional<String> schedulingSource)
                  throws SchedulerException {
    notNull(startDateTime, "startDateTime");
    notNull(endDateTime, "endDateTime");
    notEmpty(captureAgentId, "captureAgentId");
    notNull(userIds, "userIds");
    notNull(mediaPackage, "mediaPackage");
    notNull(wfProperties, "wfProperties");
    notNull(caMetadata, "caMetadata");
    notNull(schedulingSource, "schedulingSource");
    if (endDateTime.before(startDateTime)) {
      throw new IllegalArgumentException("The end date is before the start date");
    }

    final String mediaPackageId = mediaPackage.getIdentifier().toString();

    try {
      Optional<MediaPackage> noMediaPackage = assetManager.getMediaPackage(mediaPackageId);
      if (noMediaPackage.isPresent()) {
        logger.warn("Mediapackage with id '{}' already exists!", mediaPackageId);
        throw new SchedulerConflictException("Mediapackage with id '" + mediaPackageId + "' already exists!");
      }

      Optional<String> seriesId = Optional.ofNullable(StringUtils.trimToNull(mediaPackage.getSeries()));

      List<MediaPackage> conflictingEvents = findConflictingEvents(captureAgentId, startDateTime, endDateTime);
      if (conflictingEvents.size() > 0) {
        logger.info("Unable to add event {}, conflicting events found: {}", mediaPackageId, conflictingEvents);
        throw new SchedulerConflictException(
                "Unable to add event, conflicting events found for event " + mediaPackageId);
      }

      // Load dublincore and acl for update
      Optional<DublinCoreCatalog> dublinCore = DublinCoreUtil.loadEpisodeDublinCore(workspace, mediaPackage);
      AccessControlList acl = authorizationService.getActiveAcl(mediaPackage).getA();

      // Get updated agent properties
      Map<String, String> finalCaProperties = getFinalAgentProperties(caMetadata, wfProperties, captureAgentId,
              seriesId, dublinCore);

      // Persist asset
      String checksum = calculateChecksum(workspace, getEventCatalogUIAdapterFlavors(), startDateTime, endDateTime,
                                          captureAgentId, userIds, mediaPackage, dublinCore, wfProperties,
                                          finalCaProperties, acl);
      persistEvent(mediaPackageId, checksum, Optional.of(startDateTime), Optional.of(endDateTime),
              Optional.of(captureAgentId), Optional.of(userIds), Optional.of(mediaPackage), Optional.of(wfProperties),
              Optional.of(finalCaProperties), schedulingSource);

      // Create live event
      if (isLive(wfProperties)) {
        createLiveEvent(mediaPackageId, dublinCore);
      }

      // Update OpenSearch index
      updateEventInIndex(mediaPackageId, Optional.of(acl), dublinCore, Optional.of(startDateTime),
          Optional.of(endDateTime), Optional.of(userIds), Optional.of(captureAgentId), Optional.of(finalCaProperties),
          Optional.empty());

      // Update last modified
      touchLastEntry(captureAgentId);
    } catch (SchedulerException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Failed to create event with id '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public Map<String, Period<ZonedDateTime>> addMultipleEvents(RRule<ZonedDateTime> rRule, Date start, Date end,
          Long duration, TimeZone tz, String captureAgentId, Set<String> userIds, MediaPackage templateMp,
          Map<String, String> wfProperties, Map<String, String> caMetadata, Optional<String> schedulingSource)
          throws UnauthorizedException, SchedulerConflictException, SchedulerException {
    // input Rrule is UTC. Needs to be adjusted to tz
    Util.adjustRrule(rRule, start, tz);
    List<Period<ZonedDateTime>> periods = Util.calculatePeriods(start, end, duration, rRule, tz);
    if (periods.isEmpty()) {
      return Collections.emptyMap();
    }
    return addMultipleEventInternal(periods, captureAgentId, userIds, templateMp, wfProperties, caMetadata,
            schedulingSource);
  }

  private Map<String, Period<ZonedDateTime>> addMultipleEventInternal(List<Period<ZonedDateTime>> periods,
          String captureAgentId, Set<String> userIds, MediaPackage templateMp, Map<String, String> wfProperties,
          Map<String, String> caMetadata, Optional<String> schedulingSource) throws SchedulerException {
    notNull(periods, "periods");
    requireTrue(periods.size() > 0, "periods");
    notEmpty(captureAgentId, "captureAgentId");
    notNull(userIds, "userIds");
    notNull(templateMp, "mediaPackages");
    notNull(wfProperties, "wfProperties");
    notNull(caMetadata, "caMetadata");
    notNull(schedulingSource, "schedulingSource");

    Map<String, Period<ZonedDateTime>> scheduledEvents = new ConcurrentHashMap<>();

    try {
      LinkedList<Id> ids = new LinkedList<>();
      //While we don't have a list of IDs equal to the number of periods
      while (ids.size() <= periods.size()) {
        //Create a list of IDs equal to the number of periods, along with a set of AM predicates
        while (ids.size() <= periods.size()) {
          Id id = new IdImpl(UUID.randomUUID().toString());
          ids.add(id);
        }
        //Select the list of ids which already exist.  Hint: this needs to be zero
        //Note: this must be a plain existence check, not a permission-filtered lookup like
        //getLatestSnapshots, since a colliding id the current user cannot read would otherwise go undetected
        boolean anyIdExists = ids.stream().anyMatch(id -> assetManager.snapshotExists(id.toString()));

        //If there is conflict, clear the list and start over
        if (anyIdExists) {
          ids.clear();
        }
      }

      Optional<String> seriesId = Optional.ofNullable(StringUtils.trimToNull(templateMp.getSeries()));

      List<MediaPackage> conflictingEvents = findConflictingEvents(periods, captureAgentId, TimeZone.getDefault());
      if (conflictingEvents.size() > 0) {
        logger.info("Unable to add events, conflicting events found: {}", conflictingEvents);
        throw new SchedulerConflictException("Unable to add event, conflicting events found");
      }

      final Organization org = securityService.getOrganization();
      final User user = securityService.getUser();
      periods.parallelStream().forEach(event -> SecurityUtil.runAs(securityService, org, user, () -> {
        final int currentCounter = periods.indexOf(event);
        MediaPackage mediaPackage = (MediaPackage) templateMp.clone();
        Date startDate = Date.from(event.getStart().toInstant());
        Date endDate = Date.from(event.getEnd().toInstant());
        Id id = ids.get(currentCounter);

        //Get, or make, the DC catalog
        DublinCoreCatalog dc;
        Optional<DublinCoreCatalog> dcOpt = DublinCoreUtil.loadEpisodeDublinCore(workspace, templateMp);
        if (dcOpt.isPresent()) {
          dc = dcOpt.get();
          dc = (DublinCoreCatalog) dc.clone();
          // make sure to bind the OC_PROPERTY namespace
          dc.addBindings(XmlNamespaceContext
                  .mk(XmlNamespaceBinding.mk(DublinCores.OC_PROPERTY_NS_PREFIX, DublinCores.OC_PROPERTY_NS_URI)));
        } else {
          dc = DublinCores.mkOpencastEpisode().getCatalog();
        }

        // Set the new media package identifier
        mediaPackage.setIdentifier(id);

        // Update dublincore title and temporal
        String newTitle = dc.getFirst(DublinCore.PROPERTY_TITLE)
            + String.format(" %0" + Integer.toString(periods.size()).length() + "d", currentCounter + 1);
        dc.set(DublinCore.PROPERTY_TITLE, newTitle);
        DublinCoreValue eventTime = EncodingSchemeUtils.encodePeriod(new DCMIPeriod(startDate, endDate),
                Precision.Second);
        dc.set(DublinCore.PROPERTY_TEMPORAL, eventTime);
        dc.set(DublinCore.PROPERTY_CREATED, EncodingSchemeUtils.encodeDate(startDate, Precision.Second));
        try {
          mediaPackage = updateDublincCoreCatalog(mediaPackage, dc);
        } catch (Exception e) {
          Misc.chuck(e);
        }
        mediaPackage.setTitle(newTitle);

        String mediaPackageId = mediaPackage.getIdentifier().toString();
        //Converting from iCal4j DateTime objects to plain Date objects to prevent AMQ issues below
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.setTime(Date.from(event.getStart().toInstant()));
        Date startDateTime = cal.getTime();
        cal.setTime(Date.from(event.getEnd().toInstant()));
        Date endDateTime = cal.getTime();
        // Load dublincore and acl for update
        Optional<DublinCoreCatalog> dublinCore = DublinCoreUtil.loadEpisodeDublinCore(workspace, mediaPackage);
        AccessControlList acl = authorizationService.getActiveAcl(mediaPackage).getA();

        // Get updated agent properties
        Map<String, String> finalCaProperties = getFinalAgentProperties(caMetadata, wfProperties, captureAgentId,
                seriesId, dublinCore);

        // Persist asset
        String checksum = calculateChecksum(workspace, getEventCatalogUIAdapterFlavors(), startDateTime, endDateTime,
                captureAgentId, userIds, mediaPackage, dublinCore, wfProperties, finalCaProperties, acl);
        try {
          persistEvent(mediaPackageId, checksum, Optional.of(startDateTime), Optional.of(endDateTime),
                Optional.of(captureAgentId), Optional.of(userIds), Optional.of(mediaPackage), Optional.of(wfProperties),
                Optional.of(finalCaProperties), schedulingSource);
        } catch (Exception e) {
          Misc.chuck(e);
        }

        // Create live event
        if (isLive(wfProperties)) {
          createLiveEvent(mediaPackageId, dublinCore);
        }

        // Update OpenSearch index
        updateEventInIndex(mediaPackageId, Optional.of(acl), dublinCore, Optional.of(startDateTime),
                Optional.of(endDateTime), Optional.of(userIds), Optional.of(captureAgentId),
                Optional.of(finalCaProperties), Optional.empty());

        scheduledEvents.put(mediaPackageId, event);
        for (MediaPackageElement mediaPackageElement : mediaPackage.getElements()) {
          try {
            workspace.delete(mediaPackage.getIdentifier().toString(), mediaPackageElement.getIdentifier());
          } catch (NotFoundException | IOException e) {
            logger.warn("Failed to delete media package element", e);
          }
        }
      }));
      return scheduledEvents;
    } catch (SchedulerException e) {
      throw e;
    } catch (Exception e) {
      throw new SchedulerException(e);
    } finally {
      // Update last modified
      if (!scheduledEvents.isEmpty()) {
        touchLastEntry(captureAgentId);
      }
    }
  }

  @Override
  public void updateEvent(final String mpId, Optional<Date> startDateTime, Optional<Date> endDateTime,
          Optional<String> captureAgentId, Optional<Set<String>> userIds, Optional<MediaPackage> mediaPackage,
          Optional<Map<String, String>> wfProperties, Optional<Map<String, String>> caMetadata)
                  throws NotFoundException, UnauthorizedException, SchedulerException {
    updateEventInternal(mpId, startDateTime, endDateTime, captureAgentId, userIds, mediaPackage,
            wfProperties, caMetadata, false);
  }

  @Override
  public void updateEvent(final String mpId, Optional<Date> startDateTime, Optional<Date> endDateTime,
          Optional<String> captureAgentId, Optional<Set<String>> userIds, Optional<MediaPackage> mediaPackage,
          Optional<Map<String, String>> wfProperties, Optional<Map<String, String>> caMetadata, boolean allowConflict)
                throws NotFoundException, UnauthorizedException, SchedulerException {
    updateEventInternal(mpId, startDateTime, endDateTime, captureAgentId, userIds, mediaPackage,
            wfProperties, caMetadata, allowConflict);
  }

  private void updateEventInternal(final String mpId, Optional<Date> startDateTime,
          Optional<Date> endDateTime, Optional<String> captureAgentId, Optional<Set<String>> userIds,
          Optional<MediaPackage> mediaPackageOpt, Optional<Map<String, String>> wfProperties,
          Optional<Map<String, String>> caMetadata, boolean allowConflict)
                throws NotFoundException, SchedulerException {
    notEmpty(mpId, "mpId");
    notNull(startDateTime, "startDateTime");
    notNull(endDateTime, "endDateTime");
    notNull(captureAgentId, "captureAgentId");
    notNull(userIds, "userIds");
    notNull(mediaPackageOpt, "mediaPackageOpt");
    notNull(wfProperties, "wfProperties");
    notNull(caMetadata, "caMetadata");

    try {
      Optional<Snapshot> optSnapshot = assetManager.getLatestSnapshot(mpId);
      Optional<ExtendedEventDto> optExtEvent = persistence.getEvent(mpId);
      if (optSnapshot.isEmpty() || optExtEvent.isEmpty()) {
        throw new NotFoundException("No event found while updating event " + mpId);
      }

      Snapshot snapshot = optSnapshot.get();
      MediaPackage archivedMediaPackage = snapshot.getMediaPackage();

      Optional<DublinCoreCatalog> archivedDublinCoreOpt = loadEpisodeDublinCoreFromAsset(snapshot);
      if (archivedDublinCoreOpt.isEmpty()) {
        throw new NotFoundException("No dublincore found while updating event " + mpId);
      }
      DublinCoreCatalog archivedDublinCore = archivedDublinCoreOpt.get();
      AccessControlList archivedAcl = authorizationService.getActiveAcl(archivedMediaPackage).getA();

      final ExtendedEventDto extendedEventDto = optExtEvent.get();
      Date start = extendedEventDto.getStartDate();
      Date end = extendedEventDto.getEndDate();

      if ((startDateTime.isPresent() || endDateTime.isPresent())
          && endDateTime.orElse(end).before(startDateTime.orElse(start))) {
        throw new SchedulerException("The end date is before the start date");
      }

      String agentId = extendedEventDto.getCaptureAgentId();
      Optional<String> seriesId = Optional.ofNullable(archivedMediaPackage.getSeries());

      // Check for conflicting events
      // Check scheduling conflicts in case a property relevant for conflicts has changed
      if ((captureAgentId.isPresent() || startDateTime.isPresent() || endDateTime.isPresent())
            && (!allowConflict || !isAdmin())) {
        List<MediaPackage> conflictingEvents = findConflictingEvents(
            captureAgentId.orElse(agentId),
            startDateTime.orElse(start),
            endDateTime.orElse(end)
        ).stream()
            .filter(mp -> !mpId.equals(mp.getIdentifier().toString()))
            .collect(Collectors.toList());
        if (conflictingEvents.size() > 0) {
          logger.info("Unable to update event {}, conflicting events found: {}", mpId, conflictingEvents);
          throw new SchedulerConflictException("Unable to update event, conflicting events found for event " + mpId);
        }
      }

      Set<String> presenters = getPresenters(Optional.ofNullable(extendedEventDto.getPresenters()).orElse(""));
      Map<String, String> wfProps = deserializeExtendedEventProperties(extendedEventDto.getWorkflowProperties());
      Map<String, String> caProperties = deserializeExtendedEventProperties(
              extendedEventDto.getCaptureAgentProperties());

      boolean propertiesChanged = false;
      boolean dublinCoreChanged = false;

      // Get workflow properties
      if (wfProperties.isPresent()) {
        propertiesChanged = true;
        wfProps = wfProperties.get();
      }

      // Get capture agent properties
      if (caMetadata.isPresent()) {
        propertiesChanged = true;
        caProperties = caMetadata.get();
      }

      if (captureAgentId.isPresent()) {
        propertiesChanged = true;
      }

      Optional<AccessControlList> changedAclOpt = Optional.empty();
      Optional<DublinCoreCatalog> changedDublinCoreOpt = Optional.empty();
      if (mediaPackageOpt.isPresent()) {
        MediaPackage mediaPackage = mediaPackageOpt.get();
        // Check for series change
        if (!Objects.equals(archivedMediaPackage.getSeries(), mediaPackage.getSeries())) {
          propertiesChanged = true;
          seriesId = Optional.ofNullable(mediaPackage.getSeries());
        }

        // Check for ACL change
        AccessControlList acl = authorizationService.getActiveAcl(mediaPackage).getA();
        if (!AccessControlUtil.equals(acl, archivedAcl)) {
          changedAclOpt = Optional.of(acl);
        }

        // Check for dublin core change
        Optional<DublinCoreCatalog> dublinCoreOpt = DublinCoreUtil.loadEpisodeDublinCore(workspace,
                mediaPackage);
        if (dublinCoreOpt.isPresent() && !DublinCoreUtil.equals(archivedDublinCore, dublinCoreOpt.get())) {
          dublinCoreChanged = true;
          propertiesChanged = true;
          changedDublinCoreOpt = dublinCoreOpt;
        }
      }

      //update metadata for dublincore
      DublinCoreCatalog dublinCore = changedDublinCoreOpt.orElse(archivedDublinCore);
      DublinCoreCatalog dublinCoreCopy = (DublinCoreCatalog) dublinCore.clone();
      if (startDateTime.isPresent() && endDateTime.isPresent()) {
        DublinCoreValue eventTime = EncodingSchemeUtils.encodePeriod(
                new DCMIPeriod(startDateTime.get(), endDateTime.get()), Precision.Second);
        dublinCore.set(DublinCore.PROPERTY_TEMPORAL, eventTime);
      }
      if (captureAgentId.isPresent()) {
        dublinCore.set(DublinCore.PROPERTY_SPATIAL, captureAgentId.get());
      }
      if (!DublinCoreUtil.equals(dublinCore, dublinCoreCopy)) {
        dublinCoreChanged = true;
        changedDublinCoreOpt = Optional.of(dublinCore);
        mediaPackageOpt = Optional.of(updateDublincCoreCatalog(mediaPackageOpt.orElse(archivedMediaPackage),
                changedDublinCoreOpt.get()));
      }

      Optional<Map<String, String>> finalCaProperties = Optional.empty();
      if (propertiesChanged) {
        finalCaProperties = Optional.of(getFinalAgentProperties(caProperties, wfProps, captureAgentId.orElse(agentId),
                                                             seriesId, Optional.of(changedDublinCoreOpt.orElse(
                                                                     archivedDublinCore))));
      }

      String checksum = calculateChecksum(workspace, getEventCatalogUIAdapterFlavors(), startDateTime.orElse(start),
              endDateTime.orElse(end), captureAgentId.orElse(agentId), userIds.orElse(presenters),
              mediaPackageOpt.orElse(archivedMediaPackage),
              Optional.of(changedDublinCoreOpt.orElse(archivedDublinCore)), wfProperties.orElse(wfProps),
              finalCaProperties.orElse(caProperties), changedAclOpt.orElse(new AccessControlList()));

      String oldChecksum = extendedEventDto.getChecksum();
      if (checksum.equals(oldChecksum)) {
        logger.debug("Updated event {} has same checksum, ignore update", mpId);
        return;
      }

      // Update asset
      persistEvent(mpId, checksum, startDateTime, endDateTime, captureAgentId, userIds,
              mediaPackageOpt, wfProperties, finalCaProperties, Optional.empty());

      // Update live event
      updateLiveEvent(mpId, isLive(wfProps), wfProperties.isPresent(), dublinCore);

      // Update OpenSearch index
      updateEventInIndex(mpId, changedAclOpt, changedDublinCoreOpt, startDateTime, endDateTime, userIds,
              Optional.of(agentId), finalCaProperties, Optional.empty());

      // Update last modified
      if (propertiesChanged || dublinCoreChanged || startDateTime.isPresent() || endDateTime.isPresent()) {
        touchLastEntry(agentId);
        if (captureAgentId.isPresent()) {
          touchLastEntry(captureAgentId.get());
        }
      }
    } catch (NotFoundException | SchedulerException e) {
      throw e;
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  private boolean isAdmin() {
    final User currentUser = securityService.getUser();
    final Organization currentOrg = securityService.getOrganization();
    // Only accept an organization admin role if the user actually belongs to the current organization
    return SecurityUtil.isGlobalAdmin(currentUser)
        || currentUser.getOrganization().getId().equals(currentOrg.getId())
        && SecurityUtil.isOrganizationAdmin(currentUser, currentOrg);
  }

  /**
   * Ensure the current user is allowed to remove the given event, before anything is actually removed.
   *
   * @param mediaPackageId
   *          the media package identifier of the event to remove
   * @throws UnauthorizedException
   *           if the current user may not remove the event
   */
  private void assertCanRemoveEvent(String mediaPackageId) throws UnauthorizedException {

    if (isAdmin()) {
      return;
    }

    Optional<MediaPackage> mediaPackage = assetManager.getMediaPackage(mediaPackageId);
    if (mediaPackage.isPresent()) {
      if (!authorizationService.hasPermission(mediaPackage.get(), Permissions.Action.WRITE.toString())) {
        throw new UnauthorizedException(securityService.getUser(), Permissions.Action.WRITE.toString());
      }
    }
    else {
      // don't tell non-admin if they just don't have access or mp doesn't exist to prevent information leakage
      throw new UnauthorizedException(securityService.getUser(), Permissions.Action.WRITE.toString());
    }
  }

  private Optional<DublinCoreCatalog> loadEpisodeDublinCoreFromAsset(Snapshot snapshot) {
    Optional<MediaPackageElement> dcCatalog = Arrays.stream(snapshot.getMediaPackage().getElements())
            .filter(MediaPackageSupport.Filters::isEpisodeDublinCore)
            .findFirst();
    if (dcCatalog.isEmpty()) {
      return Optional.empty();
    }

    Optional<Asset> asset = assetManager.getAsset(snapshot.getVersion(),
            snapshot.getMediaPackage().getIdentifier().toString(), dcCatalog.get().getIdentifier());
    if (asset.isEmpty()) {
      return Optional.empty();
    }

    if (Availability.OFFLINE.equals(asset.get().getAvailability())) {
      return Optional.empty();
    }

    InputStream inputStream = null;
    try {
      inputStream = asset.get().getInputStream();
      return Optional.of(DublinCores.read(inputStream));
    } finally {
      IOUtils.closeQuietly(inputStream);
    }
  }

  @Override
  public synchronized void removeEvent(String mediaPackageId)
          throws NotFoundException, UnauthorizedException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");
    assertCanRemoveEvent(mediaPackageId);

    boolean notFoundInDatabase = false;
    boolean notFoundInAssetManager;
    try {
      // Remove from database
      try {
        Optional<ExtendedEventDto> extEvtOpt = persistence.getEvent(mediaPackageId);
        if (extEvtOpt.isPresent()) {
          String agentId = extEvtOpt.get().getCaptureAgentId();
          persistence.deleteEvent(mediaPackageId);
          if (StringUtils.isNotEmpty(agentId)) {
            touchLastEntry(agentId);
          }
        } else {
          notFoundInDatabase = true;
        }
      } catch (NotFoundException e) {
        notFoundInDatabase = true;
      }

      // If the mediapackage has been processed, don't remove it elsewhere
      Optional<Snapshot> latestSnapshot = assetManager.getLatestSnapshot(mediaPackageId);
      if (latestSnapshot.get().getOwner() != SNAPSHOT_OWNER) {
        return;
      }

      // Delete scheduler snapshot
      long deletedSnapshots = assetManager.deleteSnapshots(mediaPackageId);
      notFoundInAssetManager = deletedSnapshots == 0;

      // Remove live event. We cannot rely on the workflow configuration here since the event may already be gone.
      deleteLiveEvent(mediaPackageId);

      // Update OpenSearch index
      removeSchedulingInfoFromIndex(mediaPackageId);
    } catch (Exception e) {
      logger.error("Could not remove event '{}' from persistent storage", mediaPackageId, e);
      throw new SchedulerException(e);
    }

    if (notFoundInDatabase && notFoundInAssetManager) {
      throw new NotFoundException();
    }
  }

  @Override
  public MediaPackage getMediaPackage(String mediaPackageId) throws NotFoundException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");

    try {
      return getEventMediaPackage(mediaPackageId);
    } catch (RuntimeNotFoundException e) {
      throw e.getWrappedException();
    } catch (Exception e) {
      logger.error("Failed to get mediapackage of event '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public DublinCoreCatalog getDublinCore(String mediaPackageId) throws NotFoundException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");

    try {
      Optional<Snapshot> optSnapshot = assetManager.getLatestSnapshot(mediaPackageId);
      if (optSnapshot.isEmpty()) {
        throw new NotFoundException();
      }

      Optional<DublinCoreCatalog> dublinCore = loadEpisodeDublinCoreFromAsset(optSnapshot.get());
      if (dublinCore.isEmpty()) {
        throw new NotFoundException("No dublincore catalog found " + mediaPackageId);
      }

      return dublinCore.get();
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Failed to get dublin core catalog of event '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public TechnicalMetadata getTechnicalMetadata(String mediaPackageId)
          throws NotFoundException, UnauthorizedException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");

    try {
      final Optional<ExtendedEventDto> extEvt = persistence.getEvent(mediaPackageId);
      if (extEvt.isEmpty()) {
        throw new NotFoundException();
      }

      return getTechnicalMetadata(extEvt.get());
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Failed to get technical metadata of event '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public Map<String, String> getWorkflowConfig(String mediaPackageId) throws NotFoundException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");

    try {
      Optional<ExtendedEventDto> record = persistence.getEvent(mediaPackageId);
      if (record.isEmpty()) {
        throw new NotFoundException();
      }
      return deserializeExtendedEventProperties(record.get().getWorkflowProperties());
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Failed to get workflow configuration of event '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public Map<String, String> getCaptureAgentConfiguration(String mediaPackageId)
          throws NotFoundException, SchedulerException {
    notEmpty(mediaPackageId, "mediaPackageId");

    try {
      Optional<ExtendedEventDto> record = persistence.getEvent(mediaPackageId);
      if (record.isEmpty()) {
        throw new NotFoundException();
      }
      return deserializeExtendedEventProperties(record.get().getCaptureAgentProperties());
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      logger.error("Failed to get capture agent contiguration of event '{}':", mediaPackageId, e);
      throw new SchedulerException(e);
    }
  }

  @Override
  public int getEventCount() throws SchedulerException {
    try {
      return persistence.countEvents();
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public List<MediaPackage> search(Optional<String> captureAgentId, Optional<Date> startsFrom, Optional<Date> startsTo,
          Optional<Date> endFrom, Optional<Date> endTo) throws SchedulerException {
    try {
      return persistence.search(captureAgentId, startsFrom, startsTo, endFrom, endTo, Optional.empty()).stream()
          .map(ExtendedEventDto::getMediaPackageId)
          .map(this::getEventMediaPackage).collect(Collectors.toList());
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public Optional<MediaPackage> getCurrentRecording(String captureAgentId) throws SchedulerException {
    try {
      final Date now = new Date();
      List<ExtendedEventDto> result = persistence.search(Optional.of(captureAgentId), Optional.empty(),
          Optional.of(now), Optional.of(now), Optional.empty(), Optional.of(1));
      if (result.isEmpty()) {
        return Optional.empty();
      }
      return Optional.of(getEventMediaPackage(result.get(0).getMediaPackageId()));
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public Optional<MediaPackage> getUpcomingRecording(String captureAgentId) throws SchedulerException {
    try {
      final Date now = new Date();
      List<ExtendedEventDto> result = persistence.search(Optional.of(captureAgentId), Optional.of(now),
          Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(1));
      if (result.isEmpty()) {
        return Optional.empty();
      }
      return Optional.of(getEventMediaPackage(result.get(0).getMediaPackageId()));
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public List<MediaPackage> findConflictingEvents(String captureDeviceID, Date startDate, Date endDate)
          throws SchedulerException {
    try {
      final Organization organization = securityService.getOrganization();
      final User user = SecurityUtil.createSystemUser(systemUserName, organization);
      List<MediaPackage> conflictingEvents = new ArrayList<>();

      SecurityUtil.runAs(securityService, organization, user, () -> {
        try {
          persistence.getEvents(captureDeviceID, startDate, endDate, Util.EVENT_MINIMUM_SEPARATION_MILLISECONDS)
                  .stream()
                  .map(id -> getEventMediaPackage(id, false))
                  .forEach(conflictingEvents::add);
        } catch (SchedulerServiceDatabaseException e) {
          logger.error("Failed to get conflicting events", e);
        }
      });

      return conflictingEvents;

    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public List<MediaPackage> findConflictingEvents(String captureAgentId, RRule<ZonedDateTime> rrule, Date start,
          Date end, long duration, TimeZone tz) throws SchedulerException {
    notEmpty(captureAgentId, "captureAgentId");
    notNull(rrule, "rrule");
    notNull(start, "start");
    notNull(end, "end");
    notNull(tz, "timeZone");

    Util.adjustRrule(rrule, start, tz);
    final List<Period<ZonedDateTime>> periods =  Util.calculatePeriods(start, end, duration, rrule, tz);

    if (periods.isEmpty()) {
      return Collections.emptyList();
    }

    return findConflictingEvents(periods, captureAgentId, tz);
  }

  private boolean checkPeriodOverlap(final List<Period<ZonedDateTime>> periods) {
    final List<Period<ZonedDateTime>> sortedPeriods = new ArrayList<>(periods);
    sortedPeriods.sort(Comparator.comparing(Period::getStart));
    Period<ZonedDateTime> prior = periods.get(0);
    for (Period<ZonedDateTime> current : periods.subList(1, periods.size())) {
      if (current.getStart().compareTo(prior.getEnd()) < 0) {
        return true;
      }
      prior = current;
    }
    return false;
  }

  private List<MediaPackage> findConflictingEvents(List<Period<ZonedDateTime>> periods, String captureAgentId,
          TimeZone tz) throws SchedulerException {
    notEmpty(captureAgentId, "captureAgentId");
    notNull(periods, "periods");
    requireTrue(periods.size() > 0, "periods");

    // First, check if there are overlaps inside the periods to be added (this is possible if you specify an RRULE via
    // the external API, for example; the admin ui should prevent this from happening). Then check for conflicts with
    // existing events.
    if (checkPeriodOverlap(periods)) {
      throw new IllegalArgumentException("RRULE periods overlap");
    }

    try {
      Set<MediaPackage> events = new HashSet<>();

      for (Period<ZonedDateTime> event : periods) {
        final Date startDate = Date.from(event.getStart().toInstant());
        final Date endDate = Date.from(event.getEnd().toInstant());

        events.addAll(findConflictingEvents(captureAgentId, startDate, endDate));
      }

      return new ArrayList<>(events);
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public String getCalendar(Optional<String> captureAgentId, Optional<String> seriesId, Optional<Date> cutoff)
          throws SchedulerException {

    try {
      final Map<String, ExtendedEventDto> searchResult = persistence.search(captureAgentId, Optional.empty(), cutoff,
          Optional.of(DateTime.now().minusHours(1).toDate()), Optional.empty(), Optional.empty()).stream()
          .collect(Collectors.toMap(ExtendedEventDto::getMediaPackageId, Function.identity()));
      var mpIds = searchResult.keySet();
      List<Snapshot> snapshots = assetManager.getLatestSnapshots(mpIds);

      final CalendarGenerator cal = new CalendarGenerator(seriesService);
      for (String mpId : mpIds) {
        final Optional<Snapshot> optSnapshot = snapshots.stream()
            .filter(mp -> mp.getMediaPackage().getIdentifier().toString().equals(mpId))
            .findFirst();

        // If the event media package is empty, skip the event
        if (optSnapshot.isEmpty()) {
          logger.warn("Mediapackage for event '{}' can't be found, event is not recorded", mpId);
          continue;
        }

        Snapshot snapshot = optSnapshot.get();

        if (seriesId.isPresent() && !seriesId.get().equals(snapshot.getMediaPackage().getSeries())) {
          continue;
        }

        Optional<DublinCoreCatalog> catalogOpt = loadEpisodeDublinCoreFromAsset(snapshot);
        if (catalogOpt.isEmpty()) {
          logger.warn("No episode catalog available, skipping!");
          continue;
        }

        final Map<String, String> caMetadata = deserializeExtendedEventProperties(
            searchResult.get(mpId).getCaptureAgentProperties());

        // If the even properties are empty, skip the event
        if (caMetadata.isEmpty()) {
          logger.warn("Properties for event '{}' can't be found, event is not recorded", mpId);
          continue;
        }

        final String agentId = searchResult.get(mpId).getCaptureAgentId();
        final Date start = searchResult.get(mpId).getStartDate();
        final Date end = searchResult.get(mpId).getEndDate();
        final Date lastModified = snapshot.getArchivalDate();

        // Add the entry to the calendar, skip it with a warning if adding fails
        try {
          cal.addEvent(
              snapshot.getMediaPackage(),
              catalogOpt.get(),
              agentId,
              start,
              end,
              lastModified,
              toPropertyString(caMetadata));
        } catch (Exception e) {
          logger.warn("Error adding event '{}' to calendar, event is not recorded", mpId, e);
        }
      }

      // Only validate calendars with events. Without any events, the iCalendar won't validate
      if (cal.getCalendar().getComponents().size() > 0) {
        cal.getCalendar().validate();
      }

      return cal.getCalendar().toString();

    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public String getScheduleLastModified(String captureAgentId) throws SchedulerException {
    notEmpty(captureAgentId, "captureAgentId");

    try {
      String lastModified = lastModifiedCache.getIfPresent(captureAgentId);
      if (lastModified != null) {
        return lastModified;
      }

      populateLastModifiedCache();

      lastModified = lastModifiedCache.getIfPresent(captureAgentId);

      // If still null set the empty calendar ETag
      if (lastModified == null) {
        lastModified = EMPTY_CALENDAR_ETAG;
        lastModifiedCache.put(captureAgentId, lastModified);
      }
      return lastModified;
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public void removeScheduledRecordingsBeforeBuffer(long buffer) throws SchedulerException {
    DateTime end = new DateTime(DateTimeZone.UTC).minus(buffer * 1000);

    logger.info("Starting to look for scheduled recordings that have finished before {}.",
            DateTimeSupport.toUTC(end.getMillis()));

    List<ExtendedEventDto> finishedEvents;
    try {
      finishedEvents = persistence.search(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
              Optional.of(end.toDate()), Optional.empty());
      logger.debug("Found {} events from search.", finishedEvents.size());
    } catch (Exception e) {
      throw new SchedulerException(e);
    }

    int recordingsRemoved = 0;
    for (ExtendedEventDto extEvt : finishedEvents) {
      final String eventId = extEvt.getMediaPackageId();
      try {
        removeEvent(eventId);
        logger.debug("Sucessfully removed scheduled event with id " + eventId);
        recordingsRemoved++;
      } catch (NotFoundException e) {
        logger.debug("Skipping event with id {} because it is not found", eventId);
      } catch (Exception e) {
        logger.warn("Unable to delete event with id '{}':", eventId, e);
      }
    }

    logger.info("Found {} to remove that ended before {}.", recordingsRemoved, DateTimeSupport.toUTC(end.getMillis()));
  }

  @Override
  public boolean updateRecordingState(String id, String state) throws NotFoundException, SchedulerException {
    notEmpty(id, "id");
    notEmpty(state, "state");

    if (!RecordingState.KNOWN_STATES.contains(state)) {
      logger.warn("Invalid recording state: {}.", state);
      return false;
    }

    try {
      final Optional<ExtendedEventDto> optExtEvt = persistence.getEvent(id);

      if (optExtEvt.isEmpty()) {
        throw new NotFoundException();
      }

      final String prevRecordingState = optExtEvt.get().getRecordingState();
      final Recording r = new RecordingImpl(id, state);
      if (!state.equals(prevRecordingState)) {
        logger.debug("Setting Recording {} to state {}.", id, state);

        // Update live event
        if (isLive(deserializeExtendedEventProperties(optExtEvt.get().getWorkflowProperties()))) {
          try {
            liveScheduleService.updateLiveEventRecordingState(id, state);
          } catch (Exception e) {
            logger.warn("Failed to update the live publication of event {} for recording state {}", id, state, e);
          }
        }

        // Update OpenSearch index
        updateEventInIndex(r.getID(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(r.getState()));
      } else {
        logger.debug("Recording state not changed");
      }

      persistence.storeEvent(
          id,
          securityService.getOrganization().getId(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.of(r.getState()),
          Optional.of(r.getLastCheckinTime()),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty()
      );
      return true;
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public Recording getRecordingState(String id) throws NotFoundException, SchedulerException {

    notEmpty(id, "id");

    try {
      Optional<ExtendedEventDto> extEvt = persistence.getEvent(id);

      if (extEvt.isEmpty() || extEvt.get().getRecordingState() == null) {
        throw new NotFoundException();
      }

      return new RecordingImpl(id, extEvt.get().getRecordingState(), extEvt.get().getRecordingLastHeard());
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public void removeRecording(String id) throws NotFoundException, SchedulerException {
    notEmpty(id, "id");

    try {
      persistence.resetRecordingState(id);

      // Remove live event
      deleteLiveEvent(id);

      // Update OpenSearch index
      removeRecordingStatusFromIndex(id);
    } catch (NotFoundException e) {
      throw e;
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  @Override
  public Map<String, Recording> getKnownRecordings() throws SchedulerException {
    try {
      return persistence.getKnownRecordings().parallelStream()
          .collect(
              Collectors.toMap(ExtendedEventDto::getMediaPackageId,
                dto -> new RecordingImpl(dto.getMediaPackageId(), dto.getRecordingState(), dto.getRecordingLastHeard()))
          );
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  private synchronized void persistEvent(final String mpId, final String checksum,
          final Optional<Date> startDateTime, final Optional<Date> endDateTime, final Optional<String> captureAgentId,
          final Optional<Set<String>> userIds, final Optional<MediaPackage> mediaPackage,
          final Optional<Map<String, String>> wfProperties, final Optional<Map<String, String>> caProperties,
          final Optional<String> schedulingSource) throws SchedulerServiceDatabaseException {
    // Store scheduled mediapackage
    if (mediaPackage.isPresent()) {
      assetManager.takeSnapshot(SNAPSHOT_OWNER, mediaPackage.get());
    }

    // Store extended event
    persistence.storeEvent(
        mpId,
        securityService.getOrganization().getId(),
        captureAgentId,
        startDateTime,
        endDateTime,
        schedulingSource,
        Optional.empty(),
        Optional.empty(),
        userIds.isPresent() ? Optional.of(String.join(",", userIds.get())) : Optional.empty(),
        Optional.of(new Date()),
        Optional.of(checksum),
        wfProperties,
        caProperties
    );
  }

  /**
   * Update the event in the OpenSearch index. Fields will only be updated of the corresponding Opt is not none.
   *
   * @param mediaPackageId
   * @param acl
   * @param dublinCore
   * @param startTime
   * @param endTime
   * @param presenters
   * @param agentId
   * @param properties
   * @param recordingStatus
   */
  private void updateEventInIndex(String mediaPackageId, Optional<AccessControlList> acl,
          Optional<DublinCoreCatalog> dublinCore, Optional<Date> startTime, Optional<Date> endTime,
          Optional<Set<String>> presenters, Optional<String> agentId, Optional<Map<String, String>> properties,
          Optional<String> recordingStatus) {

    Organization organization = getSecurityService().getOrganization();
    User user = getSecurityService().getUser();

    Function<Optional<Event>, Optional<Event>> updateFunction = getEventUpdateFunction(mediaPackageId, acl, dublinCore,
            startTime, endTime, presenters, agentId, properties, recordingStatus, organization.getId(), user);

    try {
      index.addOrUpdateEvent(mediaPackageId, updateFunction, organization, user);
      logger.debug("Scheduled event {} updated in the {} index.", mediaPackageId, index.getIndexName());
    } catch (SearchIndexException e) {
      logger.error("Error updating the scheduled event {} in the {} index.", mediaPackageId, index.getIndexName(), e);
    }
  }

  /**
   * Set recording status to null for this event in the OpenSearch index.
   *
   * @param mediaPackageId
   */
  private void removeRecordingStatusFromIndex(String mediaPackageId) {
    Organization organization = getSecurityService().getOrganization();
    User user = getSecurityService().getUser();

    Function<Optional<Event>, Optional<Event>> updateFunction = (Optional<Event> eventOpt) -> {
      Event event = eventOpt.orElse(new Event(mediaPackageId, organization.getId()));
      event.setRecordingStatus(null);
      return Optional.of(event);
    };

    try {
      index.addOrUpdateEvent(mediaPackageId, updateFunction, organization, user);
      logger.debug("Recording state of event {} removed from the {} index.", mediaPackageId, index.getIndexName());
    } catch (SearchIndexException e) {
      logger.error("Failed to remove the recording state of event {} from the {} index.", mediaPackageId,
              index.getIndexName(), e);
    }
  }

  /**
   * Remove scheduling information for this event from the OpenSearch index.
   *
   * @param mediaPackageId
   */
  private void removeSchedulingInfoFromIndex(String mediaPackageId) {
    Organization organization = getSecurityService().getOrganization();

    try {
      index.deleteEvent(mediaPackageId, organization);
      logger.debug("Scheduling information of event {} removed from the {} index.", mediaPackageId,
              index.getIndexName());
    } catch (SearchIndexException e) {
      logger.error("Failed to delete the scheduling information of event {} from the {} index.", mediaPackageId,
              index.getIndexName(), e);
    }
  }

  /**
   * Check whether the workflow configuration of an event asks for a live publication.
   *
   * @param wfProperties
   *          the workflow configuration of the event
   * @return true if the event is live
   */
  private static boolean isLive(Map<String, String> wfProperties) {
    return BooleanUtils.toBoolean(wfProperties.get(LiveScheduleService.PUBLISH_LIVE_PROPERTY));
  }

  /**
   * Create the live publication for a newly scheduled live event.
   * Failing to do so is logged but does not fail the scheduling operation.
   *
   * @param mpId
   *          the media package identifier
   * @param dublinCore
   *          the episode metadata of the event
   */
  private void createLiveEvent(String mpId, Optional<DublinCoreCatalog> dublinCore) {
    if (dublinCore.isEmpty()) {
      logger.warn("Cannot create live publication for event {} without episode metadata", mpId);
      return;
    }
    try {
      liveScheduleService.createOrUpdateLiveEvent(mpId, dublinCore.get());
    } catch (Exception e) {
      logger.warn("Failed to create the live publication of event {}", mpId, e);
    }
  }

  /**
   * Bring the live publication of an event in line with an update of the scheduled event.
   * Failing to do so is logged but does not fail the scheduling operation.
   *
   * <p>
   * Changes to the access control list need no special handling. They are part of the updated asset manager snapshot
   * from which the live publication is rebuilt.
   *
   * @param mpId
   *          the media package identifier
   * @param isLive
   *          whether the event is live after the update
   * @param wfPropertiesUpdated
   *          whether the update included the workflow properties. Only then can an event stop being live. In that case,
   *          the live publication is retracted even if the event had not been live before, so that a previously failed
   *          retraction is retried.
   * @param dublinCore
   *          the episode metadata of the event after the update
   */
  private void updateLiveEvent(String mpId, boolean isLive, boolean wfPropertiesUpdated,
          DublinCoreCatalog dublinCore) {
    if (isLive) {
      try {
        liveScheduleService.createOrUpdateLiveEvent(mpId, dublinCore);
      } catch (Exception e) {
        logger.warn("Failed to update the live publication of event {}", mpId, e);
      }
    } else if (wfPropertiesUpdated) {
      deleteLiveEvent(mpId);
    }
  }

  /**
   * Retract the live publication of an event, if there is one.
   * Failing to do so is logged but does not fail the scheduling operation.
   *
   * @param mpId
   *          the media package identifier
   */
  private void deleteLiveEvent(String mpId) {
    try {
      liveScheduleService.deleteLiveEvent(mpId);
    } catch (Exception e) {
      logger.warn("Failed to retract the live publication of event {}", mpId, e);
    }
  }

  private Map<String, String> getFinalAgentProperties(Map<String, String> caMetadata, Map<String, String> wfProperties,
          String captureAgentId, Optional<String> seriesId, Optional<DublinCoreCatalog> dublinCore) {
    Map<String, String> properties = new HashMap<>();
    for (Entry<String, String> entry : caMetadata.entrySet()) {
      if (entry.getKey().startsWith(WORKFLOW_CONFIG_PREFIX)) {
        continue;
      }
      properties.put(entry.getKey(), entry.getValue());
    }
    for (Entry<String, String> entry : wfProperties.entrySet()) {
      properties.put(WORKFLOW_CONFIG_PREFIX.concat(entry.getKey()), entry.getValue());
    }
    if (dublinCore.isPresent()) {
      properties.put("event.title", dublinCore.get().getFirst(DublinCore.PROPERTY_TITLE));
    }
    if (seriesId.isPresent()) {
      properties.put("event.series", seriesId.get());
    }
    properties.put("event.location", captureAgentId);
    return properties;
  }

  private void touchLastEntry(String captureAgentId) throws SchedulerException {
    // touch last entry
    try {
      logger.debug("Marking calendar feed for {} as modified", captureAgentId);
      persistence.touchLastEntry(captureAgentId);
      populateLastModifiedCache();
    } catch (SchedulerServiceDatabaseException e) {
      logger.error("Failed to update last modified entry of agent '{}':", captureAgentId, e);
    }
  }

  private void populateLastModifiedCache() throws SchedulerException {
    try {
      Map<String, Date> lastModifiedDates = persistence.getLastModifiedDates();
      for (Entry<String, Date> entry : lastModifiedDates.entrySet()) {
        Date lastModifiedDate = entry.getValue() != null ? entry.getValue() : new Date();
        lastModifiedCache.put(entry.getKey(), generateLastModifiedHash(lastModifiedDate));
      }
    } catch (Exception e) {
      throw new SchedulerException(e);
    }
  }

  private String generateLastModifiedHash(Date lastModifiedDate) {
    return "mod" + Long.toString(lastModifiedDate.getTime());
  }

  private String toPropertyString(Map<String, String> properties) {
    StringBuilder wfPropertiesString = new StringBuilder();
    for (Map.Entry<String, String> entry : properties.entrySet()) {
      wfPropertiesString.append(entry.getKey() + "=" + entry.getValue() + "\n");
    }
    return wfPropertiesString.toString();
  }

  private MediaPackage getEventMediaPackage(final String mediaPackageId, boolean checkOwner) {
    Optional<MediaPackage> mediaPackage = assetManager.getMediaPackage(mediaPackageId);

    if (mediaPackage.isEmpty()) {
      throw new RuntimeNotFoundException(new NotFoundException());
    }

    return mediaPackage.get();
  }

  private MediaPackage getEventMediaPackage(final String mediaPackageId) {
    return getEventMediaPackage(mediaPackageId, true);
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
   *           Thrown if an error occurred updating the mediapackage or the mediapackage does not contain a catalog
   */
  private MediaPackage updateDublincCoreCatalog(MediaPackage mp, DublinCoreCatalog dc)
          throws IOException, MediaPackageException {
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
        throw new MediaPackageException("Unable to find catalog");
      }
    }
    return mp;
  }

  private TechnicalMetadata getTechnicalMetadata(ExtendedEventDto extEvt) {
    final String agentId = extEvt.getCaptureAgentId();
    final Date start = extEvt.getStartDate();
    final Date end = extEvt.getEndDate();
    final Set<String> presenters = getPresenters(Optional.ofNullable(extEvt.getPresenters()).orElse(""));
    final Optional<String> recordingStatus = Optional.ofNullable(extEvt.getRecordingState());
    final Optional<Long> lastHeard = Optional.ofNullable(extEvt.getRecordingLastHeard());
    final Map<String, String> caMetadata = deserializeExtendedEventProperties(extEvt.getCaptureAgentProperties());
    final Map<String, String> wfProperties = deserializeExtendedEventProperties(extEvt.getWorkflowProperties());

    Recording recording = null;
    if (recordingStatus.isPresent() && lastHeard.isPresent()) {
      recording = new RecordingImpl(extEvt.getMediaPackageId(), recordingStatus.get(), lastHeard.get());
    }

    return new TechnicalMetadataImpl(extEvt.getMediaPackageId(), agentId, start, end, presenters, wfProperties,
            caMetadata, Optional.ofNullable(recording));
  }

  private Set<String> getPresenters(String presentersString) {
    return new HashSet<>(Arrays.asList(StringUtils.split(presentersString, ",")));
  }

  /**
   * @return A {@link List} of {@link MediaPackageElementFlavor} that provide the extended metadata to the front end.
   */
  private List<MediaPackageElementFlavor> getEventCatalogUIAdapterFlavors() {
    String organization = securityService.getOrganization().getId();
    return eventCatalogUIAdapters.stream()
        .filter(adapter -> adapter.handlesOrganization(organization))
        .map(EventCatalogUIAdapter::getFlavor)
        .filter(mpe -> !MediaPackageElements.EPISODE.matches(mpe))
        .collect(Collectors.toList());
  }

  @Override
  public void repopulate(IndexRebuildService.DataType type) throws IndexRebuildException {
    try {
      final int total;
      try {
        total = persistence.countEvents();
      } catch (SchedulerServiceDatabaseException e) {
        logIndexRebuildError(logger, e);
        throw new IndexRebuildException(getService(), e);
      }
      logIndexRebuildBegin(logger, total, "scheduled events");
      final int[] current = {0};
      int n = 20;
      var updatedEventRange = new ArrayList<Event>();

      for (Organization organization: orgDirectoryService.getOrganizations()) {
        final User user = SecurityUtil.createSystemUser(systemUserName, organization);
        SecurityUtil.runAs(securityService, organization, user,
                () -> {
                  final List<ExtendedEventDto> events;
                  try {
                    events = persistence.getEvents();
                  } catch (SchedulerServiceDatabaseException e) {
                    logIndexRebuildError(logger, e, organization);
                    return;
                  }

                  for (ExtendedEventDto event : events) {
                    try {
                      current[0]++;

                      var updatedEventData = Optional.of(new Event(event.getMediaPackageId(), organization.getId()));

                      final Set<String> presenters = getPresenters(
                              Optional.ofNullable(event.getPresenters()).orElse(""));
                      final Map<String, String> caMetadata = deserializeExtendedEventProperties(
                              event.getCaptureAgentProperties());

                      updatedEventData = getEventUpdateFunction(event.getMediaPackageId(), Optional.empty(),
                              Optional.empty(), Optional.of(event.getStartDate()), Optional.of(event.getEndDate()),
                              Optional.of(presenters), Optional.of(event.getCaptureAgentId()), Optional.of(caMetadata),
                              Optional.ofNullable(event.getRecordingState()), organization.getId(),
                              securityService.getUser()).apply(updatedEventData);
                      updatedEventRange.add(updatedEventData.get());

                      if (updatedEventRange.size() >= n || current[0] >= events.size()) {
                        index.bulkEventUpdate(updatedEventRange, organization);
                        logIndexRebuildProgress(logger, total, current[0], n);
                        updatedEventRange.clear();
                      }

                    } catch (SearchIndexException e) {
                      logger.error("Error while updating event '{}' from search index:", event.getMediaPackageId(), e);
                    } catch (Exception e) {
                      throw new RuntimeException("Fatal error while indexing event " + event.getMediaPackageId(), e);
                    }
                  }
                });
      }
    } catch (Exception e) {
      logIndexRebuildError(logger, e);
      throw new IndexRebuildException(getService(), e);
    }
  }

  @Override
  public IndexRebuildService.Service getService() {
    return IndexRebuildService.Service.Scheduler;
  }

  public SecurityService getSecurityService() {
    return securityService;
  }

  /**
   * Get the function to update a scheduled event in the OpenSearch index.
   *
   * @param orgId          The id of the current organization
   * @param user           The user
   * @return the function to do the update
   */
  private Function<Optional<Event>, Optional<Event>> getEventUpdateFunction(String mediaPackageId,
          Optional<AccessControlList> acl, Optional<DublinCoreCatalog> dublinCore, Optional<Date> startTime,
          Optional<Date> endTime, Optional<Set<String>> presenters, Optional<String> agentId,
          Optional<Map<String, String>> properties, Optional<String> recordingStatus, String orgId, User user) {
    return (Optional<Event> eventOpt) -> {
      Event event = eventOpt.orElse(new Event(mediaPackageId, orgId));

      if (acl.isPresent()) {
        event.setAccessPolicy(AccessControlParser.toJsonSilent(acl.get()));
      }
      if (dublinCore.isPresent()) {
        EventIndexUtils.updateEvent(event, dublinCore.get());
        if (isBlank(event.getCreator())) {
          event.setCreator(getSecurityService().getUser().getName());
        }

        // Update series name if not already done
        try {
          EventIndexUtils.updateSeriesName(event, orgId, user, index);
        } catch (SearchIndexException e) {
          logger.error("Error updating the series name of the event {} in the {} index.", mediaPackageId,
                  index.getIndexName(), e);
        }
      }
      if (presenters.isPresent()) {
        event.setTechnicalPresenters(new ArrayList<>(presenters.get()));
      }
      if (agentId.isPresent()) {
        event.setAgentId(agentId.get());
      }
      if (recordingStatus.isPresent() && !recordingStatus.get().equals(RecordingState.UNKNOWN)) {
        event.setRecordingStatus(recordingStatus.get());
      }
      if (properties.isPresent()) {
        event.setAgentConfiguration(properties.get());
      }
      if (startTime.isPresent()) {
        String startTimeStr = startTime == null ? null : DateTimeSupport.toUTC(startTime.get().getTime());
        event.setTechnicalStartTime(startTimeStr);
      }
      if (endTime.isPresent()) {
        String endTimeStr = endTime == null ? null : DateTimeSupport.toUTC(endTime.get().getTime());
        event.setTechnicalEndTime(endTimeStr);
      }

      return Optional.of(event);
    };
  }
}
