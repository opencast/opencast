# Upgrading Opencast from 21.x to 22.x

This guide describes how to upgrade Opencast 21.x to 22.x.
In case you need to upgrade older versions of Opencast, please refer to the documentation of
[those versions](https://docs.opencast.org) first.

TODO

## Dropped Support for Enterprise Linux 8

There are no Opencast 22 RPM packages for Enterprise Linux 8 (RHEL, Rocky Linux, AlmaLinux, … 8). If you run Opencast
from RPM packages on Enterprise Linux 8, upgrade your operating system to Enterprise Linux 9 or 10 before upgrading to
Opencast 22.

## CAS Authentication Removed

Opencast no longer supports CAS authentication, and the `opencast-security-cas` feature no longer exists. If you
enabled CAS, do the following before upgrading:

- Switch to another authentication method, e.g. JWT-based authentication (for OpenID Connect) or Shibboleth/AAI.
- Remove the CAS beans and filters from your security configurations in `etc/security/`. Their classes no longer
  exist, so a configuration still using them fails to load, and Opencast then rejects every request.
- Remove `opencast-security-cas` from `featuresBoot` in `etc/org.apache.karaf.features.cfg`. Karaf silently ignores
  the missing feature, so this is only cleanup.

## Workflows Must Set retry-strategy and max-attempts Together

Opencast no longer installs a workflow definition with an operation that sets only one of `retry-strategy` and
`max-attempts`. An operation has to set both, with a `retry-strategy` of `retry` or `hold` and `max-attempts` of `2`
or more, or neither. A rejected workflow is missing after the upgrade, and ingests asking for it fall back to the
default workflow. Opencast logs an error for every rejected workflow, naming the operation.

Check your custom workflows in `etc/workflows/` before upgrading. For each operation that sets only one of the two
options, either add the missing one or remove the one that is there:

- `max-attempts` without `retry-strategy`: this was never retried before. Add `retry-strategy: retry` to have the
  operation retried, or remove `max-attempts` to keep the old behavior.
- `retry-strategy: retry` or `hold` without `max-attempts`: this was attempted twice before. Add `max-attempts: 2` to
  keep the old behavior.

## Configuration Changes

- The External API (API version 1.13.0 and newer) now returns at most 100 events from `/api/events` if the request does
  not specify a limit, and rejects limits larger than 10000 for `/api/events` and `/api/series` with
  `400 Bad Request`. Clients which do not request a specific API version get this behavior. Check integrations (for
  example LMS plugins) which expect `/api/events` to return all events in a single response: they have to page through
  the results using `limit` and `offset`. The response contains no total count, so a client can only tell that more
  results exist if it receives exactly as many results as it asked for. Clients which request API version 1.12.0 or
  older keep the previous behavior.
- Opencast now uses Apache HttpClient 5 instead of the end-of-life HttpClient 4 for all internal HTTP communication.
  Requests between nodes share a connection pool whose size can be configured with the new options
  `org.opencastproject.security.http.max.connections.per.route` and `org.opencastproject.security.http.max.connections`
  in `etc/custom.properties`. The digest nonce retry options `org.opencastproject.security.digest.nonce.*` keep their
  meaning but now trigger on a stale nonce reported by the server. External plugins using the `TrustedHttpClient`
  service must be migrated to the HttpClient 5 API (`ClassicHttpRequest`, `ClassicHttpResponse`, `getCode()`).

### New and Changed Options

- **HTTP idle timeout**
    - `etc/jetty-opencast.xml` has been removed. If you enabled it by setting `org.ops4j.pax.web.config.file` in
      `etc/org.ops4j.pax.web.cfg` to raise the HTTP idle timeout, remove that setting and configure the timeout with
      `org.ops4j.pax.web.server.connector.idleTimeout` (in milliseconds) in the same file instead.
- **Text analyzer filter**
    - The dictionary service modules have been removed and the text analyzer service now filters extracted texts
      itself. If you configured a custom `pattern` in
      `etc/org.opencastproject.dictionary.regexp.DictionaryServiceImpl.cfg`, move it to `filter.pattern` in
      `etc/org.opencastproject.textanalyzer.impl.TextAnalyzerServiceImpl.cfg`. The old configuration file is no longer
      used and can be removed.
