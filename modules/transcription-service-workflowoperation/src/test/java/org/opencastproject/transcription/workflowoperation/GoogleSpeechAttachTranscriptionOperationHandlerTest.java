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

package org.opencastproject.transcription.workflowoperation;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.opencastproject.caption.api.CaptionService;
import org.opencastproject.job.api.Job;
import org.opencastproject.mediapackage.Attachment;
import org.opencastproject.mediapackage.Catalog;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilder;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.MediaPackageElementFlavor;
import org.opencastproject.mediapackage.MediaPackageElementParser;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.transcription.api.TranscriptionService;
import org.opencastproject.workflow.api.WorkflowDefinitionImpl;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationInstance.OperationState;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;
import org.opencastproject.workspace.api.Workspace;

import org.apache.commons.io.FileUtils;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class GoogleSpeechAttachTranscriptionOperationHandlerTest {

  /**
   * The operation handler to test
   */
  private GoogleSpeechAttachTranscriptionOperationHandler operationHandler;

  /**
   * The transcription service
   */
  private TranscriptionService service;

  /**
   * The operation instance
   */
  private WorkflowOperationInstance operation;

  private MediaPackage mediaPackage;
  private WorkflowInstance workflowInstance;
  private Job job1;
  private Job job2;
  private CaptionService captionService;

  @BeforeEach
  public void setUp() throws Exception {
    MediaPackageBuilder builder = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder();

    // Media package set up
    URI mediaPackageURI = GoogleSpeechStartTranscriptionOperationHandlerTest.class.getResource("/mp_google.xml")
        .toURI();
    mediaPackage = builder.loadFromXml(mediaPackageURI.toURL().openStream());
    URI catalogURI = GoogleSpeechStartTranscriptionOperationHandlerTest.class.getResource("/catalog_mpe.xml").toURI();
    String catalogXml = FileUtils.readFileToString(new File(catalogURI), StandardCharsets.UTF_8);
    Catalog catalog = (Catalog) MediaPackageElementParser.getFromXml(catalogXml);
    URI attachmentURI = GoogleSpeechStartTranscriptionOperationHandlerTest.class.getResource("/attachment_mpe.xml")
        .toURI();
    String attachmentXml = FileUtils.readFileToString(new File(attachmentURI), StandardCharsets.UTF_8);
    Attachment attachment = (Attachment) MediaPackageElementParser.getFromXml(attachmentXml);

    // Service registry set up
    job1 = EasyMock.createNiceMock(Job.class);
    EasyMock.expect(job1.getId()).andReturn(1L);
    EasyMock.expect(job1.getPayload()).andReturn(catalogXml).anyTimes();
    EasyMock.expect(job1.getStatus()).andReturn(Job.Status.FINISHED);
    EasyMock.expect(job1.getDateCreated()).andReturn(new Date());
    EasyMock.expect(job1.getDateStarted()).andReturn(new Date());
    EasyMock.expect(job1.getQueueTime()).andReturn(Long.valueOf(0));
    EasyMock.replay(job1);

    job2 = EasyMock.createNiceMock(Job.class);
    EasyMock.expect(job2.getId()).andReturn(2L);
    EasyMock.expect(job2.getPayload()).andReturn(attachmentXml).anyTimes();
    EasyMock.expect(job2.getStatus()).andReturn(Job.Status.FINISHED);
    EasyMock.expect(job2.getDateCreated()).andReturn(new Date());
    EasyMock.expect(job2.getDateStarted()).andReturn(new Date());
    EasyMock.expect(job2.getQueueTime()).andReturn(Long.valueOf(0));
    EasyMock.replay(job2);

    ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    EasyMock.expect(serviceRegistry.getJob(1L)).andReturn(job1);
    EasyMock.expect(serviceRegistry.getJob(2L)).andReturn(job2);
    EasyMock.replay(serviceRegistry);

    // Transcription service set up
    service = EasyMock.createStrictMock(TranscriptionService.class);

    EasyMock.expect(service.getGeneratedTranscription("mpId1", "transcriptionJob", Attachment.TYPE)).
            andReturn(catalog);
    EasyMock.expect(service.getGeneratedTranscription("mpId2", "transcriptionJob", Attachment.TYPE)).
            andReturn(attachment);
    EasyMock.replay(service);

    // Caption service set up
    captionService = EasyMock.createNiceMock(CaptionService.class);

    // Workspace set up
    Workspace workspace = EasyMock.createNiceMock(Workspace.class);
    EasyMock.expect(workspace.moveTo(EasyMock.anyObject(URI.class), EasyMock.anyObject(String.class),
            EasyMock.anyObject(String.class), EasyMock.anyObject(String.class)))
            .andReturn(new URI("http://opencast.server.com/captions.xml")); // just something valid
    EasyMock.replay(workspace);

    // Workflow set up
    WorkflowDefinitionImpl def = new WorkflowDefinitionImpl();
    def.setId("google-start-transcription");
    workflowInstance = new WorkflowInstance(def, mediaPackage, null, null, null);
    workflowInstance.setId(1);
    operation = new WorkflowOperationInstance("attach-transcript", OperationState.RUNNING);
    List<WorkflowOperationInstance> operationList = new ArrayList<WorkflowOperationInstance>();
    operationList.add(operation);
    workflowInstance.setOperations(operationList);

    // Operation handler set up
    operationHandler = new GoogleSpeechAttachTranscriptionOperationHandler();
    operationHandler.setTranscriptionService(service);
    operationHandler.setServiceRegistry(serviceRegistry);
    operationHandler.setCaptionService(captionService);
    operationHandler.setWorkspace(workspace);
    operationHandler.setJobBarrierPollingInterval(1L);
  }

  @Test
  public void testStartDfxp() throws Exception {
    EasyMock.expect(captionService.convert(EasyMock.anyObject(Attachment.class), EasyMock.anyObject(String.class),
            EasyMock.anyObject(String.class), EasyMock.anyObject(String.class))).andReturn(job1);
    EasyMock.replay(captionService);

    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TRANSCRIPTION_JOB_ID, "transcriptionJob");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_FLAVOR, "captions/timedtext");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_TAGS, "tag1,tag2");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_CAPTION_FORMAT, "dfxp");
    operation.setConfiguration(
            GoogleSpeechAttachTranscriptionOperationHandler.TARGET_TYPE, "attachment");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);
    Assertions.assertEquals(Action.CONTINUE, result.getAction());

    MediaPackage updatedMp = result.getMediaPackage();
    Catalog[] catalogs = updatedMp.getCatalogs(MediaPackageElementFlavor.parseFlavor("captions/timedtext"));

    Assertions.assertNotNull(catalogs);
    Assertions.assertEquals(1, catalogs.length);
    Assertions.assertNotNull(catalogs[0].getTags());
    Assertions.assertEquals(2, catalogs[0].getTags().length);
    Assertions.assertEquals("tag1", catalogs[0].getTags()[0]);
    Assertions.assertEquals("tag2", catalogs[0].getTags()[1]);
  }

  @Test
  public void testStartWebVtt() throws Exception {
    EasyMock.expect(captionService.convert(EasyMock.anyObject(Attachment.class), EasyMock.anyObject(String.class),
            EasyMock.anyObject(String.class), EasyMock.anyObject(String.class))).andReturn(job2);
    EasyMock.replay(captionService);

    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TRANSCRIPTION_JOB_ID, "transcriptionJob");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_FLAVOR, "captions/timedtext");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_TAGS, "tag1,tag2");
    operation.setConfiguration(
        GoogleSpeechAttachTranscriptionOperationHandler.TARGET_CAPTION_FORMAT, "webvtt");
    operation.setConfiguration(
            GoogleSpeechAttachTranscriptionOperationHandler.TARGET_TYPE, "Attachment");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);
    Assertions.assertEquals(Action.CONTINUE, result.getAction());

    MediaPackage updatedMp = result.getMediaPackage();
    Attachment[] attachments = updatedMp.getAttachments(MediaPackageElementFlavor.parseFlavor("captions/timedtext"));

    Assertions.assertNotNull(attachments);
    Assertions.assertEquals(1, attachments.length);
    Assertions.assertNotNull(attachments[0].getTags());
    Assertions.assertEquals(2, attachments[0].getTags().length);
    Assertions.assertEquals("tag1", attachments[0].getTags()[0]);
    Assertions.assertEquals("tag2", attachments[0].getTags()[1]);
  }

  @Test
  public void testStartMissingTargetFlavor() throws Exception {
    assertThrows(WorkflowOperationException.class, () ->
        operationHandler.start(workflowInstance, null));
  }
}
