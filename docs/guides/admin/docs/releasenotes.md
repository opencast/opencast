# Opencast 21: Release Notes

## Opencast 21.2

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

## Opencast 21.1

In addition to some bug fixes, this version contains fixes for a number of security issues, two of which are
rated as critical. The fixes are listed in order of severity rating:

- [[GHSA-5hww-55f3-3fxf](https://github.com/opencast/opencast/security/advisories/GHSA-5hww-55f3-3fxf)] -
  LTI 1.1 launch authentication bypass via unknown consumer key (empty OAuth secret)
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

Add regex support for `match-value` in `configure-by-dcterm` operation
([#7840](https://github.com/opencast/opencast/pull/7840)).

The default workflows `fast` and `partial-publish` now retry a failed `publish-engage` operation once before failing.
Both workflows set `max-attempts: 2` on `publish-engage`, but without a `retry-strategy` this had no effect: a failed
operation was never retried, and since Opencast 21.0 this combination also logs a warning on every workflow run. The
operation now additionally sets `retry-strategy: retry`, so `max-attempts` takes effect as intended and the warning is
gone. If you use customized copies of these workflows, or other workflows that set `max-attempts` without a
`retry-strategy`, you may want to apply the same change. Otherwise `max-attempts` stays without effect.

If the ingest service cannot fetch content from a URL a client specified (e.g. the `mediaUri` of
`/ingest/addMediaPackage`, or the `url` of `/ingest/addTrack`, `/ingest/addPartialTrack`, `/ingest/addCatalog` and
`/ingest/addAttachment`), the request now fails with HTTP 400 instead of HTTP 500. This covers unreachable hosts, error
responses of the remote server, downloads which break off and URLs without a file name extension. The response body
names the URL (without user information or query) and the reason. Opencast logs a single warning instead of a stack
trace. Such a failure is now considered a problem of the request. It no longer puts the ingest service into the
`WARNING` state, or into the `ERROR` state if `max.attempts` is configured. Failures to store the downloaded content,
e.g. because the disk is full, still affect the service state.

The FreeMarker engine used to render templates (e.g. email templates or workflow operation settings such as the publish
URL pattern) is now restricted: templates can no longer instantiate Java classes (`?new` built-in), access the Java API
(`?api` built-in) or load other templates (`#include`/`<#include>`, `#import`/`<#import>`). Templates that relied on
these features now fail to process; the failure is logged with details to `data/log/opencast.log`.


For more details, please also take a look at the [full changelog](changelog/opencast-21.md).

## Opencast 21.0

For more details, please also take a look at the [full changelog](changelog/opencast-21.md). If you want to update Opencast
from a previous version, you should also read the [upgrade guide](upgrade.md).

### Features

- Lifecycle Management (beta). New modules let you define policies that regularly check which entities match a filter
  and then run predefined actions on them. The goal is to automate administrative tasks specific to your installation.
  This is a plugin and is disabled by default. To enable it, set `opencast-plugin-lifecycle-management = on` in
  `etc/org.opencastproject.plugin.impl.PluginManagerImpl.cfg`. #6139
- Asynchronous Whisper. Whisper can now optionally run fully asynchronously: a workflow starts the subtitle generation
  and finishes, and another workflow attaches the generated subtitles later. #7040
- Better search in Admin UI and Engage. Search in both was improved. This changed the index mappings, so an index
  rebuild is needed (see the OpenSearch 3 upgrade below, which requires one anyway). #7497
- External API 1.12.0. Returned metadata fields now have an optional listprovider attribute, so the API version was
  raised to 1.12.0. #7476
- Ingest multipart fix. addDCCatalog and discardMediaPackage now also accept `multipart/form-data` correctly. Before, a
  literal + in the flavor (or, for addDCCatalog, anywhere in the Dublin Core catalog) was silently turned into a space.
  The existing `application/x-www-form-urlencoded` handling has not changed. #8047
- Series subjects fix. The External API's `PUT /api/series/{id}/metadata` no longer rejects the subjects field with 404
  Not Found. #3491
- Search index ACL mapping fix. Custom ACL actions (e.g. annotate) in the opencast_search index are now mapped as
  keyword instead of text, which fixes fuzzy instead of exact role matching. This is an index mapping change: delete the
  opencast_search index and rebuild the search index for the fix to apply to existing data. #5925

### Breaking Changes

- OpenSearch 3.x is now required. Opencast now uses the OpenSearch 3.x client. Elasticsearch and OpenSearch 1.x/2.x are
  no longer supported. OpenSearch 3.x refuses indices whose segments were created before 2.0.0. Every existing Opencast
  index was created under Elasticsearch 7.10.2 or OpenSearch 1.x, so upgrading the OpenSearch node in place is not
  enough.
- Paella 7 removed. It was deprecated in Opencast 20. #7589
- Extended metadata in the External API must be indexed. If extended metadata is missing, run the Asset Manager index
  rebuild again.
- Case-sensitive condition keywords are now enforced. AND, OR, NOT, true and false in workflow conditions must be
  written exactly like this. This was always the rule, but a wrong case now makes the workflow fail instead of happening
  to work.

### Configuration Changes

- The community delete workflow, including its default configuration value, was renamed to retract-for-deletion to avoid
  confusion.
    `org.opencastproject.event.handler.SearchUpdatedEventHandler.cfg` has a new option to switch off checkAvailability
    after redistributing files when an event's series changes (e.g. metadata or ACL). This can improve performance. The
    default behavior has not changed.
- For detailed changes, see the upgrade guide.

## Release Schedule

| Date              | Phase                    |
| ----------------- | ------------------------ |
| October 14, 2026  | Release Branch Cut       |
| November 18, 2026 | Release of Opencast 21.0 |


## Release Managers

- Jonathan Lee Komar
- Matthias Neugebauer (shio solutions GmbH | University of Münster)
