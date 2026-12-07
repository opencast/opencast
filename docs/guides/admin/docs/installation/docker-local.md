Install via Containers
======================

Opencast provides official container images for each of its distributions. The images contain Opencast together with
the tools it uses for processing, like FFmpeg, and are available for `x86_64` and `arm64` Linux systems.

You can use any container engine that runs OCI images, for example [Docker](https://docs.docker.com/engine/install/)
or [Podman](https://podman.io/docs/installation). The examples below use `docker`. With Podman, use `podman` instead.

The images are published on [Quay](https://quay.io/organization/opencast) as `quay.io/opencast/<distribution>`, with
one tag per Opencast version:

```sh
docker pull quay.io/opencast/allinone:<version>
```

The distributions are the same as for the packages: `allinone` contains everything for running Opencast on a single
server, while `admin`, `adminpresentation`, `ingest`, `presentation` and `worker` are meant for
[installations across multiple servers](multiple-servers.md).


Try Opencast Locally
--------------------

The [opencast-docker repository](https://github.com/opencast/opencast-docker) contains compose files which start
Opencast together with everything it needs. They are the fastest way to get a local Opencast to try out.
They are not meant for production, though. For that, see [running Opencast in production](#running-in-production)
below.

Get the repository at the version you want to run. There is a branch for each Opencast version, e.g. `21.1`:

```sh
git clone -b <version> https://github.com/opencast/opencast-docker.git
cd opencast-docker
```

Then pick one of the example setups and start it:

```sh
docker compose -f compose/compose.allinone.h2.yaml up
```

| Compose file                                | Setup                                                    |
|---------------------------------------------|----------------------------------------------------------|
| `compose/compose.allinone.h2.yaml`          | all-in-one with the built-in H2 database                 |
| `compose/compose.allinone.h2+pyca.yaml`     | all-in-one with H2 and pyCA as capture agent             |
| `compose/compose.allinone.mariadb.yaml`     | all-in-one with MariaDB                                  |
| `compose/compose.allinone.postgres.yaml`    | all-in-one with PostgreSQL                               |
| `compose/compose.multiserver.mariadb.yaml`  | admin, presentation and worker with MariaDB              |
| `compose/compose.multiserver.postgres.yaml` | admin, presentation and worker with PostgreSQL           |

After downloading the images, all services start and you see their log output. Add `-d` to run them in the
background instead. Once Opencast has started, the admin interface is available at <http://localhost:8080>.
The username is `admin` and the password `opencast`.

The `down` command stops Opencast and removes the containers. The data is kept in volumes. To remove it as well, run
`down -v` instead.


Running in Production
---------------------

For a production system, you run the images with your own configuration. Compared to the local examples, you need to
take care of a few more things:

- **Database:** Use MariaDB or PostgreSQL. The built-in H2 database cannot be upgraded.
  See the [database configuration](../configuration/database.md).
- **OpenSearch:** Run OpenSearch 3.x with the `analysis-icu` plugin.
  See the [OpenSearch configuration](../configuration/searchindex/opensearch.md).
- **Storage:** Opencast keeps all of its data in `/data` inside the container. Mount a persistent volume or host
  directory there.
- **HTTPS:** Put a reverse proxy in front of Opencast. See the [HTTPS configuration](../configuration/https/index.md).

### Configuration

The most important settings can be set through environment variables, for example:

| Variable                                   | Setting                                                    |
|--------------------------------------------|------------------------------------------------------------|
| `ORG_OPENCASTPROJECT_SERVER_URL`           | URL under which Opencast is reachable                      |
| `ORG_OPENCASTPROJECT_SECURITY_ADMIN_USER`  | Username of the admin user                                 |
| `ORG_OPENCASTPROJECT_SECURITY_ADMIN_PASS`  | Password of the admin user                                 |
| `ORG_OPENCASTPROJECT_SECURITY_DIGEST_USER` | User for the communication between nodes and capture agents |
| `ORG_OPENCASTPROJECT_SECURITY_DIGEST_PASS` | Password of that user                                      |
| `ORG_OPENCASTPROJECT_DB_VENDOR`            | `H2`, `MariaDB` or `PostgreSQL`                            |
| `ORG_OPENCASTPROJECT_DB_JDBC_URL`          | JDBC URL of the database                                   |
| `ORG_OPENCASTPROJECT_DB_JDBC_USER`         | Database user                                              |
| `ORG_OPENCASTPROJECT_DB_JDBC_PASS`         | Database password                                          |
| `OPENSEARCH_SERVER_HOST`                   | Host name of OpenSearch                                    |

The [image documentation](https://github.com/opencast/opencast-docker#configuration) lists all of them.

For everything else, mount a directory with your configuration files to `/etc/opencast`. It only needs to contain the
files you changed. Opencast adds the default configuration for everything else on startup:

```sh
docker run -v /path/to/opencast-etc:/etc/opencast -v /path/to/data:/data quay.io/opencast/allinone:<version>
```

Then go through the [basic configuration](../configuration/basic.md). You can skip the settings you already set via
environment variables.

### Multiple Servers

For an installation across multiple servers, run the `admin`, `presentation` and `worker` images (or other
distributions) instead of `allinone`. Additionally set:

- `PROP_ORG_OPENCASTPROJECT_ADMIN_UI_URL` to the URL of the admin node
- `PROP_ORG_OPENCASTPROJECT_ENGAGE_UI_URL` to the URL of the presentation node

All nodes need to share the same storage in `/data`, e.g. via NFS. The `compose.multiserver.*.yaml` examples show how
the nodes are connected. For the general set-up, follow the guide for
[installations across multiple servers](multiple-servers.md).

### Upgrading

To upgrade, change the image tag to the new version. Before upgrading to a new major version, read the
[upgrade guide](../upgrade.md).
