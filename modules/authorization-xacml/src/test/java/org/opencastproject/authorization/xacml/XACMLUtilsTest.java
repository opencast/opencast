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

package org.opencastproject.authorization.xacml;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.xmlmatchers.XmlMatchers.isEquivalentTo;
import static org.xmlmatchers.transform.XmlConverters.the;

import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.mediapackage.MediaPackageBuilderFactory;
import org.opencastproject.mediapackage.identifier.IdImpl;
import org.opencastproject.security.api.AccessControlEntry;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.AccessControlParser;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Unit tests for class {@link XACMLUtils}
 */
public class XACMLUtilsTest {

  private static final String MP_IDENTIFIER = "mediapackage-1";

  private String xacml;
  private AccessControlList acl;
  private MediaPackage mp;

  @BeforeEach
  public void setUp() throws Exception {
    xacml = IOUtils.toString(this.getClass().getResourceAsStream("/xacml.xml"), StandardCharsets.UTF_8);
    acl = AccessControlParser.parseAcl(this.getClass().getResourceAsStream("/acl.xml"));
    mp = MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew(new IdImpl(MP_IDENTIFIER));
  }

  /**
   * Unit test for method {@link XACMLUtils#getXacml(MediaPackage, AccessControlList)}
   */
  @Test
  public void testGetXacml() throws Exception {
    String newXacml = XACMLUtils.getXacml(mp, acl);
    assertThat(the(xacml), isEquivalentTo(the(newXacml)));
  }

  /**
   * Unit test for method {@link XACMLUtils#parseXacml(java.io.InputStream)}
   */
  @Test
  public void testParseXacml() throws Exception {
    assertEquals(
        acl.getEntries(),
        XACMLUtils.parseXacml(this.getClass().getResourceAsStream("/xacml.xml")).getEntries()
    );
  }

  /**
   * The generated policies must not change, not even in their serialization. The reference file was created by the
   * JAXB based implementation used up to Opencast 21.
   */
  @Test
  public void testGetXacmlIsStable() throws Exception {
    String expected = IOUtils.toString(this.getClass().getResourceAsStream("/xacml-special-characters.xml"),
        StandardCharsets.UTF_8).stripTrailing();
    assertEquals(expected, XACMLUtils.getXacml(specialMediaPackage(), specialAcl()));
  }

  @Test
  public void testRoundTripWithSpecialCharacters() throws Exception {
    String xacml = XACMLUtils.getXacml(specialMediaPackage(), specialAcl());
    assertEquals(specialAcl().getEntries(), parse(xacml).getEntries());
  }

  @Test
  public void testEmptyAcl() throws Exception {
    String xacml = XACMLUtils.getXacml(mp, new AccessControlList());
    assertTrue(parse(xacml).getEntries().isEmpty());
    assertTrue(parse(policy("")).getEntries().isEmpty());
  }

  @Test
  public void testParseKeepsValuesAsTheyAre() throws Exception {
    assertEquals(
        List.of(new AccessControlEntry(" ROLE_<A>\"☃ ", " r&d ", false)),
        parse(policy(rule("Deny", " r&amp;d ", " ROLE_&lt;A&gt;&quot;&#x2603; "))).getEntries());
    assertEquals(
        List.of(new AccessControlEntry("ROLE_A", "read", true)),
        parse(policy(rule("Permit", "<![CDATA[re]]>ad", "RO<!-- comment -->LE_A"))).getEntries());
  }

  @Test
  public void testParseIgnoresUnusedElements() throws Exception {
    String rule = rule("Permit", "read", "ROLE_A")
        .replace("<Target>", "<Description>description</Description><Target>")
        .replace("<Condition>", "<Unknown/><o:Other xmlns:o=\"urn:other\"/><Condition>");
    String xacml = policy("<Description>description</Description>" + rule
        + "<Obligations><Obligation ObligationId=\"o\" FulfillOn=\"Permit\"/></Obligations>");
    assertEquals(List.of(new AccessControlEntry("ROLE_A", "read", true)), parse(xacml).getEntries());
  }

  /**
   * The first action match counts. The role is the first attribute value directly within the condition's function
   * application.
   */
  @Test
  public void testParseUsesFirstMatch() throws Exception {
    String firstActionMatch = "<ActionMatch MatchId=\"m\"><AttributeValue DataType=\"s\">first</AttributeValue>"
        + "<ActionAttributeDesignator AttributeId=\"a\" DataType=\"s\"/></ActionMatch>";
    String beforeRole = "<Apply FunctionId=\"f\"><AttributeValue DataType=\"s\">NESTED</AttributeValue></Apply>"
        + "<SubjectAttributeDesignator AttributeId=\"s\" DataType=\"s\"/>";
    String rule = rule("Permit", "read", "ROLE_A")
        .replace("<Action>", "<Action>" + firstActionMatch)
        .replaceFirst("(<Apply [^>]*>)", "$1" + beforeRole);
    assertEquals(List.of(new AccessControlEntry("ROLE_A", "first", true)), parse(policy(rule)).getEntries());
  }

  @Test
  public void testParseRejectsInvalidPolicies() {
    String valid = rule("Permit", "read", "ROLE_A");
    List<String> invalid = List.of(
        "not xml",
        policy(valid).replace("policy:schema:os", "policy:schema:other"),
        policy(valid).replace(" xmlns=\"" + XACMLUtils.XACML_NAMESPACE + "\"", ""),
        "<!DOCTYPE Policy [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>" + policy(valid),
        policy("<Rule RuleId=\"Other\" Effect=\"Deny\"/>"),
        policy("<VariableDefinition VariableId=\"v\"/>" + valid),
        policy(valid.replace("Effect=\"Permit\"", "Effect=\"Maybe\"")),
        policy(valid.replaceAll("<Condition>.*</Condition>", "")),
        policy(valid.replaceAll("<Target>.*</Target>", "<Target/>")),
        policy(valid.replaceAll("<Apply [^>]*>(.*)</Apply>", "$1")),
        policy(valid.replace(">ROLE_A<", "><")),
        policy(valid.replace(">read<", "><")),
        policy(valid.replaceAll("<AttributeValue [^>]*>ROLE_A</AttributeValue>", "")));
    for (String xacml : invalid) {
      assertThrows(XACMLParsingException.class, () -> parse(xacml), xacml);
    }
  }

  private static MediaPackage specialMediaPackage() throws Exception {
    return MediaPackageBuilderFactory.newInstance().newMediaPackageBuilder().createNew(new IdImpl("mp:(1);x.y"));
  }

  private static AccessControlList specialAcl() {
    return new AccessControlList(
        new AccessControlEntry("ROLE_A&B<C>\"'", "read", false),
        new AccessControlEntry("ROLE_ÄÖÜ_☃", "write_annotation", true),
        new AccessControlEntry(" ROLE X ", " act ", true),
        new AccessControlEntry("ROLE_\t\nNL", "]]>", false),
        new AccessControlEntry("CR\rROLE", "x\ry", true));
  }

  private static AccessControlList parse(String xacml) throws XACMLParsingException {
    return XACMLUtils.parseXacml(new ByteArrayInputStream(xacml.getBytes(StandardCharsets.UTF_8)));
  }

  private static String policy(String rules) {
    return "<Policy PolicyId=\"p\" RuleCombiningAlgId=\"" + XACMLUtils.RULE_COMBINING_ALG + "\" Version=\"2.0\""
        + " xmlns=\"" + XACMLUtils.XACML_NAMESPACE + "\"><Target/>" + rules
        + "<Rule RuleId=\"DenyRule\" Effect=\"Deny\"/></Policy>";
  }

  private static String rule(String effect, String action, String role) {
    return "<Rule RuleId=\"r\" Effect=\"" + effect + "\"><Target><Actions><Action>"
        + "<ActionMatch MatchId=\"" + XACMLUtils.XACML_STRING_EQUAL + "\">"
        + "<AttributeValue DataType=\"" + XACMLUtils.W3C_STRING + "\">" + action + "</AttributeValue>"
        + "<ActionAttributeDesignator AttributeId=\"" + XACMLUtils.ACTION_IDENTIFIER + "\" DataType=\""
        + XACMLUtils.W3C_STRING + "\"/></ActionMatch></Action></Actions></Target>"
        + "<Condition><Apply FunctionId=\"" + XACMLUtils.XACML_STRING_IS_IN + "\">"
        + "<AttributeValue DataType=\"" + XACMLUtils.W3C_STRING + "\">" + role + "</AttributeValue>"
        + "<SubjectAttributeDesignator AttributeId=\"" + XACMLUtils.SUBJECT_ROLE_IDENTIFIER + "\" DataType=\""
        + XACMLUtils.W3C_STRING + "\"/></Apply></Condition></Rule>";
  }

}
