Basic Statistics
================

Opencast records basic information about how videos are used, like when they are played and which parts of them are
watched. This is used to calculate view counts. In a standard installation, nothing needs to be configured. This page
describes the few things you should know about if you run a cluster or a more customized setup.

The recorded data does not contain IP addresses or user agents. These are only used to derive an anonymous session
identifier, together with a secret that is replaced every day. Sessions can therefore not be linked across days.


Configuration
-------------

The configuration file is `etc/org.opencastproject.basicstatistics.BasicStatisticsService.cfg`.

Basic statistics are recorded by default. To stop recording them, set:

    enabled=false

Opencast then ignores the statistics that players and file servers send, and its own file server does not record file
fetches. Statistics recorded before stay available. Set this on all nodes: most statistics arrive at the presentation
nodes, as players send them there and the video files are served from there.

Paella 8 sends the statistics of the videos it plays. This is turned on by `org.opencast.paella.basicStatisticsPlugin`
in `etc/ui-config/<organization>/paella8/config.json`. To keep Paella from sending them, e.g. for a single organization,
set `enabled` to `false` there.

Statistical data may be incomplete or missing from before Opencast started collecting it. Users are told about this
using a threshold date. By default, this is the date statistics were first enabled on the server. To use a specific date
instead, set it in ISO format:

    completeness.threshold.date=2026-08-28

The threshold does not cover times in which statistics were disabled later on.

Everybody can send statistics to Opencast, as they come from the browsers of the viewers. To keep anyone from filling up the database, there are limits for what one client can send, in bytes: for a single request, and for all the requests of one IP address within a minute and within an hour. Anything above a limit is ignored. A limit of 0 means there is no limit. These are the defaults:

    ratelimit.request.bytes=8192
    ratelimit.minute.bytes=524288
    ratelimit.hour.bytes=8388608

Raw events are only kept in the database for a limited time, after which they are deleted, so the underlying table
does not grow forever. A limit of 0 means events are kept forever. The default is 7 days:

    raw.events.retention.days=7

Raw events that have not been aggregated or archived yet are kept regardless of this setting, e.g. while aggregation
is not running. This is logged as a warning. Aggregation and the archive record their progress in the database table
`oc_basic_statistics_consumer_progress`. If you uninstall aggregation for good, delete their rows from that table, or
raw events will never be deleted again.

### Raw event archive

Raw events are archived to disk once their day is complete, shortly after midnight (UTC), so that they can be kept for
much longer than in the database, e.g. for re-aggregation (see below). They take up roughly 15 bytes per raw event, or
about 0.6 GB per year at 3,000 views per day. Once raw events are deleted from the database, the archive holds the
only copy of them, so include it in your backups.

The archive is written by the admin node, by default to `basic-statistics-archive` in the storage directory. To put it
somewhere else, set this in `etc/custom.properties`:

    org.opencastproject.basicstatistics.archive.dir=/srv/opencast/basic-statistics-archive

There is one file per organization and day, `<organization>/<year>/<yyyy-mm-dd>.jsonl.gz`. Each line is one raw event
as JSON, e.g.:

    {"timestamp":"2026-12-14T10:00:15Z","session":-4632173409841203211,"itemType":"video","itemId":"…","eventType":"video:watched","eventPayload":{"from":0,"to":35000}}

The archive is configured in `etc/org.opencastproject.basicstatisticsaggregation.RawEventArchiver.cfg`. It is on by
default and keeps archived raw events forever. Like the database, it contains no IP addresses or user agents, and
sessions cannot be linked across days. To have archived days deleted after a while, set e.g.:

    retention.days=730

This should be much longer than the retention of raw events in the database, as the archive is useless otherwise.

If the archive is turned off, raw events are deleted from the database after their retention even if they were never
archived. Turning it back on later does not archive what was deleted in the meantime. Days archived before are kept
for their retention, and still used by re-aggregation.

### Re-aggregation

View counts and watch time are calculated from raw events continuously. To calculate them again for one item, e.g.
after a fix to how views are counted, an administrator can re-aggregate it:

    POST /basic-statistics-aggregation/video/reaggregate?itemId=<id>&from=2026-01-01&to=2026-01-31

Without `from` and `to`, all days are re-aggregated. Raw events are read from the archive for the days it holds, and
from the database for all others. Days for which neither has raw events keep their numbers. Re-aggregating a long
time takes a while, roughly 15 seconds per year archived at 3,000 views per day. This can be longer than the timeout
of a reverse proxy. The re-aggregation continues anyway, and is logged once it is done. Only one re-aggregation runs
at a time.

Requirements
------------

### One admin node

The secret mentioned above is created by the node running the admin interface (admin, admin and presentation, or
all-in-one) and is fetched from there by presentation nodes. Running more than one such node in a cluster is not
supported: each of them would create its own secret, and the same viewer would not get a consistent session identifier.

### Reverse proxy

If Opencast runs behind a reverse proxy:

- Pass the address of the client on in the `X-Forwarded-For` header. Without it, all viewers look like they come from
  the proxy, and are told apart only by their browser. Viewers with the same browser would be counted as one. The
  example in [Using Nginx](https/nginx.md) does this.
- Browsers send their statistics directly to `/basic-statistics/clientPush` on Opencast. If the player is not served
  from the same host as Opencast, the proxy has to allow these cross-origin (CORS) requests, including the preflight
  request that browsers send for them. This is not needed if the player is served by Opencast itself.


File Delivery by Another Server
-------------------------------

Opencast's static file server records which video files are delivered. If the files are delivered by something else,
Opencast does not see these requests. This is the case for example when a separate file server
like octoka is used. That server then has to report the deliveries to Opencast itself:

1. Create a user with the role `ROLE_BASIC_STATISTICS_TRUSTED_PUSH` (see
   [Authentication, Authorization and User Management](security.md)).
2. Configure the file server with the credentials of this user. It has to send its reports to
   `POST /basic-statistics/trustedPush`, and has to include the IP address and the user agent of the client that
   requested the file. The details are described in the
   [developer documentation](https://docs.opencast.org/develop/developer/architecture/basicstatistics/).

Anyone with these credentials can add arbitrary data to the statistics, so use a dedicated user, keep the credentials
secret and use HTTPS.

To stop Opencast's own static file server from recording file fetches, without affecting anything served through it,
set this in `etc/org.opencastproject.fsresources.StaticResourceServlet.cfg`:

    record.file.fetches=false
