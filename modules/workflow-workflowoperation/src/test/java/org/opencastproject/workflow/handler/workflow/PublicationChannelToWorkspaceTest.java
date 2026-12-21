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

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.anyString;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.expectLastCall;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElement;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageParser;
import org.opencastproject.mediapackage.Publication;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowInstance.WorkflowState;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationInstance.OperationState;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;
import org.opencastproject.workspace.api.Workspace;

import org.easymock.EasyMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class PublicationChannelToWorkspaceTest {

  private static final String WFR = "http://localhost:8080/files/mediapackage/";

  private MediaPackage mediaPackage;
  private Workspace workspace;
  private PublicationChannelToWorkspace operationHandler;

  @BeforeEach
  public void setUp() throws Exception {
    try (InputStream in = getClass().getResourceAsStream("/publication-channel-to-workspace-mediapackage.xml")) {
      mediaPackage = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().loadFromXml(in);
    }
    operationHandler = new PublicationChannelToWorkspace();
  }

  /** Workspace mock which serves every file and stores every file it gets in the working file repository. */
  private void mockWorkspace() throws Exception {
    workspace = EasyMock.createMock(Workspace.class);
    expect(workspace.read(anyObject(URI.class)))
        .andAnswer(() -> new ByteArrayInputStream(new byte[] { 1, 2, 3 })).anyTimes();
    expect(workspace.put(anyString(), anyString(), anyString(), anyObject(InputStream.class)))
        .andAnswer(() -> {
          Object[] args = EasyMock.getCurrentArguments();
          return URI.create(WFR + args[0] + "/" + args[1] + "/" + args[2]);
        }).anyTimes();
    EasyMock.replay(workspace);
    operationHandler.setWorkspace(workspace);
  }

  @Test
  public void testCopiesDoNotChangePublication() throws Exception {
    mockWorkspace();
    final String publicationBefore = publicationXml(mediaPackage);

    WorkflowOperationResult result = run(Map.of(
        "source-channel", "engage-player",
        "source-tags", "engage-download",
        "target-tags", "-engage-download,+temp"));
    assertEquals(Action.CONTINUE, result.getAction());

    // Store and load the media package like the workflow service does
    MediaPackage stored = MediaPackageParser.getFromXml(MediaPackageParser.getAsXml(result.getMediaPackage()));

    // The publication is unchanged
    assertEquals(publicationBefore, publicationXml(stored));
    assertEquals(Set.of("engage-download", "low-quality"),
        Set.of(publication(stored).getTracks()[0].getTags()));

    // Copies of the track, the attachment and the catalog have been added, with new identifiers, the target tags
    // and files in the working file repository
    List<MediaPackageElement> copies = copies(stored);
    assertEquals(3, copies.size());
    Set<String> publishedIds = Set.of("download", "stream", "preview", "episode");
    for (MediaPackageElement copy : copies) {
      assertTrue(!publishedIds.contains(copy.getIdentifier()), "Copy keeps a published identifier");
      assertTrue(copy.getURI().toString().startsWith(WFR + "mp/" + copy.getIdentifier() + "/"),
          "Copy not in working file repository: " + copy.getURI());
      assertTrue(Arrays.asList(copy.getTags()).contains("temp"));
      assertTrue(!Arrays.asList(copy.getTags()).contains("engage-download"));
    }
    MediaPackageElement track = stored.getTracks(MediaPackageElementFlavor.parseFlavor("presenter/delivery"))[0];
    assertEquals(Set.of("low-quality", "temp"), Set.of(track.getTags()));
    assertEquals(WFR + "mp/" + track.getIdentifier() + "/video.mp4", track.getURI().toString());
    assertEquals("0123456789abcdef0123456789abcdef", track.getChecksum().getValue());
  }

  @Test
  public void testRunningTwiceKeepsPublicationIdentifiers() throws Exception {
    mockWorkspace();
    final String publicationBefore = publicationXml(mediaPackage);
    Map<String, String> configuration = Map.of(
        "source-channel", "engage-player",
        "source-tags", "engage-download");

    run(configuration);
    mediaPackage = MediaPackageParser.getFromXml(MediaPackageParser.getAsXml(mediaPackage));
    run(configuration);

    assertEquals(publicationBefore, publicationXml(mediaPackage));
    List<MediaPackageElement> copies = copies(mediaPackage);
    assertEquals(6, copies.size());
    Set<String> ids = copies.stream().map(MediaPackageElement::getIdentifier).collect(Collectors.toSet());
    assertEquals(6, ids.size());
  }

  @Test
  public void testStreamingTrackFailsBeforeCopying() throws Exception {
    // A strict mock without expectations: any read or put fails the test
    workspace = EasyMock.createStrictMock(Workspace.class);
    EasyMock.replay(workspace);
    operationHandler.setWorkspace(workspace);

    assertThrows(WorkflowOperationException.class, () -> run(Map.of(
        "source-channel", "engage-player",
        "source-flavors", "presenter/delivery")));
    assertEquals(1, mediaPackage.getElements().length - mediaPackage.getPublications().length);
    EasyMock.verify(workspace);
  }

  @Test
  public void testFailedCopyIsRolledBack() throws Exception {
    workspace = EasyMock.createMock(Workspace.class);
    List<String> putIds = new ArrayList<>();
    expect(workspace.read(anyObject(URI.class))).andReturn(new ByteArrayInputStream(new byte[] { 1 }));
    expect(workspace.read(anyObject(URI.class))).andThrow(new NotFoundException("gone"));
    expect(workspace.put(eq("mp"), anyString(), anyString(), anyObject(InputStream.class)))
        .andAnswer(() -> {
          Object[] args = EasyMock.getCurrentArguments();
          putIds.add((String) args[1]);
          return URI.create(WFR + args[0] + "/" + args[1] + "/" + args[2]);
        });
    Set<String> deletedIds = new HashSet<>();
    workspace.delete(eq("mp"), anyString());
    expectLastCall().andAnswer(() -> {
      deletedIds.add((String) EasyMock.getCurrentArguments()[1]);
      return null;
    }).times(2);
    EasyMock.replay(workspace);
    operationHandler.setWorkspace(workspace);

    assertThrows(WorkflowOperationException.class, () -> run(Map.of(
        "source-channel", "engage-player",
        "source-tags", "engage-download")));
    EasyMock.verify(workspace);

    // Both the copied file and the one that failed are removed, and nothing is added to the media package
    assertEquals(1, putIds.size());
    assertTrue(deletedIds.containsAll(putIds));
    assertTrue(copies(mediaPackage).isEmpty());
  }

  @Test
  public void testSkipWithoutPublication() throws Exception {
    mockWorkspace();
    WorkflowOperationResult result = run(Map.of(
        "source-channel", "other-channel",
        "source-tags", "engage-download"));
    assertEquals(Action.SKIP, result.getAction());
  }

  private static Publication publication(MediaPackage mediaPackage) {
    return mediaPackage.getPublications()[0];
  }

  private static String publicationXml(MediaPackage mediaPackage) {
    String xml = MediaPackageParser.getAsXml(mediaPackage);
    return xml.substring(xml.indexOf("<publications>"), xml.indexOf("</publications>"));
  }

  /** All top-level elements apart from the original source track and the publications. */
  private static List<MediaPackageElement> copies(MediaPackage mediaPackage) {
    return Arrays.stream(mediaPackage.getElements())
        .filter(e -> !"source".equals(e.getIdentifier()))
        .filter(e -> !(e instanceof Publication))
        .collect(Collectors.toList());
  }

  private WorkflowOperationResult run(Map<String, String> configuration) throws WorkflowOperationException {
    WorkflowInstance workflowInstance = new WorkflowInstance();
    workflowInstance.setId(1);
    workflowInstance.setState(WorkflowState.RUNNING);
    workflowInstance.setMediaPackage(mediaPackage);
    WorkflowOperationInstance operation = new WorkflowOperationInstance("publication-channel-to-workspace",
        OperationState.RUNNING);
    configuration.forEach(operation::setConfiguration);
    workflowInstance.setOperations(List.of(operation));
    return operationHandler.start(workflowInstance, null);
  }

}
