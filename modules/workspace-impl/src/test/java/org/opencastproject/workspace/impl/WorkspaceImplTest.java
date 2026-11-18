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
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.security.api.TrustedHttpClientException;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.UrlSupport;
import org.opencastproject.workingfilerepository.api.PathMappable;
import org.opencastproject.workingfilerepository.api.WorkingFileRepository;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.ProtocolVersion;
import org.apache.http.StatusLine;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.message.BasicStatusLine;
import org.easymock.Capture;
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
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import javax.servlet.http.HttpServletResponse;

public class WorkspaceImplTest {

  private WorkspaceImpl workspace;

  private static final String workspaceRoot = "." + File.separator + "target" + File.separator
          + "junit-workspace-rootdir";
  private static final String repoRoot = "." + File.separator + "target" + File.separator + "junit-repo-rootdir";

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
    EasyMock.expect(httpClient.execute(EasyMock.capture(request)))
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
    expect(trustedHttpClient.execute(anyObject(HttpUriRequest.class))).andReturn(response).anyTimes();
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

}
