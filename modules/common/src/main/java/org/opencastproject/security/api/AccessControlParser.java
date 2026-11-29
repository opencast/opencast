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

import static org.opencastproject.util.data.functions.Misc.chuck;

import org.opencastproject.util.XmlSafeParser;

import org.apache.commons.io.IOUtils;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.ContainerFactory;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Marshaller;
import javax.xml.bind.Unmarshaller;
import javax.xml.namespace.QName;

/**
 * Marshals and unmarshals {@link AccessControlList}s to/from XML.
 */
public final class AccessControlParser {
  /** Role constant used in JSON formatted access control entries */
  public static final String ROLE = "role";

  /** Action constant used in JSON formatted access control entries */
  public static final String ACTION = "action";

  /** Allow constant used in JSON formatted access control entries */
  public static final String ALLOW = "allow";

  /** ACL constant used in JSON formatted access control entries */
  public static final String ACL = "acl";

  /** ACE constant used in JSON formatted access control entries */
  public static final String ACE = "ace";

  /** Encoding expected from all inputs */
  public static final String ENCODING = "UTF-8";

  /** Namespace of the XML representation of access control lists */
  private static final String XML_NAMESPACE = "http://org.opencastproject.security";

  /** Root element of the XML representation of access control lists */
  private static final QName ACL_ELEMENT = new QName(XML_NAMESPACE, ACL);

  /** Namespace of XML namespace declarations, which show up as attributes in a DOM */
  private static final String XMLNS_NAMESPACE = "http://www.w3.org/2000/xmlns/";

  private static final JAXBContext jaxbContext;

  static {
    try {
      jaxbContext = JAXBContext.newInstance("org.opencastproject.security.api",
              AccessControlParser.class.getClassLoader());
    } catch (JAXBException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Disallow construction of this utility class.
   */
  private AccessControlParser() {
  }

  /**
   * Parses a string into an ACL.
   *
   * @param serializedForm
   *          the string containing the xml or json formatted access control list.
   * @return the access control list
   * @throws IOException
   *           if the encoding is invalid
   * @throws AccessControlParsingException
   *           if the format is invalid
   */
  public static AccessControlList parseAcl(String serializedForm) throws IOException, AccessControlParsingException {
    AccessControlList parsed = null;
    // Determine whether to parse this as XML or JSON
    if (serializedForm.startsWith("{")) {
      parsed = parseJson(serializedForm);
    } else {
      parsed = parseXml(IOUtils.toInputStream(serializedForm, ENCODING));
    }
    //Filter the parsed list of anything that's not an allow rule.  This matches the behaviour from the API endpoints.
    parsed = new AccessControlList(parsed.getEntries().stream().filter(AccessControlEntry::isAllow).toList());
    return parsed;
  }

  /**
   * Parses a string into an ACL, accepting nothing but the documented structure.
   * <p>
   * Unlike {@link #parseAcl(String)}, which is meant for reading ACLs Opencast serialized itself, this method is meant
   * for ACLs sent by clients. It rejects anything it does not fully understand instead of guessing:
   * <ul>
   *   <li>JSON must be an object with exactly one key {@code acl}, whose value is an object with at most the key
   *   {@code ace}. {@code ace} may be missing, {@code null}, a single entry or an array of entries. An entry may only
   *   contain {@code role} and {@code action} (both required, non-blank strings) and {@code allow} (optional boolean,
   *   defaults to {@code true}). Keys must not be repeated.</li>
   *   <li>XML must have the root element {@code acl} in the namespace {@code http://org.opencastproject.security}, may
   *   only contain {@code ace} elements, and each of those exactly one {@code role}, {@code action} and {@code allow}
   *   element. {@code allow} must be exactly {@code true} or {@code false}.</li>
   * </ul>
   * Role and action must not start or end with whitespace in either format. Such values are rejected rather than
   * stripped, so that the stored ACL is exactly what was sent.
   * An empty ACL must be stated explicitly, e.g. as {@code {"acl":{}}} or {@code {"acl":{"ace":[]}}}. Like
   * {@link #parseAcl(String)}, entries which do not allow an action are dropped.
   *
   * @param serializedForm
   *          the string containing the XML or JSON formatted access control list
   * @return the access control list
   * @throws AccessControlParsingException
   *           if the input is not a valid access control list. The message describes the problem.
   */
  public static AccessControlList parseAclStrict(String serializedForm) throws AccessControlParsingException {
    if (serializedForm == null) {
      throw new AccessControlParsingException("ACL is missing");
    }
    final String content = serializedForm.strip();
    final AccessControlList parsed;
    if (content.startsWith("{")) {
      parsed = parseJsonStrict(content);
    } else if (content.startsWith("<")) {
      parsed = parseXmlStrict(content);
    } else {
      throw new AccessControlParsingException("ACL is neither a JSON object nor XML");
    }
    return new AccessControlList(parsed.getEntries().stream().filter(AccessControlEntry::isAllow).toList());
  }

  /** Same like {@link #parseAcl(String)} but throws runtime exceptions in case of an error. */
  public static AccessControlList parseAclSilent(String serializedForm) {
    try {
      return parseAcl(serializedForm);
    } catch (Exception e) {
      return chuck(e);
    }
  }

  /**
   * Unmarshals an ACL from an xml input stream.
   *
   * @param in
   *          the xml input stream
   * @return the acl
   * @throws IOException
   *           if there is a problem unmarshaling the stream
   * @throws AccessControlParsingException
   *           if the format is invalid
   */
  public static AccessControlList parseAcl(InputStream in) throws IOException, AccessControlParsingException {
    return parseAcl(IOUtils.toString(in, ENCODING));
  }

  /**
   * Parses a JSON stream to an ACL.
   *
   * @param content
   *          the JSON stream
   * @return the access control list
   * @throws AccessControlParsingException
   *           if the json is not properly formatted
   */
  private static AccessControlList parseJson(String content) throws AccessControlParsingException {
    try {
      AccessControlList acl = new AccessControlList();
      JSONObject json = (JSONObject) new JSONParser().parse(content);
      JSONObject jsonAcl = (JSONObject) json.get(ACL);
      if (jsonAcl == null) {
        return acl;
      }
      Object jsonAceObj = jsonAcl.get(ACE);

      if (jsonAceObj == null) {
        return acl;
      }

      if (jsonAceObj instanceof JSONObject) {
        JSONObject jsonAce = (JSONObject) jsonAceObj;
        acl.getEntries().add(getAce(jsonAce));
      } else {
        JSONArray jsonAceArray = (JSONArray) jsonAceObj;
        for (Object element : jsonAceArray) {
          JSONObject jsonAce = (JSONObject) element;
          acl.getEntries().add(getAce(jsonAce));
        }
      }
      return acl;
    } catch (ParseException | ClassCastException e) {
      throw new AccessControlParsingException(e);
    }
  }

  private static AccessControlList parseJsonStrict(String content) throws AccessControlParsingException {
    final Object root;
    try {
      root = new JSONParser().parse(content, NO_DUPLICATE_KEYS);
    } catch (ParseException e) {
      throw new AccessControlParsingException("ACL is not valid JSON", e);
    } catch (DuplicateKeyException e) {
      throw new AccessControlParsingException("Duplicate key \"" + e.getMessage() + "\" in ACL");
    }
    final JSONObject json = requireJsonObject(root, "The ACL");
    requireOnlyKeys(json, "the top level of the ACL", ACL);
    if (json.get(ACL) == null) {
      throw new AccessControlParsingException("ACL has no \"acl\" object");
    }
    final JSONObject jsonAcl = requireJsonObject(json.get(ACL), "\"acl\"");
    requireOnlyKeys(jsonAcl, "\"acl\"", ACE);

    final AccessControlList acl = new AccessControlList();
    final Object jsonAces = jsonAcl.get(ACE);
    if (jsonAces instanceof JSONArray) {
      for (Object jsonAce : (JSONArray) jsonAces) {
        acl.getEntries().add(parseJsonAceStrict(requireJsonObject(jsonAce, "An entry of \"ace\"")));
      }
    } else if (jsonAces != null) {
      acl.getEntries().add(parseJsonAceStrict(requireJsonObject(jsonAces, "\"ace\"")));
    }
    return acl;
  }

  /** Thrown by {@link #NO_DUPLICATE_KEYS} if a JSON object contains a key more than once */
  private static final class DuplicateKeyException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    DuplicateKeyException(Object key) {
      super(String.valueOf(key));
    }
  }

  /** Creates JSON objects which reject repeated keys, which json-simple would otherwise silently overwrite */
  @SuppressWarnings({ "rawtypes", "unchecked" })
  private static final ContainerFactory NO_DUPLICATE_KEYS = new ContainerFactory() {
    @Override
    public Map createObjectContainer() {
      return new JSONObject() {
        private static final long serialVersionUID = 1L;

        @Override
        public Object put(Object key, Object value) {
          if (containsKey(key)) {
            throw new DuplicateKeyException(key);
          }
          return super.put(key, value);
        }
      };
    }

    @Override
    public List creatArrayContainer() {
      return new JSONArray();
    }
  };

  private static AccessControlEntry parseJsonAceStrict(JSONObject jsonAce) throws AccessControlParsingException {
    requireOnlyKeys(jsonAce, "an ACL entry", ROLE, ACTION, ALLOW);
    final String role = requireNonBlankString(jsonAce.get(ROLE), ROLE);
    final String action = requireNonBlankString(jsonAce.get(ACTION), ACTION);
    boolean allow = true;
    if (jsonAce.containsKey(ALLOW)) {
      if (!(jsonAce.get(ALLOW) instanceof Boolean)) {
        throw new AccessControlParsingException("\"allow\" of an ACL entry must be true or false");
      }
      allow = (Boolean) jsonAce.get(ALLOW);
    }
    return new AccessControlEntry(role, action, allow);
  }

  private static JSONObject requireJsonObject(Object value, String what) throws AccessControlParsingException {
    if (!(value instanceof JSONObject)) {
      throw new AccessControlParsingException(what + " must be a JSON object");
    }
    return (JSONObject) value;
  }

  private static void requireOnlyKeys(JSONObject json, String where, String... allowedKeys)
          throws AccessControlParsingException {
    final List<String> allowed = Arrays.asList(allowedKeys);
    for (Object key : json.keySet()) {
      if (!allowed.contains(key)) {
        throw new AccessControlParsingException("Unknown key \"" + key + "\" in " + where);
      }
    }
  }

  private static String requireNonBlankString(Object value, String key) throws AccessControlParsingException {
    if (!(value instanceof String) || ((String) value).isBlank()) {
      throw new AccessControlParsingException("\"" + key + "\" of an ACL entry must be a non-empty string");
    }
    final String string = (String) value;
    if (!string.equals(string.strip())) {
      throw new AccessControlParsingException("\"" + key + "\" of an ACL entry must not start or end with whitespace");
    }
    return string;
  }

  /**
   * Converts a JSON representation of an access control entry to an {@link AccessControlEntry}.
   *
   * @param jsonAce
   *          the json object
   * @return the access control entry
   */
  private static AccessControlEntry getAce(JSONObject jsonAce) {
    String role = (String) jsonAce.get(ROLE);
    String action = (String) jsonAce.get(ACTION);
    Boolean allow = (Boolean) jsonAce.getOrDefault(ALLOW, Boolean.TRUE);
    return new AccessControlEntry(role, action, allow);
  }

  /**
   * Parses an XML stream to an ACL.
   *
   * @param in
   *          the XML stream
   * @throws IOException
   *           if there is a problem unmarshaling the stream
   */
  private static AccessControlList parseXml(InputStream in) throws IOException, AccessControlParsingException {
    Unmarshaller unmarshaller;
    try {
      unmarshaller = jaxbContext.createUnmarshaller();
      return unmarshaller.unmarshal(XmlSafeParser.parse(in), AccessControlList.class).getValue();
    } catch (Exception e) {
      if (e instanceof IOException) {
        throw (IOException) e;
      } else {
        throw new AccessControlParsingException(e);
      }
    } finally {
      IOUtils.closeQuietly(in);
    }
  }

  private static AccessControlList parseXmlStrict(String content) throws AccessControlParsingException {
    final Document document;
    try {
      document = XmlSafeParser.parse(IOUtils.toInputStream(content, StandardCharsets.UTF_8));
    } catch (IOException | SAXException e) {
      throw new AccessControlParsingException("ACL is not valid XML", e);
    }
    final Element root = document.getDocumentElement();
    if (!isAclElement(root, ACL)) {
      throw new AccessControlParsingException("Unexpected root element " + elementName(root) + ", expected "
          + ACL_ELEMENT);
    }
    requireNoAttributes(root);
    final AccessControlList acl = new AccessControlList();
    for (Element ace : childElements(root, false)) {
      if (!isAclElement(ace, ACE)) {
        throw new AccessControlParsingException("Unexpected element " + elementName(ace) + " in " + ACL);
      }
      acl.getEntries().add(parseXmlAceStrict(ace));
    }
    return acl;
  }

  private static AccessControlEntry parseXmlAceStrict(Element ace) throws AccessControlParsingException {
    requireNoAttributes(ace);
    final Map<String, String> values = new HashMap<>();
    for (Element child : childElements(ace, false)) {
      final String name = child.getLocalName();
      if (!XML_NAMESPACE.equals(child.getNamespaceURI()) || !Arrays.asList(ROLE, ACTION, ALLOW).contains(name)) {
        throw new AccessControlParsingException("Unexpected element " + elementName(child) + " in " + ACE);
      }
      requireNoAttributes(child);
      if (!childElements(child, true).isEmpty()) {
        throw new AccessControlParsingException("Element " + name + " of an ACL entry must only contain text");
      }
      if (values.put(name, child.getTextContent()) != null) {
        throw new AccessControlParsingException("Duplicate element " + name + " in an ACL entry");
      }
    }
    final String role = requireNonBlankString(values.get(ROLE), ROLE);
    final String action = requireNonBlankString(values.get(ACTION), ACTION);
    final String allow = values.get(ALLOW);
    if (!"true".equals(allow) && !"false".equals(allow)) {
      throw new AccessControlParsingException("\"allow\" of an ACL entry must be true or false");
    }
    return new AccessControlEntry(role, action, Boolean.parseBoolean(allow));
  }

  private static boolean isAclElement(Element element, String localName) {
    return element != null && XML_NAMESPACE.equals(element.getNamespaceURI())
        && localName.equals(element.getLocalName());
  }

  private static String elementName(Element element) {
    return element.getNamespaceURI() == null
        ? element.getLocalName()
        : "{" + element.getNamespaceURI() + "}" + element.getLocalName();
  }

  /**
   * Returns the child elements of an element. Comments are ignored.
   *
   * @param textAllowed
   *          whether non-whitespace text is allowed in between. If not, such text is rejected.
   */
  private static List<Element> childElements(Element parent, boolean textAllowed)
          throws AccessControlParsingException {
    final List<Element> elements = new ArrayList<>();
    final NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      final Node child = children.item(i);
      if (child.getNodeType() == Node.ELEMENT_NODE) {
        elements.add((Element) child);
      } else if (!textAllowed && (child.getNodeType() == Node.TEXT_NODE
          || child.getNodeType() == Node.CDATA_SECTION_NODE) && !child.getTextContent().isBlank()) {
        throw new AccessControlParsingException("Unexpected text in " + parent.getLocalName());
      }
    }
    return elements;
  }

  private static void requireNoAttributes(Element element) throws AccessControlParsingException {
    final NamedNodeMap attributes = element.getAttributes();
    for (int i = 0; i < attributes.getLength(); i++) {
      final Node attribute = attributes.item(i);
      if (!XMLNS_NAMESPACE.equals(attribute.getNamespaceURI())) {
        throw new AccessControlParsingException("Unexpected attribute " + attribute.getNodeName() + " on "
            + element.getLocalName());
      }
    }
  }

  /**
   * Serializes an AccessControlList to its XML form.
   *
   * @param acl
   *          the access control list
   * @return the xml as a string
   * @throws IOException
   *           if there is a problem marshaling the xml
   */
  public static String toXml(AccessControlList acl) throws IOException {
    try {
      Marshaller marshaller = jaxbContext.createMarshaller();
      Writer writer = new StringWriter();
      marshaller.marshal(acl, writer);
      return writer.toString();
    } catch (JAXBException e) {
      throw new IOException(e);
    }
  }

  @SuppressWarnings("unchecked")
  public static String toJson(AccessControlList acl) throws IOException {
    JSONObject json = new JSONObject();
    JSONObject jsonAcl = new JSONObject();
    List<AccessControlEntry> entries = acl.getEntries();
    if (entries.size() > 0) {
      JSONArray jsonEntryArray = new JSONArray();
      jsonAcl.put(ACE, jsonEntryArray);
      for (AccessControlEntry entry : entries) {
        JSONObject jsonEntry = new JSONObject();
        jsonEntry.put(ACTION, entry.getAction());
        jsonEntry.put(ROLE, entry.getRole());
        jsonEntry.put(ALLOW, entry.isAllow());
        jsonEntryArray.add(jsonEntry);
      }
    }
    json.put(ACL, jsonAcl);
    return json.toJSONString();
  }

  public static String toJsonSilent(AccessControlList acl) {
    try {
      return toJson(acl);
    } catch (IOException e) {
      return chuck(e);
    }
  }

}
