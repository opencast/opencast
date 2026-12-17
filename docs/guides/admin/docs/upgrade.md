# Upgrading Opencast from 21.x to 22.x

This guide describes how to upgrade Opencast 21.x to 22.x.
In case you need to upgrade older versions of Opencast, please refer to the documentation of
[those versions](https://docs.opencast.org) first.

TODO

## Dropped Support for Enterprise Linux 8

There are no Opencast 22 RPM packages for Enterprise Linux 8 (RHEL, Rocky Linux, AlmaLinux, … 8). If you run Opencast
from RPM packages on Enterprise Linux 8, upgrade your operating system to Enterprise Linux 9 or 10 before upgrading to
Opencast 22.

## Themes in Workflows

Series themes are now applied by the new workflow operation
[`apply-theme`](workflowoperationhandlers/apply-theme-woh.md). The `theme` operation and the workflows
`partial-theming`, `partial-theming-title-slide` and `partial-theming-watermark` have been removed. Workflows using
them fail with an error. If you use your own workflows, update them:

- Replace the `theme` operation, and everything that implemented the theme based on it, with `apply-theme`. In the
  default workflows, this means replacing the inclusion of `partial-theming` in `partial-publish` with:

    ```yaml
    - id: apply-theme
      exception-handler-workflow: partial-error
      description: Applying the series theme
      configurations:
        - source-flavors: '*/trimmed'
        - target-flavor: '*/themed'
    ```

- `apply-theme` always creates the target tracks, even without a theme or for audio-only events. Conditions on the
  `theme_*` workflow properties are no longer needed. The operation does not set these properties anymore.
- Captions and chapters are passed on as `captions/themed` and `chapters/themed` instead of `captions/shifted` and
  `chapters/shifted`.
- The files of the theme are no longer added to the media package as `branding/*` elements, and are therefore no
  longer archived with the event.
- The `subtitle-timeshift` operation has been removed. `apply-theme` shifts captions and chapters itself, so remove
  `subtitle-timeshift` from your workflows when switching to `apply-theme`.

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
