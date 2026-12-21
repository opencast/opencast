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
package org.opencastproject.workflow.handler.workflow;

import org.opencastproject.job.api.JobContext;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.Publication;
import org.opencastproject.mediapackage.Track;
import org.opencastproject.mediapackage.selector.SimpleElementSelector;
import org.opencastproject.mediapackage.track.TrackImpl;
import org.opencastproject.mediapackage.track.TrackImpl.StreamingProtocol;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.workflow.api.AbstractWorkflowOperationHandler;
import org.opencastproject.workflow.api.ConfiguredTagsAndFlavors;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationHandler;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;
import org.opencastproject.workspace.api.Workspace;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Workflow operation handler to copy elements from a publication channel into the workspace.
 *
 * <p>
 * The selected elements of the publication are left untouched. For each of them, a copy with a new identifier is
 * added to the media package, and its file is copied into the working file repository. The copies are therefore
 * independent of the publication: changing their tags, or retracting the publication, does not affect each other.
 */
@Component(
    immediate = true,
    service = WorkflowOperationHandler.class,
    property = {
        "service.description=copy publication elements to workspace",
        "workflow.operation=publication-channel-to-workspace"
    }
)

public class PublicationChannelToWorkspace extends AbstractWorkflowOperationHandler {

  /** Configuration key for the "source-channel" to use as a source input */
  static final String OPT_SOURCE_PUBLICATION_CHANNEL = "source-channel";

  /** The logging facility */
  private static final Logger logger = LoggerFactory
          .getLogger(PublicationChannelToWorkspace.class);

  /**
   * Callback for the OSGi declarative services configuration.
   *
   * @param workspace
   *          the workspace
   */
  @Reference
  protected void setWorkspace(Workspace workspace) {
    this.workspace = workspace;
  }

  @Override
  public WorkflowOperationResult start(WorkflowInstance workflowInstance, JobContext context)
          throws WorkflowOperationException {

    logger.info("Copying artifacts from published media package {} to workspace", workflowInstance.getId());
    final MediaPackage mediaPackage = workflowInstance.getMediaPackage();

    WorkflowOperationInstance currentOperation = workflowInstance.getCurrentOperation();

    ConfiguredTagsAndFlavors tagsAndFlavors = getTagsAndFlavors(workflowInstance, Configuration.many,
        Configuration.many, Configuration.many, Configuration.many);
    List<MediaPackageElementFlavor> configuredSourceFlavors = tagsAndFlavors.getSrcFlavors();
    List<String> configuredSourceTags = tagsAndFlavors.getSrcTags();
    ConfiguredTagsAndFlavors.TargetTags configuredTargetTags = tagsAndFlavors.getTargetTags();
    String publicationChannel = StringUtils
        .trimToEmpty(currentOperation.getConfiguration(OPT_SOURCE_PUBLICATION_CHANNEL));
    if (publicationChannel.isEmpty()) {
      logger.error("No source publication-channel set.");
      throw new WorkflowOperationException("No source Publication channel set.");
    }

    Optional<Publication> publication = Arrays.stream(mediaPackage.getPublications())
        .filter(channel -> channel.getChannel().equals(publicationChannel)).findFirst();

    // Skip if the media package does not contain a matching publication
    if (publication.isEmpty()) {
      logger.warn("The media package '{}' contains no publications on channel '{}', skipping.",
          mediaPackage.getIdentifier(), publicationChannel);
      return createResult(mediaPackage, Action.SKIP);
    }

    // Get tracks, attachments and catalogs from the publication channel with tags and flavors
    SimpleElementSelector selector = new SimpleElementSelector();
    for (MediaPackageElementFlavor flavor : configuredSourceFlavors) {
      selector.addFlavor(flavor);
    }
    for (String tag : configuredSourceTags) {
      selector.addTag(tag);
    }
    Collection<MediaPackageElement> sources = selector.select(mediaPackage, publicationChannel, false);

    // Work on copies only. The selected elements are the very same objects the publication holds, and any change to
    // them would end up in the publication when the media package is stored.
    List<MediaPackageElement> copies = new ArrayList<>();
    for (MediaPackageElement source : sources) {
      MediaPackageElement copy = (MediaPackageElement) source.clone();
      copy.generateIdentifier();
      copies.add(copy);
    }

    // Make sure everything can be copied before copying anything
    for (MediaPackageElement copy : copies) {
      checkCopyable(copy, publicationChannel);
    }

    final String mediaPackageId = mediaPackage.getIdentifier().toString();
    int copied = 0;
    try {
      for (MediaPackageElement copy : copies) {
        copied++;
        copyFile(mediaPackageId, copy);
      }
    } catch (NotFoundException | IOException e) {
      for (MediaPackageElement copy : copies.subList(0, copied)) {
        try {
          workspace.delete(mediaPackageId, copy.getIdentifier());
        } catch (NotFoundException | IOException deleteException) {
          logger.warn("Unable to remove copied element {} of media package {} from the workspace",
              copy.getIdentifier(), mediaPackageId, deleteException);
        }
      }
      throw new WorkflowOperationException(String.format(
          "Unable to copy elements of publication '%s' to the workspace", publicationChannel), e);
    }

    for (MediaPackageElement copy : copies) {
      applyTargetTagsToElement(configuredTargetTags, copy);
      mediaPackage.add(copy);
    }

    return createResult(mediaPackage, Action.CONTINUE, 0);
  }

  /**
   * Ensures that the file of a published element can be copied. Streaming and live tracks only point to a stream, so
   * there is no file to copy.
   */
  private void checkCopyable(MediaPackageElement element, String publicationChannel)
          throws WorkflowOperationException {
    if (element.getURI() == null) {
      throw new WorkflowOperationException(String.format(
          "Element %s of publication '%s' has no URI and cannot be copied to the workspace",
          element.getIdentifier(), publicationChannel));
    }
    if (element instanceof Track) {
      Track track = (Track) element;
      boolean stream = track.isLive()
          || (track instanceof TrackImpl && ((TrackImpl) track).getTransport() != StreamingProtocol.DOWNLOAD);
      if (stream) {
        throw new WorkflowOperationException(String.format(
            "Track %s (%s) of publication '%s' is a stream and cannot be copied to the workspace. "
                + "Use source-flavors or source-tags to select only downloadable elements, "
                + "e.g. source-tags: engage-download",
            track.getIdentifier(), track.getURI(), publicationChannel));
      }
    }
  }

  /**
   * Copies the file of a published element into the working file repository and points the copy at it.
   *
   * @param mediaPackageId
   *          the identifier of the media package to copy the file to
   * @param copy
   *          the copy of the published element, still pointing to the published file
   */
  private void copyFile(String mediaPackageId, MediaPackageElement copy) throws NotFoundException, IOException {
    final URI publishedUri = copy.getURI();
    final String fileName = StringUtils.defaultIfBlank(
        FilenameUtils.getName(publishedUri.getPath()), copy.getIdentifier());
    logger.info("Copying published file {} to the workspace as element {}", publishedUri, copy.getIdentifier());
    try (InputStream in = workspace.read(publishedUri)) {
      copy.setURI(workspace.put(mediaPackageId, copy.getIdentifier(), fileName, in));
    }
  }

}
