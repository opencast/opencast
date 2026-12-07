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

package org.opencastproject.workflow.handler.notification;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.opencastproject.email.template.api.EmailTemplateService;
import org.opencastproject.kernel.mail.SmtpService;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilder;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.security.api.User;
import org.opencastproject.security.api.UserDirectoryService;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowInstance.WorkflowState;
import org.opencastproject.workflow.api.WorkflowOperationException;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationInstance.OperationState;
import org.opencastproject.workflow.api.WorkflowOperationResult;
import org.opencastproject.workflow.api.WorkflowOperationResult.Action;

import org.easymock.Capture;
import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

public class EmailWorkflowOperationHandlerTest {
  private WorkflowOperationInstance operation;
  private EmailWorkflowOperationHandler operationHandler;
  private final WorkflowInstance workflowInstance = new WorkflowInstance();
  private MediaPackage mp;
  private URI uriMP;
  // private MimeMessage message;

  private static final String DEFAULT_TO = "somebody@testemail.com";
  private static final String DEFAULT_CC = "carboncopy@testemail.com";
  private static final String DEFAULT_BCC = "blindcarboncopy@testemail.com";
  private static final String DEFAULT_SUBJECT = "This is a subject";
  private static final String USER_NAME = "username";
  private static final String USER_NAME_EMAIL = "username@testemail.com";
  private static final String USER_NAME_NO_EMAIL = "username_no_email";

  private Capture<String[]> capturedTo;
  private Capture<String[]> capturedCC;
  private Capture<String[]> capturedBCC;
  private Capture<String> capturedSubject;
  private Capture<String> capturedBodyText;
  private Capture<String> capturedBodyHTML;

  @BeforeEach
  public void setUp() throws Exception {
    MediaPackageBuilder builder = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder();

    uriMP = EmailWorkflowOperationHandlerTest.class.getResource("/email_mediapackage.xml").toURI();
    mp = builder.loadFromXml(uriMP.toURL().openStream());

    operationHandler = new EmailWorkflowOperationHandler();

    EmailTemplateService emailTemplateService = EasyMock.createMock(EmailTemplateService.class);
    EasyMock.expect(emailTemplateService.applyTemplate("DCE_workflow_null_body",
            "This is the media package: ${mediaPackage.identifier}", workflowInstance))
            .andReturn("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557");
    EasyMock.expect(emailTemplateService.applyTemplate("DCE_workflow_null_body_html",
            "<h1>This is the media package: ${mediaPackage.identifier}</h1>", workflowInstance))
            .andReturn("<h1>This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557</h1>");
    EasyMock.expect(emailTemplateService.applyTemplate("template1", null, workflowInstance))
            .andReturn("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557");
    EasyMock.expect(emailTemplateService.applyTemplate("template1html", null, workflowInstance))
        .andReturn("<h1>This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557</h1>");
    EasyMock.expect(emailTemplateService.applyTemplate("templateNotFound", null, workflowInstance))
            .andReturn("TEMPLATE NOT FOUND!");
    EasyMock.replay(emailTemplateService);
    operationHandler.setEmailTemplateService(emailTemplateService);

    SmtpService smtpService = EasyMock.createMock(SmtpService.class);
    capturedTo = Capture.newInstance();
    capturedCC = Capture.newInstance();
    capturedBCC = Capture.newInstance();
    capturedSubject = Capture.newInstance();
    capturedBodyText = Capture.newInstance();
    capturedBodyHTML = Capture.newInstance();
    smtpService.send(EasyMock.capture(capturedTo), EasyMock.capture(capturedCC), EasyMock.capture(capturedBCC),
            EasyMock.capture(capturedSubject), EasyMock.capture(capturedBodyText), EasyMock.capture(capturedBodyHTML));
    EasyMock.expectLastCall().once();
    EasyMock.replay(smtpService);
    operationHandler.setSmtpService(smtpService);

    User user = EasyMock.createNiceMock(User.class);
    EasyMock.expect(user.getEmail()).andReturn(DEFAULT_TO).anyTimes();
    User emailUser = EasyMock.createNiceMock(User.class);
    EasyMock.expect(emailUser.getEmail()).andReturn(DEFAULT_TO).anyTimes();
    User noEmailUser = EasyMock.createNiceMock(User.class);
    EasyMock.expect(noEmailUser.getEmail()).andReturn(null).anyTimes();
    UserDirectoryService userDirectoryService = EasyMock.createNiceMock(UserDirectoryService.class);
    EasyMock.expect(userDirectoryService.loadUser(USER_NAME)).andReturn(user).anyTimes();
    EasyMock.expect(userDirectoryService.loadUser(USER_NAME_EMAIL)).andReturn(emailUser).anyTimes();
    EasyMock.expect(userDirectoryService.loadUser(USER_NAME_NO_EMAIL)).andReturn(noEmailUser).anyTimes();
    EasyMock.replay(user, emailUser, noEmailUser, userDirectoryService);
    operationHandler.setUserDirectoryService(userDirectoryService);

    workflowInstance.setId(1);
    workflowInstance.setState(WorkflowState.RUNNING);
    workflowInstance.setTemplate("DCE-workflow");
    workflowInstance.setMediaPackage(mp);
    WorkflowOperationInstance failedOperation1 = new WorkflowOperationInstance("operation1",
            OperationState.FAILED);
    failedOperation1.setFailOnError(true);
    WorkflowOperationInstance failedOperation2 = new WorkflowOperationInstance("operation2",
            OperationState.FAILED);
    failedOperation2.setFailOnError(false);
    operation = new WorkflowOperationInstance("email", OperationState.RUNNING);
    List<WorkflowOperationInstance> operationList = new ArrayList<WorkflowOperationInstance>();
    operationList.add(failedOperation1);
    operationList.add(failedOperation2);
    operationList.add(operation);
    workflowInstance.setOperations(operationList);
  }

  @Test
  public void testDefaultBody() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, DEFAULT_TO);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, DEFAULT_CC);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, DEFAULT_BCC);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_CC}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_BCC}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("Test Media Package (3e7bb56d-2fcc-4efe-9f0e-d6e56422f557)", capturedBodyText.getValue());
  }

  @Test
  public void testTemplateInBodyText() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, DEFAULT_TO);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, DEFAULT_CC);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, DEFAULT_BCC);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_PROPERTY,
            "This is the media package: ${mediaPackage.identifier}");
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_HTML_PROPERTY,
        "<h1>This is the media package: ${mediaPackage.identifier}</h1>");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_CC}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_BCC}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
        capturedBodyText.getValue());
    Assertions.assertEquals("<h1>This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557</h1>",
        capturedBodyHTML.getValue());
  }

  @Test
  public void testTemplateInFile() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, DEFAULT_TO);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, DEFAULT_CC);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, DEFAULT_BCC);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_TEMPLATE_FILE_PROPERTY, "template1");
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_HTML_TEMPLATE_FILE_PROPERTY, "template1html");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_CC}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_BCC}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
        capturedBodyText.getValue());
    Assertions.assertEquals("<h1>This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557</h1>",
        capturedBodyHTML.getValue());
  }

  @Test
  public void testTemplateNotFound() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, DEFAULT_TO);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, DEFAULT_CC);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, DEFAULT_BCC);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_TEMPLATE_FILE_PROPERTY, "templateNotFound");

    operationHandler.start(workflowInstance, null);

    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_CC}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_BCC}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("TEMPLATE NOT FOUND!", capturedBodyText.getValue());
  }

  @Test
  public void testDestinationAsUserName() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, USER_NAME);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, USER_NAME);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, USER_NAME);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_PROPERTY,
            "This is the media package: ${mediaPackage.identifier}");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
        capturedBodyText.getValue());
  }

  @Test
  public void testManyDestinationEmails() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY,
            USER_NAME + "," + DEFAULT_BCC + " " + DEFAULT_CC);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, null);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, null);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_PROPERTY,
            "This is the media package: ${mediaPackage.identifier}");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO, DEFAULT_BCC, DEFAULT_CC}, capturedTo.getValue());
    Assertions.assertEquals(0, capturedCC.getValue().length);
    Assertions.assertEquals(0, capturedBCC.getValue().length);
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
        capturedBodyText.getValue());
  }

  @Test
  public void testUserNameIsAnEmail() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, USER_NAME_EMAIL);
    operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, USER_NAME_EMAIL);
    operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, USER_NAME_EMAIL);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
    operation.setConfiguration(EmailWorkflowOperationHandler.BODY_PROPERTY,
            "This is the media package: ${mediaPackage.identifier}");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

    Assertions.assertEquals(Action.CONTINUE, result.getAction());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedTo.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedCC.getValue());
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO}, capturedBCC.getValue());
    Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
    Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
        capturedBodyText.getValue());
  }

  @Test
  public void testUserNoEmail() throws Exception {
    assertThrows(WorkflowOperationException.class, () -> {
      operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, USER_NAME_NO_EMAIL);
      operation.setConfiguration(EmailWorkflowOperationHandler.CC_PROPERTY, USER_NAME_NO_EMAIL);
      operation.setConfiguration(EmailWorkflowOperationHandler.BCC_PROPERTY, USER_NAME_NO_EMAIL);
      operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, DEFAULT_SUBJECT);
      operation.setConfiguration(EmailWorkflowOperationHandler.BODY_PROPERTY,
          "This is the media package: ${mediaPackage.identifier}");

      WorkflowOperationResult result = operationHandler.start(workflowInstance, null);

      Assertions.assertEquals(Action.CONTINUE, result.getAction());
      Assertions.assertEquals(DEFAULT_TO, capturedTo.getValue());
      Assertions.assertEquals(DEFAULT_TO, capturedCC.getValue());
      Assertions.assertEquals(DEFAULT_TO, capturedBCC.getValue());
      Assertions.assertEquals(DEFAULT_SUBJECT, capturedSubject.getValue());
      Assertions.assertEquals("This is the media package: 3e7bb56d-2fcc-4efe-9f0e-d6e56422f557",
          capturedBodyText.getValue());
    });
  }

  @Test
  public void testSeparators() throws Exception {
    final String separator = "~|~";
    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, USER_NAME_EMAIL
        + separator + USER_NAME_EMAIL);
    operation.setConfiguration(EmailWorkflowOperationHandler.ADDRESS_SEPARATOR_PROPERTY, separator);

    operationHandler.start(workflowInstance, null);
    Assertions.assertArrayEquals(new String[] {DEFAULT_TO, DEFAULT_TO}, capturedTo.getValue());
  }

  @Test
  public void testNoRecipient() throws Exception {
    operation.setConfiguration(EmailWorkflowOperationHandler.SKIP_INVALID_ADDRESS_PROPERTY, "true");

    WorkflowOperationResult result = operationHandler.start(workflowInstance, null);
    Assertions.assertEquals(Action.SKIP, result.getAction());
  }

  @Test
  public void testRenderFailureFailsTheOperationNamingTheKey() throws Exception {
    EmailTemplateService failingTemplateService = EasyMock.createMock(EmailTemplateService.class);
    EasyMock.expect(failingTemplateService.applyTemplate(
            EasyMock.anyString(), EasyMock.eq("${missing}"), EasyMock.eq(workflowInstance)))
        .andThrow(new RuntimeException("Failed while processing the template"));
    EasyMock.replay(failingTemplateService);

    UserDirectoryService userDirectoryService = EasyMock.createNiceMock(UserDirectoryService.class);
    EasyMock.replay(userDirectoryService);

    EmailWorkflowOperationHandler handler = new EmailWorkflowOperationHandler();
    handler.setEmailTemplateService(failingTemplateService);
    handler.setUserDirectoryService(userDirectoryService);

    operation.setConfiguration(EmailWorkflowOperationHandler.TO_PROPERTY, DEFAULT_TO);
    operation.setConfiguration(EmailWorkflowOperationHandler.SUBJECT_PROPERTY, "${missing}");

    try {
      handler.start(workflowInstance, null);
      Assertions.fail("Expected a WorkflowOperationException");
    } catch (WorkflowOperationException e) {
      // The exception names the configuration key that failed to render
      Assertions.assertTrue(e.getMessage().contains(EmailWorkflowOperationHandler.SUBJECT_PROPERTY));
    }
  }

}
