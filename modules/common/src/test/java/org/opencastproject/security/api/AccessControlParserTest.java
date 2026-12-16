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

package org.opencastproject.security.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;


/**
 * Tests JAXB un/marshalling of acces control lists
 */
public class AccessControlParserTest {

  /**  The acl to test */
  private AccessControlList acl = null;

  @BeforeEach
  public void setUp() throws Exception {
    // Construct an ACL with 100 entries
    acl = new AccessControlList();
    List<AccessControlEntry> entries = acl.getEntries();
    for (int i = 0; i < 10; i++) {
      for (int j = 0; j < 10; j++) {
        entries.add(new AccessControlEntry(Integer.toString(i), Integer.toString(j), (i + j % 2 == 0)));
      }
    }
  }

  @AfterEach
  public void tearDown() throws Exception {
    acl = null;
  }

  @Test
  public void testXmlParsing() throws Exception {
    // Get the acl as an xml string
    String xml = AccessControlParser.toXml(acl);

    // Now convert back to an acl and confirm that the roles, etc are as expected
    AccessControlList aclAfterMarshaling = AccessControlParser.parseAcl(xml);
    for (AccessControlEntry entry : aclAfterMarshaling.getEntries()) {
      int role = Integer.parseInt(entry.getRole());
      int action = Integer.parseInt(entry.getAction());
      boolean allowed = entry.isAllow();
      Assertions.assertEquals(allowed, role + action % 2 == 0);
    }
  }

  @Test
  public void testJsonParsing() throws Exception {
    // Get the acl as a JSON string
    String json = AccessControlParser.toJson(acl);

    // Now convert back to an acl and confirm that the roles, etc are as expected
    // Now convert back to an acl and confirm that the roles, etc are as expected
    AccessControlList aclAfterMarshaling = AccessControlParser.parseAcl(json);
    for (AccessControlEntry entry : aclAfterMarshaling.getEntries()) {
      int role = Integer.parseInt(entry.getRole());
      int action = Integer.parseInt(entry.getAction());
      boolean allowed = entry.isAllow();
      Assertions.assertEquals(allowed, role + action % 2 == 0);
    }
  }

  @Test
  public void testDenyRuleParsing() throws Exception {
    AccessControlEntry denyRule = new AccessControlEntry("ANY", "READ", false);
    AccessControlList deny = new AccessControlList(denyRule);

    acl.merge(deny);

    //Ensure that after the merge the deny rule is still present
    Assertions.assertTrue(acl.getEntries().contains(denyRule));

    String json = AccessControlParser.toJson(acl);
    AccessControlList jsonAfter =  AccessControlParser.parseAcl(json);
    Assertions.assertFalse(jsonAfter.getEntries().stream().anyMatch(e -> e.getAction().equals("DENY")));

    String xml = AccessControlParser.toXml(acl);
    AccessControlList xmlAfter =  AccessControlParser.parseAcl(json);
    Assertions.assertFalse(xmlAfter.getEntries().stream().anyMatch(e -> e.getAction().equals("DENY")));
  }

  private static final String NS = "http://org.opencastproject.security";

  private static final AccessControlList READ_ACL = new AccessControlList(
      new AccessControlEntry("ROLE_X", "read", true));

  @Test
  public void testParseJsonWithWrongTypesThrowsParsingException() throws Exception {
    String[] inputs = { "{\"acl\":\"x\"}", "{\"acl\":[]}", "{\"acl\":{\"ace\":[{\"role\":\"X\",\"allow\":\"y\"}]}}" };
    for (String input : inputs) {
      try {
        AccessControlParser.parseAcl(input);
        Assertions.fail("Expected parsing to fail for " + input);
      } catch (AccessControlParsingException e) {
        // expected
      }
    }
  }

  @Test
  public void testParseAclStaysTolerantForStoredData() throws Exception {
    // toJson writes entries with missing values as null. Data like this may already be stored and must stay readable.
    AccessControlList acl = AccessControlParser.parseAcl(
        AccessControlParser.toJson(new AccessControlList(new AccessControlEntry("ROLE_X", null, true))));
    Assertions.assertEquals(1, acl.getEntries().size());
    Assertions.assertNull(acl.getEntries().get(0).getAction());

    Assertions.assertTrue(AccessControlParser.parseAcl("{}").getEntries().isEmpty());
    Assertions.assertTrue(AccessControlParser.parseAcl("{\"acl\":{\"ace\":[]},\"other\":1}").getEntries().isEmpty());
  }

  @Test
  public void testParseAclStrictAcceptsValidJson() throws Exception {
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict(
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read\",\"allow\":true}]}}"));
    // allow defaults to true
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict(
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read\"}]}}"));
    // single entry instead of array, surrounding whitespace
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict(
        "\n {\"acl\":{\"ace\":{\"role\":\"ROLE_X\",\"action\":\"read\"}}} \n"));
    // deny entries are dropped like in parseAcl
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict("{\"acl\":{\"ace\":["
        + "{\"role\":\"ROLE_X\",\"action\":\"read\"},{\"role\":\"ROLE_Y\",\"action\":\"read\",\"allow\":false}]}}"));
    // round trip
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict(AccessControlParser.toJson(READ_ACL)));
  }

  @Test
  public void testParseAclStrictAcceptsExplicitlyEmptyAcl() throws Exception {
    String[] inputs = {
        "{\"acl\":{}}",
        "{\"acl\":{\"ace\":[]}}",
        "{\"acl\":{\"ace\":null}}",
        AccessControlParser.toJson(new AccessControlList()),
        AccessControlParser.toXml(new AccessControlList()),
    };
    for (String input : inputs) {
      Assertions.assertTrue(AccessControlParser.parseAclStrict(input).getEntries().isEmpty(), input);
    }
  }

  @Test
  public void testParseAclStrictRejectsInvalidJson() {
    String[] inputs = {
        "",
        "hello",
        "[{\"allow\":true,\"action\":\"read\",\"role\":\"ROLE_X\"}]",
        "{",
        "{}",
        "{\"acl\":null}",
        "{\"acl\":[]}",
        "{\"acl\":\"x\"}",
        "{\"acl\":{\"ace\":[]},\"other\":\"foo\"}",
        "{\"acl\":{\"ace\":[],\"other\":\"foo\"}}",
        "{\"acl\":{\"ace\":\"x\"}}",
        "{\"acl\":{\"ace\":[\"x\"]}}",
        "{\"acl\":{\"ace\":[null]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\"}]}}",
        "{\"acl\":{\"ace\":[{\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"\",\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\" \",\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":1,\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":null}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read\",\"allow\":\"true\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read\",\"allow\":null}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"write\",\"alow\":false}]}}",
        // surrounding whitespace is rejected, not stripped
        "{\"acl\":{\"ace\":[{\"role\":\" ROLE_X\",\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\\n\",\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_X\",\"action\":\"read \"}]}}",
        // repeated keys are rejected on every level
        "{\"acl\":{\"ace\":[{\"role\":\"ROLE_A\",\"role\":\"ROLE_B\",\"action\":\"read\"}]}}",
        "{\"acl\":{\"ace\":[]},\"acl\":{\"ace\":[]}}",
        "{\"acl\":{\"ace\":[],\"ace\":[]}}",
    };
    for (String input : inputs) {
      assertStrictParsingFails(input);
    }
  }

  @Test
  public void testParseAclStrictAcceptsValidXml() throws Exception {
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict(AccessControlParser.toXml(READ_ACL)));
    Assertions.assertEquals(READ_ACL, AccessControlParser.parseAclStrict("<?xml version=\"1.0\"?>\n"
        + "<x:acl xmlns:x=\"" + NS + "\">\n  <!-- comment -->\n  <x:ace>\n    <x:role>ROLE_X</x:role>\n"
        + "    <x:action>read</x:action>\n    <x:allow>true</x:allow>\n  </x:ace>\n</x:acl>"));
  }

  @Test
  public void testParseAclStrictRejectsInvalidXml() {
    String ace = "<role>ROLE_X</role><action>read</action><allow>true</allow>";
    String[] inputs = {
        "<acl",
        "<foo/>",
        "<acl/>",
        "<Policy xmlns=\"urn:oasis:names:tc:xacml:2.0:policy:schema:os\"/>",
        "<acl xmlns=\"" + NS + "\" other=\"x\"><ace>" + ace + "</ace></acl>",
        "<acl xmlns=\"" + NS + "\"><foo/><ace>" + ace + "</ace></acl>",
        "<acl xmlns=\"" + NS + "\">text<ace>" + ace + "</ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace>" + ace + "<foo/></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace>" + ace + "<role>ROLE_Y</role></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role>ROLE_X</role><action>read</action></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role>ROLE_X</role><action>read</action><allow>maybe</allow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role>ROLE_X</role><action>read</action><alow>true</alow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role/><action>read</action><allow>true</allow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role><x/></role><action>read</action><allow>true</allow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role xmlns=\"urn:other\">ROLE_X</role><action>read</action>"
            + "<allow>true</allow></ace></acl>",
        // surrounding whitespace is rejected, not stripped
        "<acl xmlns=\"" + NS + "\"><ace><role>\n  ROLE_X\n</role><action>read</action><allow>true</allow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role>ROLE_X</role><action> read</action><allow>true</allow></ace></acl>",
        "<acl xmlns=\"" + NS + "\"><ace><role>ROLE_X</role><action>read</action><allow> true </allow></ace></acl>",
    };
    for (String input : inputs) {
      assertStrictParsingFails(input);
    }
  }

  private static void assertStrictParsingFails(String input) {
    try {
      AccessControlList acl = AccessControlParser.parseAclStrict(input);
      Assertions.fail("Expected strict parsing to fail for " + input + " but got " + acl.getEntries());
    } catch (AccessControlParsingException e) {
      Assertions.assertNotNull(e.getMessage());
    }
  }

}
