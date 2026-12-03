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

package org.opencastproject.workspace.impl;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.expect;

import org.opencastproject.security.api.Organization;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.security.api.TrustedHttpClientException;
import org.opencastproject.serviceregistry.api.HostRegistration;
import org.opencastproject.serviceregistry.api.ServiceRegistration;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.UrlSupport;
import org.opencastproject.workingfilerepository.api.PathMappable;
import org.opencastproject.workingfilerepository.api.WorkingFileRepository;

import com.google.common.net.InetAddresses;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.ProtocolVersion;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.conn.DnsResolver;
import org.apache.http.message.BasicHeader;
import org.apache.http.message.BasicStatusLine;
import org.easymock.Capture;
import org.easymock.CaptureType;
import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.servlet.http.HttpServletResponse;

public class WorkspaceImplTest {

  private WorkspaceImpl workspace;

  private static final String workspaceRoot = "." + File.separator + "target" + File.separator
          + "junit-workspace-rootdir";
  private static final String repoRoot = "." + File.separator + "target" + File.separator + "junit-repo-rootdir";

  /** An address outside of every network the fetch policy blocks by default */
  private static final String PUBLIC_ADDRESS = "93.184.216.34";

  @TempDir
  private File testFolder;

  private static final String STREAM_SECURITY_QUERY = "?policy=eyJTdGF0ZW1lbnQiOnt9fQ&keyId=mh_default_org"
          + "&signature=abc";

  /** A working file repository that has its files on the file system the workspace can access */
  private interface PathMappableRepository extends WorkingFileRepository, PathMappable {
  }

  @BeforeEach
  public void setUp() {
    workspace = new WorkspaceImpl(workspaceRoot, false);
    workspace.activate(null);
    // Do not depend on name resolution in tests. Unless a test says otherwise, every host resolves to a public
    // address and hence passes the fetch policy.
    workspace.setHostResolver(host -> new InetAddress[] { InetAddresses.forString(PUBLIC_ADDRESS) });
  }

  @AfterEach
  public void tearDown() throws Exception {
    workspace.deactivate();
    FileUtils.deleteDirectory(new File(workspaceRoot));
    FileUtils.deleteDirectory(new File(repoRoot));
  }

  @Test
  public void testLongFilenames() throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    File source = new File("target/test-classes/../test-classes/../test-classes/../test-classes"
        + "/../test-classes/../test-classes/../test-classes/../test-classes/../test-classes"
        + "/../test-classes/../test-classes/../test-classes/../test-classes/../test-classes"
        + "/../test-classes/../test-classes/opencast_header.gif");
    URL urlToSource = source.toURI().toURL();

    Organization organization = EasyMock.createMock(Organization.class);
    EasyMock.expect(organization.getId()).andReturn("org1").anyTimes();
    SecurityService securityService = EasyMock.createMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    EasyMock.replay(securityService, organization);
    workspace.setSecurityService(securityService);

    final TrustedHttpClient httpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    HttpEntity entity = EasyMock.createNiceMock(HttpEntity.class);
    EasyMock.expect(entity.getContent()).andReturn(new FileInputStream(source));
    StatusLine statusLine = EasyMock.createNiceMock(StatusLine.class);
    EasyMock.expect(statusLine.getStatusCode()).andReturn(HttpServletResponse.SC_OK);
    HttpResponse response = EasyMock.createNiceMock(HttpResponse.class);
    EasyMock.expect(response.getEntity()).andReturn(entity);
    EasyMock.expect(response.getStatusLine()).andReturn(statusLine).anyTimes();
    EasyMock.replay(response, entity, statusLine);
    EasyMock.expect(httpClient.execute(EasyMock.anyObject(HttpUriRequest.class))).andReturn(response);
    EasyMock.replay(httpClient);
    workspace.setTrustedHttpClient(httpClient);
    Assertions.assertTrue(urlToSource.toString().length() > 255);
    try {
      Assertions.assertNotNull(workspace.get(urlToSource.toURI()));
    } catch (NotFoundException e) {
      // This happens on some machines, so we catch and handle it.
    }
  }

  /** Set up a working file repository on the file system with one file, from which no file may be downloaded */
  private void setUpWorkingFileRepositoryWithFile(String path, String content) throws Exception {
    setUpWorkingFileRepositoryWithFile(path, content, "http://localhost:8080/files/");
  }

  private void setUpWorkingFileRepositoryWithFile(String path, String content, String urlPrefix) throws Exception {
    File repoDirectory = Files.createTempDirectory(testFolder.toPath(), "junit").toFile();
    File file = new File(repoDirectory, path);
    FileUtils.writeStringToFile(file, content, StandardCharsets.UTF_8);

    PathMappableRepository repo = EasyMock.createNiceMock(PathMappableRepository.class);
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.expect(repo.getPathPrefix()).andReturn(repoDirectory.getAbsolutePath()).anyTimes();
    EasyMock.expect(repo.getUrlPrefix()).andReturn(urlPrefix).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    Organization organization = EasyMock.createMock(Organization.class);
    EasyMock.expect(organization.getId()).andReturn("org1").anyTimes();
    SecurityService securityService = EasyMock.createMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    EasyMock.replay(securityService, organization);
    workspace.setSecurityService(securityService);

    // Any download fails the test
    TrustedHttpClient httpClient = EasyMock.createMock(TrustedHttpClient.class);
    EasyMock.replay(httpClient);
    workspace.setTrustedHttpClient(httpClient);
  }

  /** The URL, and the URL with a stream security query, a fragment, and both */
  private static String[] withQueryAndFragment(String url) {
    return new String[]{url, url + STREAM_SECURITY_QUERY, url + "#t=10", url + STREAM_SECURITY_QUERY + "#t=10"};
  }

  // Stream security adds a query to the URLs, which is not part of the path of the file, and neither is a fragment. The
  // file must be taken from the working file repository directly, as it is without them, and not be downloaded.
  @Test
  public void testGetWithQueryUsesFileInWorkingFileRepository() throws Exception {
    setUpWorkingFileRepositoryWithFile("mediapackage/mp1/element1/xacml.xml", "<policy/>");
    String url = "http://localhost:8080/files/mediapackage/mp1/element1/xacml.xml";

    for (String uri : withQueryAndFragment(url)) {
      File file = workspace.get(new URI(uri));
      Assertions.assertEquals("<policy/>", FileUtils.readFileToString(file, StandardCharsets.UTF_8), uri);
    }
  }

  @Test
  public void testReadWithQueryUsesFileInWorkingFileRepository() throws Exception {
    setUpWorkingFileRepositoryWithFile("mediapackage/mp1/element1/xacml.xml", "<policy/>");
    String url = "http://localhost:8080/files/mediapackage/mp1/element1/xacml.xml";

    for (String uri : withQueryAndFragment(url)) {
      try (InputStream in = workspace.read(new URI(uri))) {
        Assertions.assertEquals("<policy/>", IOUtils.toString(in, StandardCharsets.UTF_8), uri);
      }
    }
  }

  /** Replace the HTTP client by one that records the request and fails the download, as there is no network */
  private Capture<HttpUriRequest> expectFailingDownload() throws Exception {
    Capture<HttpUriRequest> request = EasyMock.newCapture();
    TrustedHttpClient httpClient = EasyMock.createMock(TrustedHttpClient.class);
    EasyMock.expect(httpClient.executeWithoutRedirects(EasyMock.capture(request), EasyMock.anyObject(),
            EasyMock.anyBoolean()))
            .andThrow(new TrustedHttpClientException(new IOException("no network"))).once();
    EasyMock.replay(httpClient);
    workspace.setTrustedHttpClient(httpClient);
    return request;
  }

  // The query is only left out when looking for a local file. A file that has to be downloaded is requested with it,
  // as it contains the signature of stream security.
  @Test
  public void testGetOfMissingFileWithQueryDownloadsWithQuery() throws Exception {
    setUpWorkingFileRepositoryWithFile("mediapackage/mp1/element1/xacml.xml", "<policy/>");
    Capture<HttpUriRequest> request = expectFailingDownload();
    String uri = "http://localhost:8080/files/mediapackage/mp1/element1/missing.xml" + STREAM_SECURITY_QUERY;

    try {
      workspace.get(new URI(uri));
      Assertions.fail("The file is not available, so the download should fail");
    } catch (NotFoundException e) {
      // expected
    }
    Assertions.assertEquals(uri, request.getValue().getURI().toString());
  }

  @Test
  public void testReadOfMissingFileWithQueryDownloadsWithQuery() throws Exception {
    setUpWorkingFileRepositoryWithFile("mediapackage/mp1/element1/xacml.xml", "<policy/>");
    Capture<HttpUriRequest> request = expectFailingDownload();
    String uri = "http://localhost:8080/files/mediapackage/mp1/element1/missing.xml" + STREAM_SECURITY_QUERY;

    try {
      workspace.read(new URI(uri));
      Assertions.fail("The file is not available, so the download should fail");
    } catch (NotFoundException e) {
      // expected
    }
    Assertions.assertEquals(uri, request.getValue().getURI().toString());
  }

  // If the working file repository has no URL prefix, its files cannot be found on the file system. Files have to be
  // downloaded then, like in get(), instead of failing.
  @Test
  public void testReadWithoutUrlPrefixOfWorkingFileRepositoryDownloads() throws Exception {
    setUpWorkingFileRepositoryWithFile("mediapackage/mp1/element1/xacml.xml", "<policy/>", null);
    Capture<HttpUriRequest> request = expectFailingDownload();
    String uri = "http://localhost:8080/files/mediapackage/mp1/element1/xacml.xml";

    try {
      workspace.read(new URI(uri));
      Assertions.fail("The file is not available, so the download should fail");
    } catch (NotFoundException e) {
      // expected
    }
    Assertions.assertEquals(uri, request.getValue().getURI().toString());
  }

  // Calls to put() should put the file into the working file repository, but not in the local cache if there's a valid
  // filesystem mapping present
  @Test
  public void testPutCachingWithFilesystemMapping() throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(
            repo.getURI(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyString()))
            .andReturn(
                    new URI("http://localhost:8080/files" + WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX
                            + "foo/bar/header.gif"));
    EasyMock.expect(
            repo.put(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyString(),
                    EasyMock.anyObject(InputStream.class))).andReturn(
            new URI("http://localhost:8080/files" + WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX
                    + "foo/bar/header.gif"));
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);

    workspace.setRepository(repo);

    // Put a stream into the workspace (and hence, the repository)
    try (InputStream in = getClass().getResourceAsStream("/opencast_header.gif")) {
      Assertions.assertNotNull(in);
      workspace.put("foo", "bar", "header.gif", in);
    }

    // Ensure that the file was put into the working file repository
    EasyMock.verify(repo);

    // Ensure that the file was not cached in the workspace (since there is a configured filesystem mapping)
    File file = new File(workspaceRoot, "http___localhost_8080_files_foo_bar_header.gif");
    Assertions.assertFalse(file.exists());
  }

  // Calls to put() should put the file into the working file repository and the local cache if there is no valid
  // filesystem mapping present
  @Test
  public void testPutCachingWithoutFilesystemMapping() throws Exception {
    // First, mock up the collaborating working file repository
    WorkingFileRepository repo = EasyMock.createMock(WorkingFileRepository.class);
    final Capture<String> capture = EasyMock.newCapture();
    EasyMock.expect(repo.toSafeName(EasyMock.capture(capture))).andAnswer(capture::getValue).anyTimes();
    EasyMock.expect(
            repo.getURI(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyString()))
            .andReturn(
                    new URI(UrlSupport.concat("http://localhost:8080", WorkingFileRepository.URI_PREFIX,
                            WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX, "foo", "bar", "header.gif")));
    EasyMock.expect(
            repo.put(EasyMock.anyString(), EasyMock.anyString(), EasyMock.anyString(),
                    EasyMock.anyObject(InputStream.class))).andReturn(
            new URI("http://localhost:8080/files" + WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX
                    + "foo/bar/header.gif"));
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    // Put a stream into the workspace (and hence, the repository)
    try (InputStream in = getClass().getResourceAsStream("/opencast_header.gif")) {
      Assertions.assertNotNull(in);
      workspace.put("foo", "bar", "header.gif", in);
    }

    // Ensure that the file was put into the working file repository
    EasyMock.verify(repo);

    // Ensure that the file was cached in the workspace (since there is no configured filesystem mapping)
    File file = Paths.get(
        workspaceRoot, WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX, "foo", "bar", "header.gif").toFile();
    Assertions.assertTrue(file.exists());
  }

  @Test
  public void testGetWorkspaceFileWithOutPort() throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    final Capture<String> capture = EasyMock.newCapture();
    EasyMock.expect(repo.toSafeName(EasyMock.capture(capture))).andAnswer(capture::getValue).anyTimes();
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    File workspaceFile = workspace.toWorkspaceFile(new URI("http://foo.com/myaccount/videos/bar.mov"));
    File expected = Paths.get(workspaceRoot, "http_foo.com", "myaccount", "videos", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

    workspaceFile = workspace.toWorkspaceFile(new URI("http://foo.com:8080/myaccount/videos/bar.mov"));
    expected = Paths.get(workspaceRoot, "http_foo.com_8080", "myaccount", "videos", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

    workspaceFile = workspace.toWorkspaceFile(new URI("http://localhost/files/collection/c1/bar.mov"));
    expected = Paths.get(workspaceRoot, "collection", "c1", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

  }

  @Test
  public void testGetWorkspaceFileWithPort() throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    final Capture<String> capture = EasyMock.newCapture();
    EasyMock.expect(repo.toSafeName(EasyMock.capture(capture))).andAnswer(capture::getValue).anyTimes();
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    File workspaceFile = workspace.toWorkspaceFile(new URI("http://foo.com/myaccount/videos/bar.mov"));
    File expected = Paths.get(workspaceRoot, "http_foo.com", "myaccount", "videos", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

    workspaceFile = workspace.toWorkspaceFile(new URI("http://foo.com:8080/myaccount/videos/bar.mov"));
    expected = Paths.get(workspaceRoot, "http_foo.com_8080", "myaccount", "videos", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

    workspaceFile = workspace.toWorkspaceFile(new URI("http://localhost:8080/files/collection/c1/bar.mov"));
    expected = Paths.get(workspaceRoot, "collection", "c1", "bar.mov").toFile();
    Assertions.assertEquals(expected.getAbsolutePath(), workspaceFile.getAbsolutePath());

  }

  @Test
  public void testGetNoFilename() throws Exception {
    final File expectedFile = new File(workspaceRoot + "/http_foo.com/myaccount/videos/unknown");
    FileUtils.write(expectedFile, "asdf", StandardCharsets.UTF_8);
    expectedFile.deleteOnExit();

    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    Organization organization = EasyMock.createMock(Organization.class);
    EasyMock.expect(organization.getId()).andReturn("org1").anyTimes();
    SecurityService securityService = EasyMock.createMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    EasyMock.replay(securityService, organization);
    workspace.setSecurityService(securityService);

    HttpEntity httpEntity = EasyMock.createMock(HttpEntity.class);
    expect(httpEntity.getContent()).andAnswer(() -> IOUtils.toInputStream("", "UTF-8"));
    CloseableHttpResponse response = EasyMock.createMock(CloseableHttpResponse.class);
    expect(response.getStatusLine())
        .andReturn(new BasicStatusLine(new ProtocolVersion("Http", 1, 1), 200, "Good to go"))
        .anyTimes();
    expect(response.getEntity()).andReturn(httpEntity);
    TrustedHttpClient trustedHttpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(
            anyObject(HttpUriRequest.class), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response).anyTimes();
    EasyMock.replay(httpEntity, response, trustedHttpClient);
    workspace.setTrustedHttpClient(trustedHttpClient);

    File resultingFile = workspace.get(URI.create("http://foo.com/myaccount/videos/"));
    Assertions.assertEquals(expectedFile, resultingFile);
  }

  /**
   * The media package and element identifiers are joined into the workspace path. Identifiers
   * that resolve outside the workspace root must be reported as an IllegalStateException, not
   * as an IllegalArgumentException (which the workflow service would misinterpret)
   */
  @Test
  public void testDeleteWithUnsafeMediaPackageIdThrowsIllegalStateException() throws Exception {
    try {
      workspace.delete("..", "../evil");
      Assertions.fail("Expected unsafe identifiers to be rejected");
    } catch (IllegalStateException e) {
      // intended
    }
  }

  /**
   * A URI with traversal segments in its path must not resolve outside the workspace root
   */
  @Test
  public void testGetWithUnsafeUriThrowsIllegalStateException() throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    EasyMock.replay(repo);
    workspace.setRepository(repo);

    try {
      workspace.get(URI.create("http://foo.com/../../../evil/file.bin"));
      Assertions.fail("Expected a URI with traversal segments to be rejected");
    } catch (IllegalStateException e) {
      // intended
    }
  }

  @Test
  public void testCleanup() throws Exception {
    workspace.cleanup(-1);
    Assertions.assertEquals(0L, workspace.getUsedSpace().get().longValue());

    File file = Paths.get(workspaceRoot, "test", "c1", "bar.mov").toFile();
    FileUtils.write(file, "asdf", StandardCharsets.UTF_8);
    file.deleteOnExit();

    Assertions.assertEquals(4L, workspace.getUsedSpace().get().longValue());

    workspace.cleanup(0);
    Assertions.assertEquals(0L, workspace.getUsedSpace().get().longValue());

    FileUtils.write(file, "asdf", StandardCharsets.UTF_8);
    Assertions.assertEquals(4L, workspace.getUsedSpace().get().longValue());

    workspace.cleanup(100);
    Assertions.assertEquals(4L, workspace.getUsedSpace().get().longValue());

    Thread.sleep(1100L);

    Assertions.assertTrue(Paths.get(workspaceRoot, "test", "c1").toFile().exists());
    workspace.cleanup(1);
    Assertions.assertEquals(0L, workspace.getUsedSpace().get().longValue());
    Assertions.assertFalse(Paths.get(workspaceRoot, "test").toFile().exists());
  }

  /** Prepare the workspace for downloads, with a working file repository at http://localhost:8080/files. */
  private void prepareDownloads(TrustedHttpClient trustedHttpClient) throws Exception {
    WorkingFileRepository repo = EasyMock.createNiceMock(WorkingFileRepository.class);
    EasyMock.expect(repo.getBaseUri()).andReturn(new URI("http://localhost:8080/files")).anyTimes();
    Organization organization = EasyMock.createNiceMock(Organization.class);
    EasyMock.expect(organization.getId()).andReturn("org1").anyTimes();
    SecurityService securityService = EasyMock.createNiceMock(SecurityService.class);
    EasyMock.expect(securityService.getOrganization()).andReturn(organization).anyTimes();
    EasyMock.replay(repo, securityService, organization);
    workspace.setRepository(repo);
    workspace.setSecurityService(securityService);
    workspace.setTrustedHttpClient(trustedHttpClient);
  }

  private CloseableHttpResponse response(int status, String location, String content) throws Exception {
    HttpEntity entity = EasyMock.createNiceMock(HttpEntity.class);
    expect(entity.getContent()).andAnswer(() -> IOUtils.toInputStream(content, "UTF-8")).anyTimes();
    CloseableHttpResponse response = EasyMock.createNiceMock(CloseableHttpResponse.class);
    expect(response.getStatusLine())
        .andReturn(new BasicStatusLine(new ProtocolVersion("Http", 1, 1), status, "")).anyTimes();
    expect(response.getEntity()).andReturn(entity).anyTimes();
    expect(response.getFirstHeader("Location"))
        .andReturn(location == null ? null : (Header) new BasicHeader("Location", location)).anyTimes();
    EasyMock.replay(entity, response);
    return response;
  }

  /** A file which may not be downloaded from its location is reported as missing, with the reason as its cause. */
  private static void assertRefused(NotFoundException e, String reason) {
    Assertions.assertTrue(e.getCause() instanceof IOException, String.valueOf(e.getCause()));
    Assertions.assertTrue(e.getCause().getMessage().contains(reason), e.getCause().getMessage());
  }

  /** A host which cannot be resolved has no file, as it has been when it was the request which failed. */
  @Test
  public void testUnresolvableHostIsNotFound() throws Exception {
    // No request may be made
    final TrustedHttpClient trustedHttpClient = EasyMock.createStrictMock(TrustedHttpClient.class);
    EasyMock.replay(trustedHttpClient);
    prepareDownloads(trustedHttpClient);
    workspace.setHostResolver(host -> {
      throw new UnknownHostException(host);
    });

    try {
      workspace.get(URI.create("http://gone.example.org/file.txt"));
      Assertions.fail("Downloaded from a host which cannot be resolved");
    } catch (NotFoundException e) {
      assertRefused(e, "gone.example.org");
    }
    EasyMock.verify(trustedHttpClient);
  }

  /**
   * The location of a file may come from a media package a user handed in. It must not be downloaded if it points at
   * a blocked address, which would be a server side request forgery.
   */
  @Test
  public void testBlockedAddressIsNotDownloaded() throws Exception {
    // No request may be made
    final TrustedHttpClient trustedHttpClient = EasyMock.createStrictMock(TrustedHttpClient.class);
    EasyMock.replay(trustedHttpClient);
    prepareDownloads(trustedHttpClient);

    for (String address : new String[] { "127.0.0.1", "169.254.169.254", "10.1.2.3", "::1" }) {
      workspace.setHostResolver(host -> new InetAddress[] { InetAddresses.forString(address) });
      try {
        workspace.get(URI.create("http://internal.example.org:9200/index/_doc/secret.json"));
        Assertions.fail("Downloaded from the blocked address " + address);
      } catch (NotFoundException e) {
        assertRefused(e, "blocked address");
      }
    }

    // Another port of one of Opencast's own hosts is not exempt
    workspace.setHostResolver(host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") });
    try {
      workspace.get(URI.create("http://localhost:9200/index/_doc/secret.json"));
      Assertions.fail("Downloaded from another port of an Opencast host");
    } catch (NotFoundException e) {
      assertRefused(e, "blocked address");
    }
    EasyMock.verify(trustedHttpClient);
  }

  /** Opencast's own hosts are commonly located on a blocked network and must stay reachable. */
  @Test
  public void testOpencastHostIsDownloaded() throws Exception {
    final TrustedHttpClient trustedHttpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(
            anyObject(HttpUriRequest.class), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response(200, null, "content")).once();
    EasyMock.replay(trustedHttpClient);
    prepareDownloads(trustedHttpClient);
    workspace.setHostResolver(host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") });

    final File file = workspace.get(URI.create("http://localhost:8080/assets/assets/mp/element/0/file.txt"));
    Assertions.assertEquals("content", FileUtils.readFileToString(file, StandardCharsets.UTF_8));
    EasyMock.verify(trustedHttpClient);
  }

  /** The HTTP client must connect to the addresses which have been checked, without resolving the host again. */
  @Test
  public void testClientIsBoundToCheckedAddresses() throws Exception {
    final Capture<DnsResolver> resolver = EasyMock.newCapture();
    final TrustedHttpClient trustedHttpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(
            anyObject(HttpUriRequest.class), EasyMock.capture(resolver), EasyMock.anyBoolean()))
        .andReturn(response(200, null, "content")).once();
    EasyMock.replay(trustedHttpClient);
    prepareDownloads(trustedHttpClient);

    workspace.get(URI.create("http://www.example.org/file.txt"));

    // From now on the name resolves to the loopback address, which the client must not get to see
    workspace.setHostResolver(host -> new InetAddress[] { InetAddresses.forString("127.0.0.1") });
    Assertions.assertArrayEquals(new InetAddress[] { InetAddresses.forString(PUBLIC_ADDRESS) },
        resolver.getValue().resolve("www.example.org"));
    try {
      resolver.getValue().resolve("internal.example.org");
      Assertions.fail("Resolved a host which has not been checked");
    } catch (UnknownHostException e) {
      // expected
    }
  }

  /** Redirects are followed, but only to locations which may be downloaded from as well. */
  @Test
  public void testRedirects() throws Exception {
    workspace.setHostResolver(host -> new InetAddress[] {
        InetAddresses.forString("internal.example.org".equals(host) ? "127.0.0.1" : PUBLIC_ADDRESS) });

    final Capture<HttpUriRequest> requests = EasyMock.newCapture(org.easymock.CaptureType.ALL);
    TrustedHttpClient trustedHttpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(EasyMock.capture(requests), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response(302, "http://cdn.example.org/other.txt", "")).once();
    expect(trustedHttpClient.executeWithoutRedirects(EasyMock.capture(requests), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response(200, null, "content")).once();
    EasyMock.replay(trustedHttpClient);
    prepareDownloads(trustedHttpClient);

    final File file = workspace.get(URI.create("http://www.example.org/file.txt"));
    Assertions.assertEquals("content", FileUtils.readFileToString(file, StandardCharsets.UTF_8));
    Assertions.assertEquals("http://cdn.example.org/other.txt", requests.getValues().get(1).getURI().toString());
    EasyMock.verify(trustedHttpClient);

    // A redirect to a blocked address is not followed
    trustedHttpClient = EasyMock.createStrictMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(
            anyObject(HttpUriRequest.class), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response(302, "http://internal.example.org:9200/index/_doc/secret.json", "")).once();
    trustedHttpClient.close(anyObject(HttpResponse.class));
    EasyMock.expectLastCall().anyTimes();
    EasyMock.replay(trustedHttpClient);
    workspace.setTrustedHttpClient(trustedHttpClient);
    try {
      workspace.get(URI.create("http://www.example.org/redirected.txt"));
      Assertions.fail("Followed a redirect to a blocked address");
    } catch (NotFoundException e) {
      assertRefused(e, "blocked address");
    }
    EasyMock.verify(trustedHttpClient);

    // Neither is a redirect to something which is not fetched over the network
    trustedHttpClient = EasyMock.createStrictMock(TrustedHttpClient.class);
    expect(trustedHttpClient.executeWithoutRedirects(
            anyObject(HttpUriRequest.class), anyObject(), EasyMock.anyBoolean()))
        .andReturn(response(302, "file:///etc/opencast/custom.properties", "")).once();
    trustedHttpClient.close(anyObject(HttpResponse.class));
    EasyMock.expectLastCall().anyTimes();
    EasyMock.replay(trustedHttpClient);
    workspace.setTrustedHttpClient(trustedHttpClient);
    try {
      workspace.get(URI.create("http://www.example.org/redirected.txt"));
      Assertions.fail("Followed a redirect to a file URI");
    } catch (NotFoundException e) {
      assertRefused(e, "Refusing to follow redirect");
    }
    EasyMock.verify(trustedHttpClient);
  }

  /** Registers the asset manager of this node, so that its files count as Opencast's own files. */
  private void registerAssetManager() throws Exception {
    final ServiceRegistration assetManager = EasyMock.createNiceMock(ServiceRegistration.class);
    expect(assetManager.getHost()).andReturn("http://localhost:8080").anyTimes();
    expect(assetManager.getPath()).andReturn("/assets").anyTimes();
    final ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    expect(serviceRegistry.getHostRegistrations()).andReturn(List.of()).anyTimes();
    expect(serviceRegistry.getServiceRegistrationsByType("org.opencastproject.assetmanager"))
        .andReturn(List.of(assetManager)).anyTimes();
    expect(serviceRegistry.getServiceRegistrationsByType(EasyMock.anyString())).andReturn(List.of()).anyTimes();
    EasyMock.replay(assetManager, serviceRegistry);
    workspace.setServiceRegistry(serviceRegistry);
  }

  /** Downloads the given location and returns whether each request was allowed to authenticate. */
  private List<Boolean> authentications(String location, CloseableHttpResponse... responses) throws Exception {
    final Capture<Boolean> authenticate = EasyMock.newCapture(CaptureType.ALL);
    final TrustedHttpClient trustedHttpClient = EasyMock.createNiceMock(TrustedHttpClient.class);
    for (CloseableHttpResponse response : responses) {
      expect(trustedHttpClient.executeWithoutRedirects(
              anyObject(HttpUriRequest.class), anyObject(), EasyMock.captureBoolean(authenticate)))
          .andReturn(response).once();
    }
    EasyMock.replay(trustedHttpClient);
    workspace.setTrustedHttpClient(trustedHttpClient);
    try {
      workspace.get(URI.create(location));
    } catch (NotFoundException e) {
      // Not of interest here
    }
    EasyMock.verify(trustedHttpClient);
    return authenticate.getValues();
  }

  /**
   * Requests authenticate as Opencast only for Opencast's own files. A location which points at any other endpoint of
   * one of Opencast's own hosts must not be requested with the credentials of the system account, and neither must
   * one of Opencast's own files which a location elsewhere redirects to.
   */
  @Test
  public void testOnlyOpencastFilesAreAuthenticated() throws Exception {
    prepareDownloads(EasyMock.createNiceMock(TrustedHttpClient.class));
    registerAssetManager();
    workspace.setHostResolver(host -> new InetAddress[] {
        InetAddresses.forString("localhost".equals(host) ? "127.0.0.1" : PUBLIC_ADDRESS) });

    // Opencast's own files
    Assertions.assertEquals(List.of(true), authentications("http://localhost:8080/files/mediapackage/mp/el/a.txt",
        response(200, null, "content")));
    Assertions.assertEquals(List.of(true), authentications("http://localhost:8080/assets/assets/mp/el/0/b.txt",
        response(200, null, "content")));

    // Anything else on Opencast's own hosts
    Assertions.assertEquals(List.of(false), authentications("http://localhost:8080/admin-ng/users/users.json",
        response(200, null, "content")));
    Assertions.assertEquals(List.of(false), authentications("http://localhost:8080/assets/episode/mp",
        response(200, null, "content")));

    // Locations elsewhere, and whatever they redirect to
    Assertions.assertEquals(List.of(false), authentications("http://www.example.org/c.txt",
        response(200, null, "content")));
    Assertions.assertEquals(List.of(false, false), authentications("http://www.example.org/d.txt",
        response(302, "http://localhost:8080/files/mediapackage/mp/el/d.txt", ""), response(200, null, "content")));

    // Redirects between Opencast's own files stay authenticated, but not once they leave them
    Assertions.assertEquals(List.of(true, true), authentications("http://localhost:8080/files/mediapackage/mp/el/e.txt",
        response(302, "http://localhost:8080/files/mediapackage/mp/el2/e.txt", ""), response(200, null, "content")));
    Assertions.assertEquals(List.of(true, false, false),
        authentications("http://localhost:8080/files/mediapackage/mp/el/f.txt",
            response(302, "http://www.example.org/f.txt", ""),
            response(302, "http://localhost:8080/files/mediapackage/mp/el/f.txt", ""),
            response(200, null, "content")));
  }

  /** Only plain paths below the locations of Opencast's own files count as such. */
  @Test
  public void testOpencastFiles() throws Exception {
    prepareDownloads(EasyMock.createNiceMock(TrustedHttpClient.class));
    registerAssetManager();

    Assertions.assertTrue(workspace.isOpencastFile(URI.create("http://localhost:8080/files/mediapackage/mp/el/a.txt")));
    Assertions.assertTrue(workspace.isOpencastFile(URI.create("http://LOCALHOST:8080/files/collection/c/a.txt")));
    Assertions.assertTrue(workspace.isOpencastFile(URI.create("http://localhost:8080/assets/assets/mp/el/0/a.txt")));

    for (String location : new String[] {
        "http://localhost:8080/files",
        "http://localhost:8080/filesystem/a.txt",
        "http://localhost:8080/files/../admin-ng/users/users.json",
        "http://localhost:8080/files/%2e%2e/admin-ng/users/users.json",
        "http://localhost:8080/files/..;/admin-ng/users/users.json",
        "http://localhost:8080/assets/episode/mp",
        "http://localhost:8081/files/mediapackage/mp/el/a.txt",
        "https://localhost/files/mediapackage/mp/el/a.txt",
        "http://www.example.org/files/mediapackage/mp/el/a.txt",
    }) {
      Assertions.assertFalse(workspace.isOpencastFile(URI.create(location)), location);
    }
  }

  /** Registers the nodes of a cluster with the given base URLs. */
  private void registerNodes(String... baseUrls) throws Exception {
    final List<HostRegistration> nodes = new ArrayList<>();
    for (String baseUrl : baseUrls) {
      final HostRegistration node = EasyMock.createNiceMock(HostRegistration.class);
      expect(node.getBaseUrl()).andReturn(baseUrl).anyTimes();
      EasyMock.replay(node);
      nodes.add(node);
    }
    final ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    expect(serviceRegistry.getHostRegistrations()).andReturn(nodes).anyTimes();
    expect(serviceRegistry.getServiceRegistrationsByType(EasyMock.anyString())).andReturn(List.of()).anyTimes();
    EasyMock.replay(serviceRegistry);
    workspace.setServiceRegistry(serviceRegistry);
  }

  /**
   * A node which distributes a file gives it a location below its own download URL. The other nodes of the cluster
   * read such files as well, eg when adding a published event to the search index, so the published files of every
   * node count as Opencast's own files. Nothing else on these nodes does, and neither does the same path elsewhere.
   */
  @Test
  public void testPublishedFilesOfOtherNodes() throws Exception {
    prepareDownloads(EasyMock.createNiceMock(TrustedHttpClient.class));
    registerNodes("http://localhost:8080", "http://localhost:8081", "https://presentation.example.org");

    for (String location : new String[] {
        "http://localhost:8081/static/org1/engage-player/mp/el/dublincore.xml",
        "http://localhost:8080/static/org1/engage-player/mp/el/dublincore.xml",
        "https://presentation.example.org/static/org1/api/mp/el/a.mp4",
    }) {
      Assertions.assertTrue(workspace.isOpencastFile(URI.create(location)), location);
    }

    for (String location : new String[] {
        // Other endpoints of these nodes
        "http://localhost:8081/admin-ng/users/users.json",
        "http://localhost:8081/search/episode.json",
        "http://localhost:8081/static",
        "http://localhost:8081/staticfiles/a.txt",
        // Paths which may be read differently by the server
        "http://localhost:8081/static/../admin-ng/users/users.json",
        "http://localhost:8081/static/%2e%2e/admin-ng/users/users.json",
        "http://localhost:8081/static/..;/admin-ng/users/users.json",
        // Another port or scheme
        "http://localhost:8082/static/org1/engage-player/mp/el/dublincore.xml",
        "http://presentation.example.org/static/org1/api/mp/el/a.mp4",
        // Hosts which are not part of the cluster
        "http://www.example.org/static/org1/engage-player/mp/el/dublincore.xml",
    }) {
      Assertions.assertFalse(workspace.isOpencastFile(URI.create(location)), location);
    }
  }

  /**
   * Published files of another node are requested with authentication, but not if a location elsewhere redirects
   * there, and not on a host which is not a node of the cluster.
   */
  @Test
  public void testPublishedFilesOfOtherNodesAreAuthenticated() throws Exception {
    prepareDownloads(EasyMock.createNiceMock(TrustedHttpClient.class));
    registerNodes("http://localhost:8080", "http://localhost:8081");
    workspace.setHostResolver(host -> new InetAddress[] {
        InetAddresses.forString("localhost".equals(host) ? "127.0.0.1" : PUBLIC_ADDRESS) });

    final String published = "http://localhost:8081/static/org1/engage-player/mp/el/dublincore.xml";
    Assertions.assertEquals(List.of(true), authentications(published, response(200, null, "content")));

    Assertions.assertEquals(List.of(false), authentications(
        "http://www.example.org/static/org1/engage-player/mp/el/dublincore.xml", response(200, null, "content")));
    Assertions.assertEquals(List.of(false, false), authentications("http://www.example.org/a.xml",
        response(302, published, ""), response(200, null, "content")));
    Assertions.assertEquals(List.of(false), authentications("http://localhost:8081/search/episode.json",
        response(200, null, "content")));
  }

  private static Organization organization(Map<String, String> properties) {
    final Organization organization = EasyMock.createNiceMock(Organization.class);
    expect(organization.getServers()).andReturn(Collections.emptyMap()).anyTimes();
    expect(organization.getProperties()).andReturn(properties).anyTimes();
    EasyMock.replay(organization);
    return organization;
  }

  /**
   * The files of an organization may be served from URLs of its own. Those of all organizations count as Opencast's
   * own files, whatever the organization the locations have been determined for.
   */
  @Test
  public void testOpencastFilesOfOrganizations() throws Exception {
    prepareDownloads(EasyMock.createNiceMock(TrustedHttpClient.class));

    final ServiceRegistration assetManager = EasyMock.createNiceMock(ServiceRegistration.class);
    expect(assetManager.getHost()).andReturn("http://localhost:8080").anyTimes();
    expect(assetManager.getPath()).andReturn("/assets").anyTimes();
    final ServiceRegistration repository = EasyMock.createNiceMock(ServiceRegistration.class);
    expect(repository.getHost()).andReturn("http://localhost:8080").anyTimes();
    expect(repository.getPath()).andReturn("/files").anyTimes();
    final ServiceRegistry serviceRegistry = EasyMock.createNiceMock(ServiceRegistry.class);
    expect(serviceRegistry.getHostRegistrations()).andReturn(List.of()).anyTimes();
    expect(serviceRegistry.getServiceRegistrationsByType("org.opencastproject.assetmanager"))
        .andReturn(List.of(assetManager)).anyTimes();
    expect(serviceRegistry.getServiceRegistrationsByType(WorkingFileRepository.SERVICE_TYPE))
        .andReturn(List.of(repository)).anyTimes();
    final OrganizationDirectoryService organizations = EasyMock.createNiceMock(OrganizationDirectoryService.class);
    expect(organizations.getOrganizations()).andReturn(List.of(
        organization(Map.of(
            "org.opencastproject.file.repo.url", "http://a-files.example.org:8080",
            "org.opencastproject.admin.ui.url", "https://a-admin.example.org")),
        organization(Map.of(
            "org.opencastproject.file.repo.url", "http://b-files.example.org",
            "org.opencastproject.assetmanager.url", "https://b-assets.example.org",
            "org.opencastproject.admin.ui.url", "https://b-admin.example.org")))).anyTimes();
    EasyMock.replay(assetManager, repository, serviceRegistry, organizations);
    workspace.setServiceRegistry(serviceRegistry);
    workspace.setOrganizationDirectoryService(organizations);

    for (String location : new String[] {
        "http://localhost:8080/files/mediapackage/mp/el/a.txt",
        "http://localhost:8080/assets/assets/mp/el/0/a.txt",
        "http://a-files.example.org:8080/files/mediapackage/mp/el/a.txt",
        "http://b-files.example.org/files/collection/c/a.txt",
        "https://a-admin.example.org/assets/assets/mp/el/0/a.txt",
        "https://b-assets.example.org/assets/assets/mp/el/0/a.txt",
    }) {
      Assertions.assertTrue(workspace.isOpencastFile(URI.create(location)), location);
    }

    for (String location : new String[] {
        // Other endpoints of these hosts
        "https://a-admin.example.org/admin-ng/users/users.json",
        "https://a-admin.example.org/assets/episode/mp",
        "https://a-admin.example.org/files/mediapackage/mp/el/a.txt",
        "http://a-files.example.org:8080/assets/assets/mp/el/0/a.txt",
        // The asset manager of this organization has a URL of its own
        "https://b-admin.example.org/assets/assets/mp/el/0/a.txt",
        // Another port or scheme
        "http://a-files.example.org/files/mediapackage/mp/el/a.txt",
        "http://b-assets.example.org/assets/assets/mp/el/0/a.txt",
    }) {
      Assertions.assertFalse(workspace.isOpencastFile(URI.create(location)), location);
    }
  }
}
