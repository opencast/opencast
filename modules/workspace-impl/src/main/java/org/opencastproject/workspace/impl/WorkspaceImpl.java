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

import static javax.servlet.http.HttpServletResponse.SC_NOT_FOUND;
import static javax.servlet.http.HttpServletResponse.SC_OK;
import static org.opencastproject.util.IoSupport.locked;
import static org.opencastproject.util.RequireUtil.notNull;
import static org.opencastproject.util.data.Either.left;
import static org.opencastproject.util.data.Either.right;
import static org.opencastproject.util.data.Prelude.sleep;
import static org.opencastproject.util.data.functions.Misc.chuck;

import org.opencastproject.assetmanager.util.AssetPathUtils;
import org.opencastproject.assetmanager.util.AssetStoreDirectory;
import org.opencastproject.assetmanager.util.DistributionPathUtils;
import org.opencastproject.cleanup.RecursiveDirectoryCleaner;
import org.opencastproject.mediapackage.identifier.Id;
import org.opencastproject.security.api.OrganizationDirectoryService;
import org.opencastproject.security.api.SecurityService;
import org.opencastproject.security.api.TrustedHttpClient;
import org.opencastproject.security.api.TrustedHttpClientException;
import org.opencastproject.serviceregistry.api.HostRegistration;
import org.opencastproject.serviceregistry.api.ServiceRegistration;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.storage.StorageUsage;
import org.opencastproject.util.FileSupport;
import org.opencastproject.util.HttpUtil;
import org.opencastproject.util.IoSupport;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.OpencastHosts;
import org.opencastproject.util.UrlFetchGuard;
import org.opencastproject.util.UrlFetchPolicy;
import org.opencastproject.util.UrlSupport;
import org.opencastproject.util.data.Either;
import org.opencastproject.workingfilerepository.api.PathMappable;
import org.opencastproject.workingfilerepository.api.WorkingFileRepository;
import org.opencastproject.workspace.api.Workspace;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.input.TeeInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.net.URIBuilder;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Function;

import javax.servlet.http.HttpServletResponse;

/**
 * Implements a simple cache for remote URIs. Delegates methods to {@link WorkingFileRepository} wherever possible.
 * <p>
 * Note that if you are running the workspace on the same machine as the
 * singleton working file repository, you can save a lot of space if you
 * configure both root directories onto the same volume (that is, if your file
 * system supports hard links).
 *
 * TODO Implement cache invalidation using the caching headers, if provided, from the remote server.
 */
@Component(
    property = {
        "service.description=Workspace"
    },
    immediate = true,
    service = { Workspace.class, StorageUsage.class }
)
public final class WorkspaceImpl implements Workspace {
  /** The logging facility */
  private static final Logger logger = LoggerFactory.getLogger(WorkspaceImpl.class);

  /** Configuration key for the workspace root directory */
  public static final String WORKSPACE_DIR_KEY = "org.opencastproject.workspace.rootdir";
  /** Configuration key for the storage directory */
  public static final String STORAGE_DIR_KEY = "org.opencastproject.storage.dir";
  /** Configuration key for garbage collection period. */
  public static final String WORKSPACE_CLEANUP_PERIOD_KEY = "org.opencastproject.workspace.cleanup.period";
  /** Configuration key for garbage collection max age. */
  public static final String WORKSPACE_CLEANUP_MAX_AGE_KEY = "org.opencastproject.workspace.cleanup.max.age";

  /** The service type of the asset manager, whose files are located below {@link #ASSET_MANAGER_FILES_PATH} */
  private static final String ASSET_MANAGER_SERVICE_TYPE = "org.opencastproject.assetmanager";

  /** The path of the files of the asset manager, relative to the path of the service */
  private static final String ASSET_MANAGER_FILES_PATH = "/assets/";

  /**
   * The path every node serves the files of its download directory from, which are the files published there. This is
   * the path of the servlet, which does not depend on the configured download URL.
   */
  private static final String STATIC_FILES_PATH = "/static/";

  /** Unknown file name string */
  private static final String UNKNOWN_FILENAME = "unknown";

  private final Object lock = new Object();

  /** The workspace root directory */
  private String wsRoot = null;

  /** If true, hardlinking can be done between working file repository and workspace */
  private boolean linkingEnabled = false;

  private TrustedHttpClient trustedHttpClient;

  private SecurityService securityService = null;

  /** The working file repository */
  private WorkingFileRepository wfr = null;

  /** The path mappable */
  private PathMappable pathMappable = null;

  private CopyOnWriteArraySet<String> staticCollections = new CopyOnWriteArraySet<String>();

  private boolean waitForResourceFlag = false;

  /** the asset manager directory if locally available */
  private List<AssetStoreDirectory> assetManagerPaths = null;

  /** the download url and directory if locally available */
  private String downloadUrl = null;
  private String downloadPath = null;

  /** Decides which addresses may be contacted when downloading a file */
  private UrlFetchPolicy fetchPolicy = UrlFetchPolicy.create(UrlFetchPolicy.DEFAULT_BLOCKED_NETWORKS, "");

  /**
   * Resolves a host name to its addresses. This indirection exists so that tests do not depend on name resolution;
   * production code always uses the system resolver, the way the HTTP client would use it. Note that the HTTP client
   * hands it internationalized domain names in their Unicode form.
   */
  private UrlFetchGuard.HostResolver hostResolver = SystemDefaultDnsResolver.INSTANCE::resolve;

  /** The service registry, which knows the nodes of this cluster */
  private ServiceRegistry serviceRegistry = null;

  /** The organization directory, which knows the servers of the organizations */
  private OrganizationDirectoryService organizationDirectoryService = null;

  /** Opencast's own hosts, which are exempt from the fetch policy */
  private final OpencastHosts opencastHosts = new OpencastHosts(this::addOpencastAuthorities);

  /**
   * Locations Opencast serves its own files from, given as host and port followed by the path. Downloads from these
   * are authenticated. They are remembered just like the hosts.
   */
  private final OpencastHosts opencastFileLocations = new OpencastHosts(this::addOpencastFileLocations);

  /** The workspce cleaner */
  private WorkspaceCleaner workspaceCleaner = null;

  public WorkspaceImpl() {
  }

  /**
   * Creates a workspace implementation which is located at the given root directory.
   * <p>
   * Note that if you are running the workspace on the same machine as the singleton working file repository, you can
   * save a lot of space if you configure both root directories onto the same volume (that is, if your file system
   * supports hard links).
   *
   * @param rootDirectory
   *          the repository root directory
   */
  public WorkspaceImpl(String rootDirectory, boolean waitForResource) {
    this.wsRoot = rootDirectory;
    this.waitForResourceFlag = waitForResource;
  }

  /**
   * Check is a property exists in a given bundle context.
   *
   * @param cc
   *          the OSGi component context
   * @param prop
   *          property to check for.
   */
  private boolean ensureContextProp(ComponentContext cc, String prop) {
    return cc != null && cc.getBundleContext().getProperty(prop) != null;
  }

  /**
   * OSGi service activation callback.
   *
   * @param cc
   *          the OSGi component context
   */
  @Activate
  public void activate(ComponentContext cc) {
    if (this.wsRoot == null) {
      if (ensureContextProp(cc, WORKSPACE_DIR_KEY)) {
        // use rootDir from CONFIG
        this.wsRoot = cc.getBundleContext().getProperty(WORKSPACE_DIR_KEY);
        logger.info("CONFIG " + WORKSPACE_DIR_KEY + ": " + this.wsRoot);
      } else if (ensureContextProp(cc, STORAGE_DIR_KEY)) {
        // create rootDir by adding "workspace" to the default data directory
        this.wsRoot = Paths.get(cc.getBundleContext().getProperty(STORAGE_DIR_KEY), "workspace").toString();
        logger.warn("CONFIG " + WORKSPACE_DIR_KEY + " is missing: falling back to " + this.wsRoot);
      } else {
        throw new IllegalStateException("Configuration '" + WORKSPACE_DIR_KEY + "' is missing");
      }
    }

    // Create the root directory
    File f = new File(this.wsRoot);
    if (!f.exists()) {
      try {
        FileUtils.forceMkdir(f);
      } catch (Exception e) {
        throw new IllegalStateException("Could not create workspace directory.", e);
      }
    }

    // Test whether hard linking between working file repository and workspace is possible
    if (pathMappable != null) {
      String wfrRoot = pathMappable.getPathPrefix();
      File srcFile = new File(wfrRoot, ".linktest");
      try {
        FileUtils.touch(srcFile);
      } catch (IOException e) {
        throw new IllegalStateException("The working file repository seems read-only", e);
      }

      // Create a unique target file
      File targetFile;
      try {
        targetFile = File.createTempFile(".linktest.", ".tmp", new File(wsRoot));
        targetFile.delete();
      } catch (IOException e) {
        throw new IllegalStateException("The workspace seems read-only", e);
      }

      // Test hard linking
      linkingEnabled = FileSupport.supportsLinking(srcFile, targetFile);

      // Clean up
      FileUtils.deleteQuietly(targetFile);

      if (linkingEnabled) {
        logger.info("Hard links between the working file repository and the workspace enabled");
      } else {
        logger.warn("Hard links between the working file repository and the workspace are not possible");
        logger.warn("This will increase the overall amount of disk space used");
      }
    }

    // Set up the garbage collection timer
    int garbageCollectionPeriodInSeconds = -1;
    if (ensureContextProp(cc, WORKSPACE_CLEANUP_PERIOD_KEY)) {
      String period = cc.getBundleContext().getProperty(WORKSPACE_CLEANUP_PERIOD_KEY);
      try {
        garbageCollectionPeriodInSeconds = Integer.parseInt(period);
      } catch (NumberFormatException e) {
        logger.warn("Invalid configuration for workspace garbage collection period ({}={})",
                WORKSPACE_CLEANUP_PERIOD_KEY, period);
        garbageCollectionPeriodInSeconds = -1;
      }
    }

    // Activate garbage collection
    int maxAgeInSeconds = -1;
    if (ensureContextProp(cc, WORKSPACE_CLEANUP_MAX_AGE_KEY)) {
      String age = cc.getBundleContext().getProperty(WORKSPACE_CLEANUP_MAX_AGE_KEY);
      try {
        maxAgeInSeconds = Integer.parseInt(age);
      } catch (NumberFormatException e) {
        logger.warn("Invalid configuration for workspace garbage collection max age ({}={})",
                WORKSPACE_CLEANUP_MAX_AGE_KEY, age);
        maxAgeInSeconds = -1;
      }
    }

    // Start cleanup scheduler if we have sensible cleanup values:
    if (garbageCollectionPeriodInSeconds > 0) {
      workspaceCleaner = new WorkspaceCleaner(this, garbageCollectionPeriodInSeconds, maxAgeInSeconds);
      workspaceCleaner.schedule();
    }

    // Initialize the list of static collections
    // TODO MH-12440 replace with a different mechanism that doesn't hardcode collection names
    staticCollections.add("archive");
    staticCollections.add("captions");
    staticCollections.add("composer");
    staticCollections.add("composite");
    staticCollections.add("coverimage");
    staticCollections.add("executor");
    staticCollections.add("inbox");
    staticCollections.add("ocrtext");
    staticCollections.add("subtitles");
    staticCollections.add("uploaded");
    staticCollections.add("videoeditor");
    staticCollections.add("videosegments");
    staticCollections.add("waveform");

    // Check if we can read from the asset manager locally to avoid downloading files via HTTP
    assetManagerPaths = AssetPathUtils.getAssetManagerPath(cc);

    // Check if we can read published files locally to avoid downloading files via HTTP
    downloadUrl = DistributionPathUtils.getDownloadUrl(cc);
    downloadPath = DistributionPathUtils.getDownloadPath(cc);

    // The addresses files may not be downloaded from
    fetchPolicy = UrlFetchPolicy.fromConfiguration(cc == null ? null : cc.getBundleContext());
  }

  /** Callback from OSGi on service deactivation. */
  @Deactivate
  public void deactivate() {
    if (workspaceCleaner != null) {
      workspaceCleaner.shutdown();
    }
  }

  /**
   * Returns the filename translated into a version that can safely be used as part of a file system path.
   *
   * The method shortens both the base file name and the extension to a maximum of 255 characters each,
   * and replaces unsafe characters with &lt;doce&gt;_&lt;/doce&gt;.
   *
   * @param fileName
   *          The file name
   * @return the safe version
   */
  @Override
  public String toSafeName(String fileName) {
    return wfr.toSafeName(fileName);
  }

  @Override
  public File get(final URI uri) throws NotFoundException, IOException {
    return get(uri, false);
  }

  @Override
  public File get(final URI uri, final boolean uniqueFilename) throws NotFoundException, IOException {
    File inWs = toWorkspaceFile(uri);

    if (uniqueFilename) {
      inWs = new File(FilenameUtils.removeExtension(inWs.getAbsolutePath()) + '-' + UUID.randomUUID() + '.'
              + FilenameUtils.getExtension(inWs.getName()));
      logger.debug("Created unique filename: {}", inWs);
    }

    final String lookupUri = UrlSupport.withoutQueryAndFragment(uri);
    if (hasPathMappable()) {
      if (lookupUri.startsWith(pathMappable.getUrlPrefix())) {
        final String localPath = lookupUri.substring(pathMappable.getUrlPrefix().length());
        final File wfrCopy = workingFileRepositoryFile(localPath);
        // does the file exist and is it up to date?
        logger.trace("Looking up {} at {}", uri.toString(), wfrCopy.getAbsolutePath());
        if (wfrCopy.isFile()) {
          final long workspaceFileLastModified = inWs.isFile() ? inWs.lastModified() : 0L;
          // if the file exists in the workspace, but is older than the wfr copy, replace it
          if (workspaceFileLastModified < wfrCopy.lastModified()) {
            logger.debug("Replacing {} with an updated version from the file repository", inWs.getAbsolutePath());
//            locked(inWs, copyOrLink(wfrCopy));
            locked(inWs, f -> {
              copyOrLink(wfrCopy, f).run();
              return null;
            });
          } else {
            logger.debug("{} is up to date", inWs);
          }
          logger.debug("Getting {} directly from working file repository root at {}", uri, inWs);
          return new File(inWs.getAbsolutePath());
        } else {
          logger.warn("The working file repository and workspace paths don't match. Looking up {} at {} failed",
                  uri.toString(), wfrCopy.getAbsolutePath());
        }
      }
    }

    // Check if we can get the files directly from the asset manager
    final File asset = AssetPathUtils.getLocalFile(assetManagerPaths, securityService.getOrganization().getId(), uri);
    if (asset != null) {
      logger.debug("Copy local file {} from asset manager to workspace", asset);
      Files.copy(asset.toPath(), inWs.toPath(), StandardCopyOption.REPLACE_EXISTING);
      return new File(inWs.getAbsolutePath());
    }

    // do HTTP transfer
    return locked(inWs, downloadIfNecessary(uri));
  }

  @Override
  public InputStream read(final URI uri) throws NotFoundException, IOException {

    // Check if we can get the file from the working file repository directly
    final String lookupUri = UrlSupport.withoutQueryAndFragment(uri);
    if (hasPathMappable()) {
      if (lookupUri.startsWith(pathMappable.getUrlPrefix())) {
        final String localPath = lookupUri.substring(pathMappable.getUrlPrefix().length());
        final File wfrCopy = workingFileRepositoryFile(localPath);
        // does the file exist?
        logger.trace("Looking up {} at {} for read", uri, wfrCopy);
        if (wfrCopy.isFile()) {
          logger.debug("Getting {} directly from working file repository root at {} for read", uri, wfrCopy);
          return new FileInputStream(wfrCopy);
        }
        logger.warn("The working file repository URI and paths don't match. Looking up {} at {} failed", uri, wfrCopy);
      }
    }

    // Check if we can get the files directly from the asset manager
    final File asset = AssetPathUtils.getLocalFile(assetManagerPaths, securityService.getOrganization().getId(), uri);
    if (asset != null) {
      return new FileInputStream(asset);
    }

    // Check if we can get the files directly from the distribution download directory
    final File publishedFile = DistributionPathUtils.getLocalFile(
        downloadPath, downloadUrl, securityService.getOrganization().getId(), uri);
    if (publishedFile != null) {
      return new FileInputStream(publishedFile);
    }

    // fall back to get() which should download the file into local workspace if necessary
    return new DeleteOnCloseFileInputStream(get(uri, true));
  }

  /** Copy or link <code>src</code> to <code>dst</code>. */
  private Runnable copyOrLink(File src, File dst) {
    return () -> {
      try {
        if (linkingEnabled) {
          FileUtils.deleteQuietly(dst);
          FileSupport.link(src, dst);
        } else {
          FileSupport.copy(src, dst);
        }
      } catch (Exception e) {
        chuck(e);
      }
    };
  }

  /**
   * Handle the HTTP response.
   *
   * @return either a token to initiate a follow-up request or a file or none if the requested URI cannot be found
   * @throws IOException
   *           in case of any IO related issues
   */
  private Either<String, Optional<File>> handleDownloadResponse(ClassicHttpResponse response, URI src, File dst)
          throws IOException {
    final String url = src.toString();
    final int status = response.getCode();
    switch (status) {
      case HttpServletResponse.SC_NOT_FOUND:
        return right(Optional.empty());
      case HttpServletResponse.SC_NOT_MODIFIED:
        logger.debug("{} has not been modified.", url);
        return right(Optional.of(dst));
      case HttpServletResponse.SC_ACCEPTED:
        logger.debug("{} is not ready, try again later.", url);
        return left(response.getHeaders("token")[0].getValue());
      case HttpServletResponse.SC_OK:
        logger.debug("Downloading {} to {}", url, dst.getAbsolutePath());
        return right(Optional.of(downloadTo(response, dst)));
      default:
        logger.warn("Received unexpected response status {} while trying to download from {}", status, url);
        FileUtils.deleteQuietly(dst);
        return right(Optional.empty());
    }
  }

  /** Create a get request to the given URI. */
  private HttpGet createGetRequest(final URI src, final File dst, final Map<String, String> params) throws IOException {
    try {
      URIBuilder builder = new URIBuilder(src.toString());
      for (Map.Entry<String, String> param : params.entrySet()) {
        builder.setParameter(param.getKey(), param.getValue());
      }
      final HttpGet get = new HttpGet(builder.build());
      // if the destination file already exists add the If-None-Match header
      if (dst.isFile() && dst.length() > 0) {
        get.setHeader("If-None-Match", md5(dst));
      }
      return get;
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
  }

  /**
   * Download content of <code>uri</code> to file <code>dst</code> only if necessary, i.e. either the file does not yet
   * exist in the workspace or a newer version is available at <code>uri</code>.
   *
   * @return the file
   */
  private File downloadIfNecessary(final URI src, final File dst) throws IOException, NotFoundException {
    try {
      // Only http(s) can be downloaded
      UrlFetchGuard.requireHttp(src);
    } catch (IOException e) {
      throw new NotFoundException(String.format("Could not copy %s to %s", src, dst.getAbsolutePath()), e);
    }

    Map<String, String> params = Collections.emptyMap();
    while (true) {
      // run the http request and handle its response
      try {
        ClassicHttpResponse response = null;
        final Either<String, Optional<File>> result;
        try {
          try {
            response = fetch(src, dst, params);
          } catch (IOException e) {
            // The file may not be downloaded from its location, or the request failed. Either way there is no file,
            // just like before these locations were checked, when it was the request to them which failed.
            FileUtils.deleteQuietly(dst);
            throw new NotFoundException(String.format("Could not copy %s to %s", src, dst.getAbsolutePath()), e);
          }
          result = handleDownloadResponse(response, src, dst);
        } finally {
          if (response != null) {
            trustedHttpClient.close(response);
          }
        }
        for (Optional<File> ff : result.right()) {
          if (ff.isPresent()) {
            return ff.get();
          }
          FileUtils.deleteQuietly(dst);
          // none
          throw new NotFoundException();
        }
        // left: file will be ready later
        for (String token : result.left()) {
          params = Collections.singletonMap("token", token);
          sleep(60000);
        }
      } catch (TrustedHttpClientException e) {
        FileUtils.deleteQuietly(dst);
        throw new NotFoundException(String.format("Could not copy %s to %s", src, dst.getAbsolutePath()), e);
      }
    }
  }

  /**
   * Request a file which is to be downloaded.
   *
   * <p>The location of a file usually is that of a media package element. Media packages can be handed in by users,
   * for example when ingesting, so the location is not necessarily one Opencast came up with and may point anywhere.
   * It is hence requested only if the fetch policy allows it, which is verified for the target of every redirect as
   * well. Opencast's own hosts are exempt, since that is where the files normally are.
   *
   * <p>A request authenticates as Opencast only if it is for one of Opencast's own files, see
   * {@link #isOpencastFile(URI)}, and only as long as it has not been redirected there from anywhere else. Otherwise, a
   * location pointing at one of Opencast's own hosts would be requested with the permissions of the system account.
   *
   * @return the response, which is not a redirect but may have any other status
   * @throws IOException
   *           if the file may not be downloaded from its location
   */
  private ClassicHttpResponse fetch(final URI src, final File dst, final Map<String, String> params)
          throws IOException, TrustedHttpClientException {
    final UrlFetchGuard guard = new UrlFetchGuard(fetchPolicy, hostResolver, opencastHosts);
    HttpGet get = createGetRequest(src, dst, params);
    final Header ifNoneMatch = get.getFirstHeader("If-None-Match");

    // Redirects are followed here instead of by the HTTP client so that the target of every single hop is checked.
    // Were the client to follow them, one redirect would be enough to reach an address the policy blocks.
    boolean authenticate = true;
    for (int hop = 0;; hop++) {
      final URI target;
      try {
        target = get.getUri();
      } catch (URISyntaxException e) {
        throw new IOException("Invalid location while trying to download from " + src, e);
      }
      // The client connects to the addresses which have been checked only. Were it to resolve the host again, its
      // name could point somewhere else by then.
      final DnsResolver dnsResolver = guard.check(target);
      // Once a hop has not been authenticated, none of the following ones are: a location anywhere else must not be
      // able to redirect to one of Opencast's own files and have it requested with the system account.
      authenticate = authenticate && isOpencastFile(target);
      final ClassicHttpResponse response = trustedHttpClient.executeWithoutRedirects(get, dnsResolver, authenticate);
      if (response == null) {
        throw new IOException("No response while trying to download from " + target);
      }

      boolean done = false;
      try {
        final URI redirect = UrlFetchGuard.getRedirectTarget(target, response);
        if (redirect == null) {
          done = true;
          return response;
        }
        if (hop >= UrlFetchGuard.MAX_REDIRECTS) {
          throw new IOException("Too many redirects while trying to download from " + src);
        }
        logger.debug("Following redirect from {} to {}", target, redirect);
        // Start over with a new request, so that nothing the client added for the previous host is passed on
        get = new HttpGet(redirect);
        if (ifNoneMatch != null) {
          get.setHeader(ifNoneMatch);
        }
      } finally {
        if (!done) {
          EntityUtils.consumeQuietly(response.getEntity());
          trustedHttpClient.close(response);
        }
      }
    }
  }

  /**
   * Whether a URL is one of Opencast's own files, ie whether it is located below the working file repository, the
   * asset manager or the download server of one of Opencast's own hosts, or among the published files of one of the
   * nodes of this cluster. These are the locations the workspace downloads from in normal operation, and the only
   * ones which need the credentials of the system account. Their path must be plain (see
   * {@link UrlFetchGuard#hasPlainPath(URI)}), so that it cannot be read differently by the server.
   */
  boolean isOpencastFile(URI uri) {
    if (!UrlFetchGuard.hasPlainPath(uri)) {
      return false;
    }
    final HttpHost target = UrlFetchGuard.getTarget(uri);
    if (target == null || !opencastHosts.test(target)) {
      return false;
    }
    final String location = UrlFetchGuard.getAuthority(target) + uri.getRawPath();
    for (String fileLocation : opencastFileLocations.get()) {
      if (location.startsWith(fileLocation)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Add the locations Opencast serves its own files from.
   *
   * @return whether all of them could be determined
   */
  private boolean addOpencastFileLocations(Set<String> locations) {
    boolean complete = true;
    if (wfr != null && wfr.getBaseUri() != null) {
      locations.add(toFileLocation(wfr.getBaseUri().toString(), ""));
    }
    locations.add(toFileLocation(downloadUrl, ""));
    if (serviceRegistry != null) {
      // The working file repositories of the other nodes, and the files of the asset manager. Both may be served
      // from a URL of its own for an organization. The locations are those of all organizations, as they are
      // remembered for the requests of any of them.
      complete &= addFileLocations(locations, WorkingFileRepository.SERVICE_TYPE, "",
          UrlFetchGuard.getWorkingFileRepositoryUrls(organizationDirectoryService));
      complete &= addFileLocations(locations, ASSET_MANAGER_SERVICE_TYPE, ASSET_MANAGER_FILES_PATH,
          UrlFetchGuard.getAssetManagerUrls(organizationDirectoryService));
      complete &= addStaticFileLocations(locations);
    }
    return complete;
  }

  /**
   * Add the locations the nodes of this cluster serve published files from.
   *
   * <p>A node which distributes a file gives it a location below its own download URL, which by default is that of
   * the node itself and hence differs from the download URL of this node. Other nodes read such a file later on, eg to
   * add a published event to the search index, and need to authenticate for it like the node which distributed it.
   * The node serving the file decides about the request based on the user it is made for, see
   * {@link org.opencastproject.security.api.StaticFileAuthorization}.
   *
   * @return whether the locations could be determined
   */
  private boolean addStaticFileLocations(Set<String> locations) {
    try {
      final List<HostRegistration> hosts = serviceRegistry.getHostRegistrations();
      if (hosts == null) {
        return true;
      }
      for (HostRegistration host : hosts) {
        locations.add(toFileLocation(host.getBaseUrl(), STATIC_FILES_PATH));
      }
      return true;
    } catch (ServiceRegistryException e) {
      // Leave them out rather than authenticating requests to locations which could not be verified. Those known
      // from before are kept.
      logger.warn("Unable to determine the locations of the published files of the nodes", e);
      return false;
    }
  }

  /**
   * Add the locations of the files of a service: below the path of the service on the nodes it is registered at, and
   * below the same path of the URLs the organizations serve it from.
   *
   * @return whether the locations could be determined
   */
  private boolean addFileLocations(Set<String> locations, String serviceType, String subPath,
          Set<String> organizationUrls) {
    try {
      final List<ServiceRegistration> registrations = serviceRegistry.getServiceRegistrationsByType(serviceType);
      if (registrations == null) {
        return true;
      }
      for (ServiceRegistration registration : registrations) {
        locations.add(toFileLocation(UrlSupport.concat(registration.getHost(), registration.getPath()), subPath));
        for (String url : organizationUrls) {
          locations.add(toFileLocation(UrlSupport.concat(url, registration.getPath()), subPath));
        }
      }
      return true;
    } catch (ServiceRegistryException e) {
      // Leave them out rather than authenticating requests to locations which could not be verified. Those known
      // from before are kept.
      logger.warn("Unable to determine the locations of the {} services", serviceType, e);
      return false;
    }
  }

  /**
   * Host, port and path of the location of files below a base URL, ending with a slash. Returns {@code null} if the
   * base URL is not a URL.
   */
  private static String toFileLocation(String baseUrl, String subPath) {
    if (StringUtils.isBlank(baseUrl)) {
      return null;
    }
    try {
      final URI base = new URI(StringUtils.trim(baseUrl));
      final HttpHost host = UrlFetchGuard.getTarget(base);
      if (host == null) {
        return null;
      }
      String path = StringUtils.defaultString(base.getRawPath());
      path = StringUtils.removeEnd(path, "/") + StringUtils.prependIfMissing(subPath, "/");
      return UrlFetchGuard.getAuthority(host) + StringUtils.appendIfMissing(path, "/");
    } catch (URISyntaxException e) {
      logger.debug("{} is not a valid URL", baseUrl, e);
      return null;
    }
  }

  /**
   * Host and port of Opencast's own hosts. Apart from the nodes of the cluster and the servers of the organizations,
   * these are the working file repository and the download server, which may have been given a host name of their
   * own.
   */
  private boolean addOpencastAuthorities(Set<String> hosts) {
    if (wfr != null && wfr.getBaseUri() != null) {
      hosts.add(UrlFetchGuard.getAuthority(wfr.getBaseUri().toString()));
    }
    hosts.add(UrlFetchGuard.getAuthority(downloadUrl));
    return UrlFetchGuard.addOpencastAuthorities(hosts, serviceRegistry, organizationDirectoryService);
  }

  /**
   * {@link #downloadIfNecessary(java.net.URI, java.io.File)} as a function.
   * <code>src_uri -&gt; dst_file -&gt; dst_file</code>
   */
  private Function<File, File> downloadIfNecessary(final URI src) {
    return dst -> {
      try {
        return downloadIfNecessary(src, dst);
      } catch (Exception e) {
        return chuck(e);
      }
    };
  }

  /**
   * Download content of an HTTP response to a file.
   *
   * @return the destination file
   */
  private static File downloadTo(final ClassicHttpResponse response, final File dst) throws IOException {
    // ignore return value
    dst.createNewFile();
    try (InputStream in = response.getEntity().getContent()) {
      try (OutputStream out = new FileOutputStream(dst)) {
        IOUtils.copyLarge(in, out);
      }
    }
    return dst;
  }

  /**
   * Returns the md5 of a file
   *
   * @param file
   *          the source file
   * @return the md5 hash
   * @throws IOException
   *           if the file cannot be accessed
   * @throws IllegalArgumentException
   *           if <code>file</code> is <code>null</code>
   * @throws IllegalStateException
   *           if <code>file</code> does not exist or is not a regular file
   */
  protected String md5(File file) throws IOException, IllegalArgumentException, IllegalStateException {
    if (file == null) {
      throw new IllegalArgumentException("File must not be null");
    }
    if (!file.isFile()) {
      throw new IllegalArgumentException("File " + file.getAbsolutePath() + " can not be read");
    }

    try (InputStream in = new FileInputStream(file)) {
      return DigestUtils.md5Hex(in);
    }
  }

  @Override
  public void delete(URI uri) throws NotFoundException, IOException {

    String uriPath = uri.toString();
    String[] uriElements = uriPath.split("/");
    String collectionId = null;
    boolean isMediaPackage = false;

    logger.trace("delete {}", uriPath);

    if (uriPath.startsWith(wfr.getBaseUri().toString())) {
      if (uriPath.indexOf(WorkingFileRepository.COLLECTION_PATH_PREFIX) > 0) {
        if (uriElements.length > 2) {
          collectionId = uriElements[uriElements.length - 2];
          String filename = uriElements[uriElements.length - 1];
          wfr.deleteFromCollection(collectionId, filename);
        }
      } else if (uriPath.indexOf(WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX) > 0) {
        isMediaPackage = true;
        if (uriElements.length >= 3) {
          String mediaPackageId = uriElements[uriElements.length - 3];
          String elementId = uriElements[uriElements.length - 2];
          wfr.delete(mediaPackageId, elementId);
        }
      }
    }

    // Remove the file and optionally its parent directory if empty
    File f = toWorkspaceFile(uri);
    if (f.isFile()) {
      synchronized (lock) {
        File mpElementDir = f.getParentFile();
        FileUtils.forceDelete(f);

        // Remove containing folder if a mediapackage element or a not a static collection
        if (isMediaPackage || !isStaticCollection(collectionId)) {
          FileSupport.delete(mpElementDir);
        }

        // Also delete mediapackage itself when empty
        if (isMediaPackage) {
          FileSupport.delete(mpElementDir.getParentFile());
        }
      }
    }

    // wait for WFR
    waitForResource(uri, HttpServletResponse.SC_NOT_FOUND, "File %s does not disappear in WFR");
  }

  @Override
  public void delete(String mediaPackageID, String mediaPackageElementID) throws NotFoundException, IOException {
    // delete locally
    final File f = workspaceFile(WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX, mediaPackageID, mediaPackageElementID);
    FileUtils.deleteQuietly(f);
    FileSupport.delete(f.getParentFile());
    // delete in WFR
    wfr.delete(mediaPackageID, mediaPackageElementID);
    // todo check in WFR
  }

  @Override
  public URI put(String mediaPackageID, String mediaPackageElementID, String fileName, InputStream in)
          throws IOException {
    String safeFileName = toSafeName(fileName);
    final URI uri = wfr.getURI(mediaPackageID, mediaPackageElementID, fileName);
    notNull(in, "in");

    // Determine the target location in the workspace
    File workspaceFile = null;
    synchronized (lock) {
      workspaceFile = toWorkspaceFile(uri);
      FileUtils.touch(workspaceFile);
    }

    // Try hard linking first and fall back to tee-ing to both the working file repository and the workspace
    if (linkingEnabled) {
      // The WFR stores an md5 hash along with the file, so we need to use the API and not try to write (link) the file
      // there ourselves
      wfr.put(mediaPackageID, mediaPackageElementID, fileName, in);
      File workingFileRepoDirectory = workingFileRepositoryFile(WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX,
              mediaPackageID, mediaPackageElementID);
      File workingFileRepoCopy = new File(workingFileRepoDirectory, safeFileName);
      FileSupport.link(workingFileRepoCopy, workspaceFile, true);
    } else {
      try (FileOutputStream out = new FileOutputStream(workspaceFile)) {
        try (InputStream tee = new TeeInputStream(in, out, true)) {
          wfr.put(mediaPackageID, mediaPackageElementID, fileName, tee);
        }
      }
    }
    // wait until the file appears on the WFR node
    waitForResource(uri, HttpServletResponse.SC_OK, "File %s does not appear in WFR");
    return uri;
  }

  @Override
  public URI putInCollection(String collectionId, String fileName, InputStream in) throws IOException {
    String safeFileName = toSafeName(fileName);
    URI uri = wfr.getCollectionURI(collectionId, fileName);

    // Determine the target location in the workspace
    InputStream tee = null;
    File tempFile = null;
    FileOutputStream out = null;
    try {
      synchronized (lock) {
        tempFile = toWorkspaceFile(uri);
        FileUtils.touch(tempFile);
        out = new FileOutputStream(tempFile);
      }

      // Try hard linking first and fall back to tee-ing to both the working file repository and the workspace
      if (linkingEnabled) {
        tee = in;
        wfr.putInCollection(collectionId, fileName, tee);
        FileUtils.forceMkdir(tempFile.getParentFile());
        File workingFileRepoDirectory = workingFileRepositoryFile(WorkingFileRepository.COLLECTION_PATH_PREFIX,
                collectionId);
        File workingFileRepoCopy = new File(workingFileRepoDirectory, safeFileName);
        FileSupport.link(workingFileRepoCopy, tempFile, true);
      } else {
        tee = new TeeInputStream(in, out, true);
        wfr.putInCollection(collectionId, fileName, tee);
      }
    } catch (IOException e) {
      FileUtils.deleteQuietly(tempFile);
      throw e;
    } finally {
      IoSupport.closeQuietly(tee);
      IoSupport.closeQuietly(out);
    }
    waitForResource(uri, HttpServletResponse.SC_OK, "File %s does not appear in WFR");
    return uri;
  }

  @Override
  public URI getURI(String mediaPackageID, String mediaPackageElementID) {
    return wfr.getURI(mediaPackageID, mediaPackageElementID);
  }

  @Override
  public URI getCollectionURI(String collectionID, String fileName) {
    return wfr.getCollectionURI(collectionID, fileName);
  }

  @Override
  public URI moveTo(URI collectionURI, String toMediaPackage, String toMediaPackageElement, String toFileName)
          throws NotFoundException, IOException {
    String path = collectionURI.toString();
    String filename = FilenameUtils.getName(path);
    String collection = getCollection(collectionURI);
    logger.debug("Moving {} from {} to {}/{}", filename, collection, toMediaPackage, toMediaPackageElement);
    // move locally
    File original = toWorkspaceFile(collectionURI);
    if (original.isFile()) {
      URI copyURI = wfr.getURI(toMediaPackage, toMediaPackageElement, toFileName);
      File copy = toWorkspaceFile(copyURI);
      FileUtils.forceMkdir(copy.getParentFile());
      FileUtils.deleteQuietly(copy);
      FileUtils.moveFile(original, copy);
      if (!isStaticCollection(collection)) {
        FileSupport.delete(original.getParentFile());
      }
    }
    // move in WFR
    final URI wfrUri = wfr.moveTo(collection, filename, toMediaPackage, toMediaPackageElement, toFileName);
    // wait for WFR
    waitForResource(wfrUri, SC_OK, "File %s does not appear in WFR");
    return wfrUri;
  }

  @Override
  public URI[] getCollectionContents(String collectionId) throws NotFoundException {
    return wfr.getCollectionContents(collectionId);
  }

  private void deleteFromCollection(String collectionId, String fileName, boolean removeCollection)
          throws NotFoundException, IOException {
    // local delete
    final File f = workspaceFile(WorkingFileRepository.COLLECTION_PATH_PREFIX, collectionId, toSafeName(fileName));
    FileUtils.deleteQuietly(f);
    if (removeCollection) {
      FileSupport.delete(f.getParentFile());
    }
    // delete in WFR
    try {
      wfr.deleteFromCollection(collectionId, fileName, removeCollection);
    } catch (IllegalArgumentException e) {
      throw new NotFoundException(e);
    }
    // wait for WFR
    waitForResource(wfr.getCollectionURI(collectionId, fileName), SC_NOT_FOUND, "File %s does not disappear in WFR");
  }

  @Override
  public void deleteFromCollection(String collectionId, String fileName) throws NotFoundException, IOException {
    deleteFromCollection(collectionId, fileName, false);
  }

  /**
   * Transforms a URI into a workspace File. If the file comes from the working file repository, the path in the
   * workspace mirrors that of the repository. If the file comes from another source, directories are created for each
   * segment of the URL. Sub-directories may be created as needed.
   *
   * @param uri
   *          the uri
   * @return the local file representation
   */
  File toWorkspaceFile(URI uri) {
    // MH-11497: Fix for compatibility with stream security: the query parameters are deleted.
    // TODO Refactor this class to use the URI class and methods instead of String for handling URIs
    String uriString = UrlSupport.withoutQueryAndFragment(uri);
    String wfrPrefix = wfr.getBaseUri().toString();
    String serverPath = FilenameUtils.getPath(uriString);
    if (uriString.startsWith(wfrPrefix)) {
      serverPath = serverPath.substring(wfrPrefix.length());
    } else {
      serverPath = serverPath.replaceAll(":/*", "_");
    }
    String wsDirectoryPath = Paths.get(wsRoot, serverPath).toString();
    File wsDirectory = new File(wsDirectoryPath);
    FileSupport.requireWithinRoot(wsDirectory, new File(wsRoot));
    wsDirectory.mkdirs();

    String safeFileName = toSafeName(FilenameUtils.getName(uriString));
    if (StringUtils.isBlank(safeFileName)) {
      safeFileName = UNKNOWN_FILENAME;
    }
    return new File(wsDirectory, safeFileName);
  }

  /**
   * Return a file object pointing into the workspace. The path components (media package and
   * element identifiers) are checked to stay within the workspace root (see
   * {@link FileSupport#requireWithinRoot(File, File)}).
   *
   * @throws IllegalStateException
   *         if the file is outside the workspace root
   */
  private File workspaceFile(String... path) {
    return FileSupport.requireWithinRoot(Paths.get(wsRoot, path).toFile(), new File(wsRoot));
  }

  /**
   * Whether files of the working file repository can be accessed directly on the file system, which needs a path and
   * a URL prefix.
   */
  private boolean hasPathMappable() {
    return pathMappable != null
        && StringUtils.isNotBlank(pathMappable.getPathPrefix())
        && StringUtils.isNotBlank(pathMappable.getUrlPrefix());
  }

  /**
   * Return a file object pointing into the working file repository.
   *
   * @throws IllegalStateException
   *         if the file is outside the working file repository root
   */
  private File workingFileRepositoryFile(String... path) {
    return FileSupport.requireWithinRoot(
            Paths.get(pathMappable.getPathPrefix(), path).toFile(),
            new File(pathMappable.getPathPrefix()));
  }

  /**
   * Returns the working file repository collection.
   * <p>
   *
   * <pre>
   * http://localhost:8080/files/collection/&lt;collection&gt;/ -> &lt;collection&gt;
   * </pre>
   *
   * @param uri
   *          the working file repository collection uri
   * @return the collection name
   */
  private String getCollection(URI uri) {
    String path = uri.toString();
    if (path.indexOf(WorkingFileRepository.COLLECTION_PATH_PREFIX) < 0) {
      throw new IllegalArgumentException(uri + " must point to a working file repository collection");
    }

    String collection = FilenameUtils.getPath(path);
    if (collection.endsWith("/")) {
      collection = collection.substring(0, collection.length() - 1);
    }
    collection = collection.substring(collection.lastIndexOf("/"));
    collection = collection.substring(collection.lastIndexOf("/") + 1, collection.length());
    return collection;
  }

  private boolean isStaticCollection(String collection) {
    return staticCollections.contains(collection);
  }

  @Override
  public Optional<Long> getTotalSpace() {
    return Optional.of(new File(wsRoot).getTotalSpace());
  }

  @Override
  public Optional<Long> getUsableSpace() {
    return Optional.of(new File(wsRoot).getUsableSpace());
  }

  @Override
  public Optional<Long> getUsedSpace() {
    return Optional.of(FileUtils.sizeOfDirectory(new File(wsRoot)));
  }

  @Override
  public URI getBaseUri() {
    return wfr.getBaseUri();
  }

  @Reference
  public void setRepository(WorkingFileRepository repo) {
    this.wfr = repo;
    if (repo instanceof PathMappable) {
      this.pathMappable = (PathMappable) repo;
      logger.info("Mapping workspace to working file repository using {}", pathMappable.getPathPrefix());
    }
  }

  @Reference
  public void setTrustedHttpClient(TrustedHttpClient trustedHttpClient) {
    this.trustedHttpClient = trustedHttpClient;
  }

  @Reference
  public void setSecurityService(SecurityService securityService) {
    this.securityService = securityService;
  }

  /** Replace the resolver for host names, which is meant for tests only. */
  void setHostResolver(UrlFetchGuard.HostResolver hostResolver) {
    this.hostResolver = hostResolver;
  }

  @Reference
  public void setServiceRegistry(ServiceRegistry serviceRegistry) {
    this.serviceRegistry = serviceRegistry;
  }

  @Reference
  public void setOrganizationDirectoryService(OrganizationDirectoryService organizationDirectoryService) {
    this.organizationDirectoryService = organizationDirectoryService;
  }

  private static final long TIMEOUT = 2L * 60L * 1000L;
  private static final long INTERVAL = 1000L;

  private void waitForResource(final URI uri, final int expectedStatus, final String errorMsg) throws IOException {
    if (waitForResourceFlag) {
      HttpUtil.waitForResource(trustedHttpClient, uri, expectedStatus, TIMEOUT, INTERVAL)
          .fold(
              chuck(),
              status -> {
                if (!Objects.equals(status, expectedStatus)) {
                  final String msg = String.format(errorMsg, uri.toString());
                  logger.warn(msg);
                  chuck(new IOException(msg));
                }
                return null;
              }
          );
    }
  }

  @Override
  public void cleanup(final int maxAgeInSeconds) {
    // Cancel cleanup if we do not have a valid setting for the maximum file age
    if (maxAgeInSeconds < 0) {
      logger.debug("Canceling cleanup of workspace due to maxAge ({}) <= 0", maxAgeInSeconds);
      return;
    }

    // Warn if time is very short since this operation is dangerous and *should* only be a fallback for if stuff
    // remained in the workspace due to some errors. If we have a very short maxAge, we may delete file which are
    // currently being processed. The warn value is 2 days:
    if (maxAgeInSeconds < 60 * 60 * 24 * 2) {
      logger.warn("The max age for the workspace cleaner is dangerously low. Please consider increasing the value to "
              + "avoid deleting data in use by running workflows.");
    }

    // Clean workspace root directly
    RecursiveDirectoryCleaner.cleanDirectory(Paths.get(wsRoot), Duration.ofSeconds(maxAgeInSeconds));
  }

  @Override
  public void cleanup(Id mediaPackageId) throws IOException {
    cleanup(mediaPackageId, false);
  }

  @Override
  public void cleanup(Id mediaPackageId, boolean filesOnly) throws IOException {
    final File mediaPackageDir = workspaceFile(
        WorkingFileRepository.MEDIAPACKAGE_PATH_PREFIX, mediaPackageId.toString());

    if (filesOnly) {
      logger.debug("Clean workspace media package directory {} (files only)", mediaPackageDir);
      FileSupport.delete(mediaPackageDir, FileSupport.DELETE_FILES);
    }
    else {
      logger.debug("Clean workspace media package directory {}", mediaPackageDir);
      FileUtils.deleteDirectory(mediaPackageDir);
    }
  }

  @Override
  public String rootDirectory() {
    return wsRoot;
  }

  private class DeleteOnCloseFileInputStream extends FileInputStream {
    private File file;

    DeleteOnCloseFileInputStream(File file) throws FileNotFoundException {
      super(file);
      this.file = file;
    }

    public void close() throws IOException {
      try {
        super.close();
      } finally {
        if (file != null) {
          logger.debug("Cleaning up {}", file);
          file.delete();
          file = null;
        }
      }
    }
  }

  @Override
  public String getStorageName() {
    return "Workspace";
  }
}
