# Opencast 20: Release Notes

## Opencast 20.9

This version contains fixes for a number of security issues, one of which is rated as critical. The fixes are listed
in order of severity rating:

- [GHSA-9m94-vvf2-qqjh](https://github.com/opencast/opencast/security/advisories/GHSA-9m94-vvf2-qqjh) -
  Cross-tenant session takeover via `Host` header in multi-tenant installations: sessions are not bound to the
  organization they were created for
- [GHSA-fwrq-qw6f-pj2g](https://github.com/opencast/opencast/security/advisories/GHSA-fwrq-qw6f-pj2g) -
  Server-side request forgery through unvalidated URL parameters in the ingest service
- [GHSA-mv52-7v2w-g84f](https://github.com/opencast/opencast/security/advisories/GHSA-mv52-7v2w-g84f) -
  Arbitrary local file read through a case-sensitive `file://` scheme guard in the ingest service
- [GHSA-jfr5-74c4-m46h](https://github.com/opencast/opencast/security/advisories/GHSA-jfr5-74c4-m46h) -
  Ingest accepts the media package identifier of existing events without checking write access

This release changed some of the behavior of Opencast, please read the following descriptions carefully:

### Ingest Service Element Locations
The ingest service now refuses a media package if one of its elements is located at a file of
Opencast other than the one the ingest service stored for it. This affects the media packages
passed to the `ingest` and `schedule` endpoints as the `mediaPackage` parameter.

A media package handed in by a user may name any location for its tracks, catalogs and
attachments. Opencast reads files of the working file repository, the asset manager and the
download server directly if a location points there, and the cleanup at the end of a workflow
deletes the files of the working file repository the elements point at. A media package naming the
location of a file which belongs to another media package could hence be used to read or delete
that file without permission to access the event it belongs to.

An element is refused if its location

- is on one of Opencast's own hosts, which are the nodes registered in the service registry, the
  servers of the organizations, the working file repository and the download server
  (`org.opencastproject.download.url`), unless it is the location the working file repository
  gave the element when it was added to this media package, or
- has a path starting with `/assets/assets/`, whatever its host, since this is the path of the
  files of the asset manager.

The request is answered with status 400 and a message naming the element. Locations anywhere else
are not affected. They are downloaded like any other URL supplied by a user.

Clients which build a media package through the ingest endpoints (`createMediaPackage`,
`addTrack`, `addCatalog`, `addAttachment` and so on) and ingest the media package these
return are not affected, and neither are `addMediaPackage` and `addZippedMediaPackage`. Clients
are affected if they

- change the identifier of the media package in the XML after elements have been added to it. Use
  `createMediaPackageWithID` to create the media package under the intended identifier instead.
- hand in a media package whose elements already refer to files of Opencast, for example one
  retrieved from the asset manager or from a publication. Leave these elements out. If the media
  package is ingested under the identifier of a scheduled event, Opencast adds the elements of
  that event itself.

### Ingest service URL scheme restrictions
The ingest service now accepts only `http` and `https` URLs for the URL-valued parameters of its
endpoints. This affects `mediaUri`, `episodeDCCatalogUri` and `seriesDCCatalogUri` of
`addMediaPackage` as well as the `url` parameter of `addTrack`, `addPartialTrack`,
`addCatalog` and `addAttachment`.

Opencast already refused to fetch `file://` URLs, but that check compared the URL as a string and
was therefore case sensitive: a URL written as `FILE://...` was not recognized as a local file and
its content was read from the local file system and added to the media package. Other schemes which
Java can resolve, such as `ftp://` and `jar:`, were not checked at all. The scheme is now compared
case insensitively against `http` and `https`, and everything else is rejected. URLs without a
host part (e.g. `http:example.org/file.mp4`) are rejected as well.

Deployments that ingest media through `ftp://` URLs, or that pass local file paths as `file://`
URLs, have to serve those files over HTTP instead.

### Internal URL signing
When Opencast downloads the file of a media package element, it now signs the request only for
its own file locations: the working file repository, the asset manager, the download server
configured as `org.opencastproject.download.url` and the published files the nodes of the cluster
serve below `/static`. Downloads from other URLs are no longer signed, even if a URL signing key
matches them. The same goes for authenticating with the system account.

The location of a file may come from a media package a user handed in. Signing a request for
whatever location a key matches would let such a user have Opencast download a file protected by
stream security on their behalf.

If workflows need to download files from another server protected by stream security, serve those
files from the configured download URL.

In a cluster, a node which distributes a file gives it a location below its own download URL, and
other nodes download it from there, for example to add a published event to the search index. This
works without further configuration as long as the download URL is the default, ie `/static` on
the node itself. If published files are served from another host, set
`org.opencastproject.download.url` to the same value on all nodes, so that every node recognizes
the location of these files.

### Workflow starts only with write Access
Starting a workflow on an existing event now requires write access to that event. Before, any user
who was able to hand in a media package could start a workflow on it, whatever the event its
identifier belongs to.

The identifier of a media package can be chosen by whoever hands it in, for example when
ingesting. Using the identifier of an existing event, a user holding an ingest role could have a
workflow process and replace the event of someone else without being allowed to modify it.

A workflow is started on an existing event only if the current user

- is a global administrator, or
- is an administrator or a capture agent of the organization the event belongs to, or
- is granted the `write` action by the access control list of the event.

Media packages whose identifier does not belong to an existing event are not affected, so
ingesting new recordings works as before, and so does ingesting the recording of a scheduled event
by a capture agent.

This applies wherever a workflow is started:

- Ingesting a media package under the identifier of an existing event. The ingest endpoints answer
  with status 403.
- Starting a workflow through the External API (`POST /api/workflows`) or as a task in the admin
  interface. Read access to the event used to be sufficient for this.
- The `start-workflow` workflow operation, which starts the workflow as the user of the workflow
  it is part of.

Users and integrations which start workflows on events they can read but not modify need to be
granted the `write` action on these events.

### Ingest service blocked networks
The ingest service no longer fetches URLs which point at addresses that cannot be reached from the
internet. This affects the URL-valued parameters of its endpoints: `mediaUri`,
`episodeDCCatalogUri` and `seriesDCCatalogUri` of `addMediaPackage` as well as the `url`
parameter of `addTrack`, `addPartialTrack`, `addCatalog` and `addAttachment`.

These URLs are supplied by the requesting user and were fetched by Opencast without checking where
they point, which allowed anyone holding an ingest role to make Opencast read from services on its
own host or local networks, such as the search index or a cloud metadata service, and to store the
response as a media package element.

Opencast now resolves the host of such a URL and refuses the request if it resolves to an address in
one of the blocked networks. The blocked networks are configurable through the new
`org.opencastproject.security.fetch.blocked.networks` option in `etc/custom.properties` and
default to the loopback, link local, private, unique local, carrier grade NAT, multicast and
reserved ranges. A host is refused if any of its addresses is blocked, and Opencast connects to the
addresses it has checked only, so that a host name cannot point somewhere else by the time the
connection is made. Redirects are now followed by Opencast itself so that the target of every hop is
checked as well, and the credentials configured through `org.opencastproject.download.source` are
re-evaluated for every hop so that a redirect cannot divert them to another host. The catalog passed
as `episodeDCCatalogUri` is now fetched once instead of twice.

The same applies to the series catalogs and the series access control list of a media package passed
to `ingest`: Opencast fetches them from the locations given in the media package to create or
update the series, and these locations are now checked in the same way.

Opencast's own hosts, which are the nodes registered in the service registry and the servers of the
organizations, stay reachable regardless of these settings. A URL passed to the ingest endpoints is
however fetched without the credentials of Opencast, like any other HTTP client would fetch it. A
URL pointing at one of Opencast's own hosts hence works only for files which can be read there
without logging in, such as published files which are not protected by stream security. Files of
the working file repository or the asset manager can no longer be ingested by passing their URL.

Deployments which ingest media from a server on a private network must add that network to the new
`org.opencastproject.security.fetch.exempt.networks` option, or they will no longer be able to
fetch from it. Setting the list of blocked networks to an empty value restores the previous
behaviour of fetching from any reachable address.

### Workspace blocked networks
The workspace no longer downloads files from addresses that cannot be reached from the internet.
The workspace is what fetches the files of a media package for the services working on them, from
the locations the media package gives for its tracks, catalogs and attachments.

A media package can be handed in by a user, for example as the `mediaPackage` parameter of the
`ingest` endpoint, and may name any location for its elements. These were downloaded without
checking where they point, which allowed anyone who can hand in a media package to make Opencast
read from services on its own host or local networks during the workflow, and to have the response
processed and stored like any other element.

Opencast now resolves the host of such a location and refuses to download from it if it resolves to
an address in one of the blocked networks. These are the networks the ingest service refuses to
fetch from as well, configured through the `org.opencastproject.security.fetch.blocked.networks`
option in `etc/custom.properties`, which defaults to the loopback, link local, private, unique
local, carrier grade NAT, multicast and reserved ranges. A host is refused if any of its addresses
is blocked, Opencast connects to the addresses it has checked only, and it follows redirects itself
so that the target of every hop is checked as well. Only `http` and `https` locations are
downloaded.

Opencast's own hosts stay reachable regardless of these settings. For the workspace these are the
nodes registered in the service registry, the servers of the organizations, the working file
repository and the download server (`org.opencastproject.download.url`). Deployments whose media
packages refer to files on another server on a private network must add that network to the
`org.opencastproject.security.fetch.exempt.networks` option, or workflows will no longer be able
to download those files. Setting the list of blocked networks to an empty value restores the
previous behaviour of downloading from any reachable address.

## Opencast 20.8

In addition to some bug fixes, this version contains fixes for a number of security issues, one of which is
rated as critical. The fixes are listed in order of severity rating:

- [[GHSA-r564-vg65-44h9](https://github.com/opencast/opencast/security/advisories/GHSA-r564-vg65-44h9)] -
  Tenant administrator can escalate to global administrator
- [[GHSA-363f-fqxp-8h5g](https://github.com/opencast/opencast/security/advisories/GHSA-363f-fqxp-8h5g)] -
  Arbitrary process execution on the media worker via the VideoGrid REST endpoint
- [[GHSA-qcxr-w4w3-6xgr](https://github.com/opencast/opencast/security/advisories/GHSA-qcxr-w4w3-6xgr)] -
  Anonymous disclosure of series metadata and access control lists due to a defunct permission check
- [[GHSA-4w8f-xx35-m736](https://github.com/opencast/opencast/security/advisories/GHSA-4w8f-xx35-m736)] -
  Privilege escalation to ROLE_SUDO via missing system-role check
- [[GHSA-pr67-6vm7-2xx9](https://github.com/opencast/opencast/security/advisories/GHSA-pr67-6vm7-2xx9)] -
  Missing ownership check lets authenticated users attach their jobs to other users' job trees

This version also fixes the login redirect for anonymous users opening protected `index.html` pages, e.g. of the editor
or Studio. Instead of being sent to the login page, they got an HTTP 403 error
([#8368](https://github.com/opencast/opencast/issues/8368)).
If you maintain your own security configuration in `etc/security/`, change the entry `**/index.html` in the list
`redirectingPathPatterns` to `/**/index.html`.

The HTTP request header `X-Opencast-Matterhorn-Current-Job-Id` is now only honored for requests that have the
global admin role (`ROLE_ADMIN`). For all other requests the header is ignored. Opencast uses this header for
its own requests between the nodes of a cluster, which are authenticated as the system user and keep working
as before. An invalid value in this header is now ignored as well instead of causing an HTTP 500 response.

No action is required unless a custom integration sends this header with a non-admin account.

## Opencast 20.7

This version fixes a bug introduced with the security fixes in Opencast 20.6:

- [#8313](https://github.com/opencast/opencast/pull/8313)
  admins were no longer able to delete events

## Opencast 20.6

In addition to the usual collection of bug fixes and minor improvements for Opencast and the admin interface,
this version contains important security fixes:

- [GHSA-x4wc-h58f-2wm9](https://github.com/opencast/opencast/security/advisories/GHSA-x4wc-h58f-2wm9)
  Unauthenticated reflected XSS in the REST documentation endpoint (/docs.html)
- [GHSA-gr3h-hxr8-phqm](https://github.com/opencast/opencast/security/advisories/GHSA-gr3h-hxr8-phqm)
  Server-side template injection via workflow properties in FreeMarker-rendered workflow operation settings
- [GHSA-qqqp-5j2v-jvfp](https://github.com/opencast/opencast/security/advisories/GHSA-qqqp-5j2v-jvfp)
  Cross-tenant exposure of playlists in multi-organization installations
- [GHSA-87w3-phwh-q8vx](https://github.com/opencast/opencast/security/advisories/GHSA-87w3-phwh-q8vx)
  Path traversal through unvalidated media package and element identifiers leading
  to arbitrary file write, deletion, and remote code execution
- [GHSA-jrcq-hch7-gvv5](https://github.com/opencast/opencast/security/advisories/GHSA-jrcq-hch7-gvv5)
  Unconditional Trust of X-Forwarded-* Headers (No Trusted-Proxy Allowlist)
- [GHSA-hgqh-jpvg-xx9f](https://github.com/opencast/opencast/security/advisories/GHSA-hgqh-jpvg-xx9f)
  Users can delete events they only have read access to

This release changed some of the behavior of Opencast, please read the following descriptions carefully:

### Media package identifier verification
Media package and media package element identifiers are now validated for path traversal when a
media package is ingested or otherwise parsed from XML. The validation covers the media package
identifier and the identifiers of all of its elements, including the tracks, attachments and
catalogs nested inside a publication. Identifiers that are empty, that consist of the current or
parent directory reference (`.` or `..`), or that contain a path separator (`/` or `\`)
are rejected; such identifiers could be used to read, write or delete files outside the
configured storage roots. A `..` sequence *inside* an identifier (e.g. `track..1`) is a
harmless literal file system name and keeps working. Media packages with an explicitly empty
identifier (`id=""`) are rejected at the parse boundary; media packages without an `id`
attribute at all keep working and receive a generated identifier.

Note for existing data: media package or element identifiers that contain a path separator (e.g.
DOI-style ids like `10.0000/2`), or that are empty or consist of `.` or `..`, were
accepted by some Opencast versions, but are now rejected at the parse boundary. Media packages
with such identifiers can no longer be loaded - events or snapshots that use them cannot be
listed or retracted through the API. If your deployment uses such identifiers, the affected
events must be dealt with before the upgrade; the upgrade guide has queries for finding them. Operations that load
several media packages no longer fail because of a single affected one: when the search index is rebuilt, when the
search service fills in missing series ids at start-up, when a series is loaded, and when the asset manager
rebuilds its index or loads several snapshots at once (e.g. all snapshots of a series), an
affected media package is skipped and an error is logged.

The working file repository rejects unsafe identifiers for media packages, elements,
collections and file names in every operation that resolves a path, including the read-only
collection operations (size, contents, cleanup). The file system asset stores reject unsafe
organization, media package and element identifiers and, for deletions, additionally verify
that the target is exactly the media package directory (or one of its version sub-directories)
below the store root. The download and the streaming distribution services reject publication
channel identifiers that are empty, `.` or `..` or contain a path separator, and verify that
every resolved file system path stays within the organization's distribution subtree (the checks
are lexical, so deployments that keep parts of the storage tree in symlinked directories, e.g.
on separate mounts, keep working). The download distribution service also rejects distribute and
retract operations in which the publication URI of an element does not refer to the channel and
media package of the operation, as well as retractions whose target is not a regular file, and the streaming
distribution service derives the location of a SMIL file from the channel, the media package and the element flavor
instead of parsing it from the element URI; it no longer distributes an element whose URI already points to the
streaming server. The workspace rejects files that resolve outside its root.

The working file repository copy and move operations no longer delete a pre-existing
destination file when the operation fails; they report the failure instead.

### Freemaker template restrictions
The FreeMarker engine used to render templates (e.g. email templates or workflow operation settings
such as the publish URL pattern) is now restricted: templates can no longer instantiate Java classes
(`?new` built-in), access the Java API (`?api` built-in) or load other templates
(`#include`/`<#include>`, `#import`/`<#import>`). Templates that relied on these features now fail to
process; the failure is logged with details to `data/log/opencast.log`.

In addition, when template processing fails, the error message shown in workflow error output no
longer contains the template source and the data model; only the template name is shown. The full
details are available in the log.

There are no database schema or search index changes.

## Opencast 20.5

This version contains minor updates for Opencast and the admin interface submodule.
This release also updates Karaf to 4.4.12, which addresses some security issues.

## Opencast 20.4

This version contains addition updates for the admin and editor submodules, along with the usual collection of
bug fixes.

## Opencast 20.3

This version contains addition updates for the admin, editor, and studio submodules, along with the usual collection of
bug fixes.  There are two things worthy of special attention:

- [#7788](https://github.com/opencast/opencast/pull/7788) and [#7790](https://github.com/opencast/opencast/pull/7790),
  which fix several issues regarding captions and their processing.  If you are using the default workflows and
  captions were not working, these will fix it.  Remember to ensure that your workflow definitions are updated!
- Patches for [GHSA-m6c8-jcw2-5r25](https://github.com/opencast/opencast/security/advisories/GHSA-m6c8-jcw2-5r25) and
  [GHSA-6f53-jp7x-gg7p](https://github.com/opencast/opencast/security/advisories/GHSA-6f53-jp7x-gg7p), both from 20.2
  are now applied in Paella 7.  The original fixes were present in Paella 8, but not Paella 7.

## Opencast 20.2

This version contains addition updates for the admin, editor, and studio submodules, along with the usual collection of
bug fixes. There are three things worthy of special attention:

- [#7752](https://github.com/opencast/opencast/pull/7752) makes a change to a workflow, which will need to be manually
  applied by adopters if they are using the `output-background` configuration key.
- [GHSA-m6c8-jcw2-5r25](https://github.com/opencast/opencast/security/advisories/GHSA-m6c8-jcw2-5r25) resolves a XSS
  issue in Paella.
- [GHSA-6f53-jp7x-gg7p](https://github.com/opencast/opencast/security/advisories/GHSA-6f53-jp7x-gg7p) resolves a
  session fixation issue which allowed for account takeovers via malicious links.

Neither security issue requires any changes by adopters, and they are both dropin compatible with existing 20.x installs.

## Opencast 20.1

This release contains minor admin ui fixes and code cleanups. Also it adds `/play` route enhancements described below.

### Preserve query parameters on `/play` redirect

  The `/play` route now passes through query parameters to the target player URL.
  This allows parameters like `jwt=...` or `t=10` to be preserved
  when redirecting to the configured player.

  This is particularly useful for third-party integrations
  where authentication tokens (like JWTs) or specific player settings
  need to be passed through the redirect to the actual player interface,
  while preserving the ability to configure the exact player on the Opencast side.

  If a parameter with the same name already exists in the configured player path,
  the value from the request will be appended, creating a multi-valued parameter.
  This behavior ensures that parameters are never lost,
  though player implementations may need to handle multiple values if they occur.


## Opencast 20.0

### Features
- Opencast now supports chapters in videos. You can use the Editor to add, modify and publish chapters. [[Editor #1647](https://github.com/opencast/editor/pull/1647)]
  [[#7142](https://github.com/opencast/opencast/pull/7142)]

### Breaking Changes
- no breaking changes in this release

### Configuration Changes
- Paella 8 is now the default Paella version.  Paella 7 is scheduled for removal in Opencast 21. [[#7214](https://github.com/opencast/opencast/pull/7214)]
- The circular dependency between index and list providers has been eliminated. The configuration for the ACL additional
  actions list provider has been moved to the organization configuration. [#7128](https://github.com/opencast/opencast/pull/7128)
- JMX beans appear to be unused, and there are performance concerns surrounding JMX statistics. Therefore, they have
  been removed to simplify our code. [[#7317](https://github.com/opencast/opencast/pull/7317)]
- Disable service states by default. These tended to cause more issues in modern systems.  Functionality is still
  present, just disabled by default. [[#7450](https://github.com/opencast/opencast/pull/7450)]
- The configuration option "heartbeat.interval" was removed from `etc/org.opencastproject.serviceregistry.impl.JobDispatcher.cfg`
  Furthermore, only dispatching nodes will have a heartbeat from now on. [[#7311](https://github.com/opencast/opencast/issues/7311)]
- All capture agent inputs are now preselected when scheduling a new event in the Admin UI [[Admin Interface #1566](https://github.com/opencast/opencast/issues/1566)]
- Whether you were uploading or scheduling a new event in the Admin UI, the "Create Event" modal would always offer you
  workflows tagged with either "upload" or "schedule". Now if you are uploading, you only get workflows tagged with
  "upload". And if you are scheduling, you only get workflows tagged with "schedule". [[Admin Interface #1567](https://github.com/opencast/admin-interface/issues/1567)]
- A new config option to filter available roles in the Admin UI access policy dropdowns was added. Allows you to
  effectively remove catgories of roles (like ROLE_GROUP) from the dropdowns to make them more usable.
  [[Admin Interface #1561](https://github.com/opencast/admin-interface/issues/1561)]
  [[#7541](https://github.com/opencast/opencast/pull/7541)]
- The editor thumbnail view has been improved. [[Editor #1663](https://github.com/opencast/editor/pull/1663)]

For more details, please take a look at the [full changelog](changelog/opencast-20.md). If you want to update Opencast
from a previous version, you should also read the [upgrade guide](upgrade.md).

## Release Schedule

| Date           | Phase                    |
|----------------|--------------------------|
| April 15, 2026 | Release Branch Cut       |
| Mai 15, 2026   | Release of Opencast 20.0 |


## Release Managers

- Martin Wygas (elan e.V.)
- Sascha Nösberger (University of Bern)
