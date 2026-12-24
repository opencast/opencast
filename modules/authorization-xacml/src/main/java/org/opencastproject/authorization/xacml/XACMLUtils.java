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

import org.opencastproject.mediapackage.MediaPackage;
import org.opencastproject.security.api.AccessControlEntry;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.util.XmlSafeParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Utility implementation for dealing with XACML data.
 * <p>
 * Opencast stores access control lists as XACML 2.0 policies of a fixed structure: a target naming the media
 * package, one rule per access control entry and a final rule denying everything else. This class writes and reads
 * exactly that structure. It does not implement XACML in general.
 */
public final class XACMLUtils {

  /** XACML 2.0 policy namespace */
  public static final String XACML_NAMESPACE = "urn:oasis:names:tc:xacml:2.0:policy:schema:os";
  /** XACML rule for combining policies */
  public static final String RULE_COMBINING_ALG
      = "urn:oasis:names:tc:xacml:1.0:rule-combining-algorithm:permit-overrides";
  /** XACML urn for actions */
  public static final String ACTION_IDENTIFIER = "urn:oasis:names:tc:xacml:1.0:action:action-id";
  /** XACML urn for resources */
  public static final String RESOURCE_IDENTIFIER = "urn:oasis:names:tc:xacml:1.0:resource:resource-id";
  /** XACML urn for subject */
  public static final String SUBJECT_IDENTIFIER = "urn:oasis:names:tc:xacml:1.0:subject:subject-id";
  /** XACML urn for roles */
  public static final String SUBJECT_ROLE_IDENTIFIER = "urn:oasis:names:tc:xacml:2.0:subject:role";
  /** XACML urn for string equality */
  public static final String XACML_STRING_EQUAL = "urn:oasis:names:tc:xacml:1.0:function:string-equal";
  /** XACML urn for string equality */
  public static final String XACML_STRING_IS_IN = "urn:oasis:names:tc:xacml:1.0:function:string-is-in";
  /** W3C String data type */
  public static final String W3C_STRING = "http://www.w3.org/2001/XMLSchema#string";
  /** The policy assertion issuer */
  public static final String ISSUER = "matterhorn";

  /** Identifier of the rule denying everything not explicitly permitted */
  private static final String DENY_RULE_ID = "DenyRule";

  /** Elements which may appear in a policy in place of a rule, but which Opencast does not support */
  private static final Set<String> RULE_ALTERNATIVES = Set.of(
      "CombinerParameters", "RuleCombinerParameters", "VariableDefinition");

  /** Elements of the XACML expression substitution group, which may form a condition */
  private static final Set<String> EXPRESSIONS = Set.of(
      "Apply", "AttributeValue", "SubjectAttributeDesignator", "ResourceAttributeDesignator",
      "ActionAttributeDesignator", "EnvironmentAttributeDesignator", "AttributeSelector", "Function",
      "VariableReference");

  /** The logging facility */
  private static final Logger logger = LoggerFactory.getLogger(XACMLUtils.class);

  /**
   * Private constructor to disable clients from instantiating this class.
   */
  private XACMLUtils() {
  }

  /**
   * Parses a XACML into an {@link AccessControlList}.
   * <p>
   * Only rules which follow the structure of those created by {@link #getXacml(MediaPackage, AccessControlList)} may be
   * successfully parsed. Elements Opencast does not use, like descriptions or obligations, are ignored.
   *
   * @param xacml
   *          the XACML to parse
   * @return the ACL, never {@code null}
   * @throws XACMLParsingException
   *           if parsing fails
   */
  public static AccessControlList parseXacml(InputStream xacml) throws XACMLParsingException {
    final Element policy;
    try {
      policy = XmlSafeParser.parse(xacml).getDocumentElement();
    } catch (IOException | SAXException | RuntimeException e) {
      throw new XACMLParsingException("XACML could not be parsed", e);
    }
    if (!isXacml(policy, "Policy")) {
      throw new XACMLParsingException("XACML could not be parsed: Root element " + policy.getTagName()
          + " is not a XACML 2.0 policy");
    }
    final String policyId = policy.getAttribute("PolicyId");

    final AccessControlList acl = new AccessControlList();
    for (Element element : childElements(policy)) {
      if (isXacml(element, "Rule")) {
        AccessControlEntry ace = parseRule(element, policyId);
        if (ace != null) {
          acl.getEntries().add(ace);
        }
      } else if (XACML_NAMESPACE.equals(element.getNamespaceURI())
          && RULE_ALTERNATIVES.contains(element.getLocalName())) {
        throw new XACMLParsingException("Element " + element.getLocalName() + " of policy " + policyId
            + " is not a rule");
      }
    }
    return acl;
  }

  /**
   * Parses a single rule into an access control entry.
   *
   * @param rule
   *          the rule element
   * @param policyId
   *          identifier of the policy, for error messages
   * @return the access control entry, or {@code null} for the global deny rule
   * @throws XACMLParsingException
   *           if the rule does not have the expected structure
   */
  private static AccessControlEntry parseRule(Element rule, String policyId) throws XACMLParsingException {
    final String ruleId = rule.getAttribute("RuleId");
    final Element target = firstChild(rule, "Target");
    if (target == null) {
      if (DENY_RULE_ID.equals(ruleId)) {
        logger.trace("Skipping global deny rule");
        return null;
      }
      throw new XACMLParsingException("Empty rule " + ruleId + " in policy " + policyId);
    }

    final Element actionMatch = firstChild(firstChild(firstChild(target, "Actions"), "Action"), "ActionMatch");
    final String action = textValue(firstChild(actionMatch, "AttributeValue"));
    if (action == null) {
      throw new XACMLParsingException("Rule " + ruleId + " of policy " + policyId + " could not be parsed: "
          + "No action found");
    }

    final Element apply = firstExpression(firstChild(rule, "Condition"));
    if (!isXacml(apply, "Apply")) {
      throw new XACMLParsingException("Rule " + ruleId + " of policy " + policyId + " could not be parsed: "
          + "Condition is not a function application");
    }
    Element roleValue = null;
    for (Element element : childElements(apply)) {
      if (isXacml(element, "AttributeValue")) {
        roleValue = element;
        break;
      }
    }
    if (roleValue == null) {
      throw new XACMLParsingException("Unable to find role in rule " + ruleId + " of policy " + policyId);
    }
    final String role = textValue(roleValue);
    if (role == null) {
      throw new XACMLParsingException("Rule " + ruleId + " of policy " + policyId + " could not be parsed: "
          + "Empty role");
    }

    final boolean allow;
    switch (rule.getAttribute("Effect")) {
      case "Permit":
        allow = true;
        break;
      case "Deny":
        allow = false;
        break;
      default:
        throw new XACMLParsingException("Rule " + ruleId + " of policy " + policyId + " has an invalid effect");
    }
    return new AccessControlEntry(role, action, allow);
  }

  /**
   * Builds an xml string containing the xacml for the mediapackage.
   *
   * @param mediapackage
   *          the mediapackage
   * @param accessControlList
   *          the tuples of roles to actions
   * @return the XACML policy
   */
  public static String getXacml(MediaPackage mediapackage, AccessControlList accessControlList) {
    final String mediaPackageId = mediapackage.getIdentifier().toString();
    final StringBuilder xml = new StringBuilder();
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
    xml.append("<Policy PolicyId=\"").append(escape(mediaPackageId, true))
        .append("\" Version=\"2.0\" RuleCombiningAlgId=\"").append(RULE_COMBINING_ALG)
        .append("\" xmlns=\"").append(XACML_NAMESPACE).append("\">");

    // The policy applies to the media package
    xml.append("<Target><Resources><Resource>");
    appendMatch(xml, "ResourceMatch", "ResourceAttributeDesignator", RESOURCE_IDENTIFIER, mediaPackageId);
    xml.append("</Resource></Resources></Target>");

    // One rule for each entry
    for (AccessControlEntry ace : accessControlList.getEntries()) {
      final boolean allow = ace.isAllow();
      final String ruleId = ace.getRole() + "_" + ace.getAction() + (allow ? "_Permit" : "_Deny");
      xml.append("<Rule RuleId=\"").append(escape(ruleId, true))
          .append("\" Effect=\"").append(allow ? "Permit" : "Deny").append("\">");
      xml.append("<Target><Actions><Action>");
      appendMatch(xml, "ActionMatch", "ActionAttributeDesignator", ACTION_IDENTIFIER, ace.getAction());
      xml.append("</Action></Actions></Target>");
      xml.append("<Condition><Apply FunctionId=\"").append(XACML_STRING_IS_IN).append("\">");
      appendStringValue(xml, ace.getRole());
      xml.append("<SubjectAttributeDesignator AttributeId=\"").append(SUBJECT_ROLE_IDENTIFIER)
          .append("\" DataType=\"").append(W3C_STRING).append("\"/>");
      xml.append("</Apply></Condition></Rule>");
    }

    // Deny everything else
    xml.append("<Rule RuleId=\"").append(DENY_RULE_ID).append("\" Effect=\"Deny\"/>");
    xml.append("</Policy>");
    return xml.toString();
  }

  /**
   * Appends a string equality match of an attribute against a value.
   */
  private static void appendMatch(StringBuilder xml, String match, String designator, String attributeId,
          String value) {
    xml.append('<').append(match).append(" MatchId=\"").append(XACML_STRING_EQUAL).append("\">");
    appendStringValue(xml, value);
    xml.append('<').append(designator).append(" AttributeId=\"").append(attributeId)
        .append("\" DataType=\"").append(W3C_STRING).append("\"/>");
    xml.append("</").append(match).append('>');
  }

  /**
   * Appends an attribute value of type string.
   */
  private static void appendStringValue(StringBuilder xml, String value) {
    xml.append("<AttributeValue DataType=\"").append(W3C_STRING).append("\">")
        .append(escape(value, false))
        .append("</AttributeValue>");
  }

  /**
   * Escapes a string for use in XML. This produces the same output as the JAXB implementation previously used to
   * create these policies, so that the policies for a given access control list do not change.
   *
   * @param value
   *          the string to escape
   * @param attribute
   *          whether the string is used as attribute value instead of as text content
   * @return the escaped string
   */
  private static String escape(String value, boolean attribute) {
    final StringBuilder escaped = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      final char c = value.charAt(i);
      switch (c) {
        case '&':
          escaped.append("&amp;");
          break;
        case '<':
          escaped.append("&lt;");
          break;
        case '>':
          escaped.append("&gt;");
          break;
        case '\r':
          escaped.append("&#13;");
          break;
        case '"':
          escaped.append(attribute ? "&quot;" : "\"");
          break;
        case '\n':
          escaped.append(attribute ? "&#10;" : "\n");
          break;
        default:
          escaped.append(c);
      }
    }
    return escaped.toString();
  }

  /**
   * Checks whether a node is a XACML element with the given local name.
   */
  private static boolean isXacml(Node node, String localName) {
    return node != null
        && node.getNodeType() == Node.ELEMENT_NODE
        && XACML_NAMESPACE.equals(node.getNamespaceURI())
        && localName.equals(node.getLocalName());
  }

  /**
   * Returns the child elements of an element.
   */
  private static List<Element> childElements(Element parent) {
    final List<Element> children = new ArrayList<>();
    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node.getNodeType() == Node.ELEMENT_NODE) {
        children.add((Element) node);
      }
    }
    return children;
  }

  /**
   * Returns the first XACML child element with the given name.
   *
   * @return the element, or {@code null} if there is none or if {@code parent} is {@code null}
   */
  private static Element firstChild(Element parent, String localName) {
    if (parent == null) {
      return null;
    }
    for (Element element : childElements(parent)) {
      if (isXacml(element, localName)) {
        return element;
      }
    }
    return null;
  }

  /**
   * Returns the first XACML expression within an element.
   *
   * @return the expression, or {@code null} if there is none or if {@code parent} is {@code null}
   */
  private static Element firstExpression(Element parent) {
    if (parent == null) {
      return null;
    }
    for (Element element : childElements(parent)) {
      if (XACML_NAMESPACE.equals(element.getNamespaceURI()) && EXPRESSIONS.contains(element.getLocalName())) {
        return element;
      }
    }
    return null;
  }

  /**
   * Returns the text an element starts with, up to its first child element. Comments are skipped.
   *
   * @return the text, or {@code null} if the element is {@code null} or does not start with text
   */
  private static String textValue(Element element) {
    if (element == null) {
      return null;
    }
    final StringBuilder text = new StringBuilder();
    for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
        text.append(node.getNodeValue());
      } else if (node.getNodeType() == Node.ELEMENT_NODE) {
        break;
      }
    }
    return text.length() == 0 ? null : text.toString();
  }

}
