# Opencast 21: Release Notes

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
