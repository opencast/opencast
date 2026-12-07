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

package org.opencastproject.email.template.impl;

import org.opencastproject.job.api.Incident;
import org.opencastproject.mediapackage.EName;
import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilder;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.metadata.dublincore.DublinCore;
import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.metadata.dublincore.DublinCores;
import org.opencastproject.util.data.Tuple;
import org.opencastproject.workflow.api.WorkflowDefinitionImpl;
import org.opencastproject.workflow.api.WorkflowInstance;
import org.opencastproject.workflow.api.WorkflowInstance.WorkflowState;
import org.opencastproject.workflow.api.WorkflowOperationInstance;
import org.opencastproject.workflow.api.WorkflowOperationInstance.OperationState;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

public class EmailDataTest {

  private WorkflowInstance workflowInstance;
  private MediaPackage mp;
  private final HashMap<String, HashMap<String, String>> catalogs = new HashMap<String, HashMap<String, String>>();
  private WorkflowOperationInstance failedOperation;
  private Incident incident1;
  private Incident incident2;
  private List<Incident> incidents;
  private URI uriMP;
  private Map<String, String> orgProperties;

  @BeforeEach
  public void setUp() throws Exception {
    MediaPackageBuilder builder = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder();

    uriMP = EmailDataTest.class.getResource("/email_mediapackage.xml").toURI();
    mp = builder.loadFromXml(uriMP.toURL().openStream());

    URI episodeURI = EmailDataTest.class.getResource("/episode_dublincore.xml").toURI();
    URI seriesURI = EmailDataTest.class.getResource("/series_dublincore.xml").toURI();

    DublinCoreCatalog episodeDc = DublinCores.read(episodeURI.toURL().openStream());
    catalogs.put("episode", buildCatalogHash(episodeDc));

    DublinCoreCatalog seriesDc = DublinCores.read(seriesURI.toURL().openStream());
    catalogs.put("series", buildCatalogHash(seriesDc));

    WorkflowDefinitionImpl def = new WorkflowDefinitionImpl();
    def.setId("wfdef");
    Map<String, String> props = new HashMap<>();
    props.put("emailAddress", "user@domain.com");

    // Create some incidents
    incident1 = EasyMock.createNiceMock(Incident.class);
    List<Tuple<String, String>> details = new LinkedList<>();
    Tuple<String, String> detail = new Tuple<>("detail-type", "error in operation1");
    details.add(detail);
    EasyMock.expect(incident1.getDetails()).andReturn(details);

    incident2 = EasyMock.createNiceMock(Incident.class);
    details = new LinkedList<>();
    detail = new Tuple<>("detail-type", "error in operation2");
    details.add(detail);
    EasyMock.expect(incident2.getDetails()).andReturn(details);

    // Link the incident and the subtree
    incidents = new LinkedList<>();
    incidents.add(incident1);
    incidents.add(incident2);

    workflowInstance = new WorkflowInstance(def, null, null, null, props);
    workflowInstance.setId(1);
    workflowInstance.setState(WorkflowState.RUNNING);
    workflowInstance.setMediaPackage(mp);

    failedOperation = new WorkflowOperationInstance("operation1", OperationState.FAILED);

    orgProperties = new HashMap<>();
    orgProperties.put("org.opencastproject.engage.ui.url", "http://engage.my.edu");

    WorkflowOperationInstance operation = new WorkflowOperationInstance("email", OperationState.RUNNING);
    List<WorkflowOperationInstance> operationList = new ArrayList<>();
    operationList.add(failedOperation);
    operationList.add(operation);
    workflowInstance.setOperations(operationList);

    EasyMock.replay(incident1, incident2);
  }

  private HashMap<String, String> buildCatalogHash(DublinCoreCatalog dc) {
    HashMap<String, String> catalogHash = new HashMap<String, String>();
    for (EName ename : dc.getProperties()) {
      String name = ename.getLocalName();
      catalogHash.put(name,
              dc.getAsText(ename, DublinCore.LANGUAGE_ANY, EmailTemplateServiceImpl.DEFAULT_DELIMITER_FOR_MULTIPLE));
    }
    return catalogHash;
  }

  @Test
  public void testToMap() throws Exception {
    EmailData emailData = new EmailData("data1", workflowInstance, catalogs, failedOperation, incidents, orgProperties);

    Map<String, Object> map = emailData.toMap();

    Object catalogs = map.get("catalogs");
    Assertions.assertNotNull(catalogs);
    Assertions.assertTrue(catalogs instanceof HashMap);

    Object catalogHash = ((HashMap) catalogs).get("episode");
    Assertions.assertNotNull(catalogHash);
    Assertions.assertTrue(catalogHash instanceof HashMap);
    Assertions.assertEquals("Test Media Package", ((HashMap) catalogHash).get("title"));

    catalogHash = ((HashMap) catalogs).get("series");
    Assertions.assertNotNull(catalogHash);
    Assertions.assertTrue(catalogHash instanceof HashMap);
    Assertions.assertEquals("20140119997", ((HashMap) catalogHash).get("identifier"));

    Object mp = map.get("mediaPackage");
    Assertions.assertNotNull(mp);
    Assertions.assertTrue(mp instanceof MediaPackage);
    Assertions.assertEquals("Test Media Package", ((MediaPackage) mp).getTitle());

    Object wf = map.get("workflow");
    Assertions.assertNotNull(wf);
    Assertions.assertTrue(wf instanceof WorkflowInstance);
    Assertions.assertEquals(1, ((WorkflowInstance) wf).getId());

    Object wfConf = map.get("workflowConfig");
    Assertions.assertNotNull(wfConf);
    Assertions.assertTrue(wfConf instanceof Map);
    Assertions.assertEquals("user@domain.com", ((Map) wfConf).get("emailAddress"));

    Object op = map.get("failedOperation");
    Assertions.assertNotNull(op);
    Assertions.assertTrue(op instanceof WorkflowOperationInstance);
    Assertions.assertEquals("operation1", ((WorkflowOperationInstance) op).getTemplate());

    Object inc = map.get("incident");
    Assertions.assertNotNull(inc);
    Assertions.assertTrue(inc instanceof List);
    Assertions.assertEquals(2, ((List) inc).size());
    Assertions.assertTrue(((List) inc).contains(incident1));
    Assertions.assertTrue(((List) inc).contains(incident2));

    Object orgProp = map.get("organization");
    Assertions.assertNotNull(orgProp);
    Assertions.assertTrue(orgProp instanceof Map);
    Assertions.assertEquals("http://engage.my.edu", ((Map) orgProp).get("org.opencastproject.engage.ui.url"));

    Object customProp = map.get("emailAddress");
    Assertions.assertEquals("user@domain.com", customProp);

    Object orgPropKey = map.get("org_org_opencastproject_engage_ui_url");
    Assertions.assertEquals("http://engage.my.edu", orgPropKey);

    // The dotted form documented in the workflow configuration guide: ${org_org.opencastproject.engage.ui.url}
    Object nestedOrg = map.get("org_org");
    Assertions.assertTrue(nestedOrg instanceof Map);
    Object nestedOpencastproject = ((Map) nestedOrg).get("opencastproject");
    Assertions.assertTrue(nestedOpencastproject instanceof Map);
    Object nestedEngage = ((Map) nestedOpencastproject).get("engage");
    Assertions.assertTrue(nestedEngage instanceof Map);
    Object nestedUi = ((Map) nestedEngage).get("ui");
    Assertions.assertTrue(nestedUi instanceof Map);
    Assertions.assertEquals("http://engage.my.edu", ((Map) nestedUi).get("url"));
  }

  @Test
  public void testToMapWithCollidingWorkflowProperty() throws Exception {
    // A workflow property whose name collides with a canonical data model key and with an
    // organization property
    workflowInstance.setConfiguration("mediaPackage", "should-not-win");
    orgProperties.put("transcriber", "org-value");
    workflowInstance.setConfiguration("org_transcriber", "wf-value");

    EmailData emailData = new EmailData("data1", workflowInstance, catalogs, failedOperation, incidents, orgProperties);
    Map<String, Object> map = emailData.toMap();

    // The canonical data model entry takes precedence over the workflow property
    Assertions.assertTrue(map.get("mediaPackage") instanceof MediaPackage);
    Assertions.assertEquals(mp, map.get("mediaPackage"));
    // The workflow property takes precedence over the organization property with the same name
    Assertions.assertEquals("wf-value", map.get("org_transcriber"));
  }

}
