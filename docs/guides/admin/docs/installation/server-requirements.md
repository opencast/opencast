Requirements
============

Hardware
--------

The resources Opencast needs highly depend on what and how much material you process on your cluster
and how you configured your Opencast.
Thus, treat this as a sensible starting point for testing out Opencast, nothing more.

Sensible requirements for an Opencast server:

- Virtual machine
- Four cores
- 8GB of memory

Additional notes about resources:

- Video processing is hard work and mostly profits from more CPU power
- More memory is only necessary for very large installations or with some special use-cases


Operating System
----------------

Opencast runs on Linux.
Which distributions and versions are supported depends on the installation method:

- [Debian and Ubuntu packages](debs.md)
- [Red Hat Enterprise Linux and derivatives packages](rpm-el.md)
- [Container images](docker-local.md)


Additional Services
-------------------

Opencast requires a few additional services.
They do not need to run on the same machine as Opencast:

- **OpenSearch 3.x** with the `analysis-icu` plugin, used as search index.
  See the [OpenSearch configuration](../configuration/searchindex/opensearch.md).
- **A database** for production use: MariaDB or PostgreSQL.
  The built-in H2 database is fine for testing, but cannot be upgraded or used in a cluster.
  See the [database configuration](../configuration/database.md).


Java
----

The Opencast packages and container images already come with the right Java version.
You only need to take care of this if you run Opencast in some other way.

This is a list of Opencast versions and the versions of OpenJDK they require:

| Opencast    | Java |
|-------------|------|
| ≥ 18.x      | 21   |
| 16.x - 17.x | 17   |
| 9.x - 16.x  | 11   |
| ≤ 9.x       | 8    |
