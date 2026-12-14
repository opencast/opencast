# Opencast API Tests

End-to-end tests for the Opencast REST APIs, written as a [Bruno](https://www.usebruno.com/) collection.
They run in CI against a freshly built Opencast (see the step "run bruno tests" in
`.github/workflows/test-opencast-build.yml`) and can be run locally against any Opencast instance.

## Layout

| Path                                | Content                                                                        |
| ----------------------------------- | ------------------------------------------------------------------------------ |
| `bruno.json`                        | Collection name and the folders Bruno ignores (`node_modules`, `.git`)         |
| `collection.bru`                    | Basic auth for all requests with `{{username}}` and `{{password}}`             |
| `environments/local.bru`            | `baseUrl` and `searchBaseUrl` set to `http://localhost:8080`, user `admin`     |
| `environments/develop.bru`          | Same as `local.bru` for `https://develop.opencast.org`                         |
| `tests/**/*.bru`                    | One file per request                                                           |
| `tests/**/folder.bru`               | Folder name and its position in the run (`seq`)                                |
| `test.mp4`                          | Video uploaded by `ingest` (track, attachment) and `api_events` (track)        |
| `catalog.xml`                       | Dublin Core episode catalog uploaded by `ingest`                               |
| `mediapackage.zip`                  | Zipped media package for `addZippedMediaPackage`, contains only `manifest.xml` |
| `manifest.xml`                      | Copy of the manifest in `mediapackage.zip`, not used by any request            |
| `package.json`, `package-lock.json` | Bruno CLI version for `npm ci`, pinned with all its dependencies               |

Environment variables:

| Variable        | Meaning                                                                                 |
| --------------- | --------------------------------------------------------------------------------------- |
| `baseUrl`       | Admin node, used by all folders except `search`                                         |
| `searchBaseUrl` | Node running the search service, used by `search` (presentation node in a cluster)      |
| `username`      | User for basic auth, `admin` in both environments                                       |
| `password`      | Secret, never stored in the repository. Pass it with `--env-var` or enter it in the app |

## Running the Tests

### Command Line

```sh
cd test/e2e
npm ci
npx bru run tests -r --env local --env-var password=opencast
```

Run a single folder or a single request:

```sh
npx bru run tests/ingest -r --env local --env-var password=opencast
npx bru run tests/api/api_base/get_api.bru --env local --env-var password=opencast
```

Any environment variable can be overridden with `--env-var`, for example
`--env-var searchBaseUrl=http://localhost:8081` for a distributed setup.
Add `--reporter-html results.html` or `--reporter-junit results.xml` for a report.

The `develop` environment works the same way, but the tests create and delete data on develop.opencast.org.

### Bruno App

1. Install the Bruno desktop app from [usebruno.com](https://www.usebruno.com/).
2. Select **Open Collection** at the top left and choose the folder `test/e2e`.
3. Select `local` or `develop` as the environment at the top right.
4. Open the environment settings, go to secrets and enter the value of `password`.
5. Right-click the folder `tests` (or any folder below it), click **Run** and then **Recursive Run**, so the subfolders
   run as well.

## Writing Tests

### Independent Folders

Every folder is self-contained: it creates the data it needs, sets its own variables and deletes what it
created. No folder depends on another one, so each folder can be run on its own and the folders can run in any
order. 

### Order Within a Folder

Requests run in the order of their `seq` value, and later requests use variables set by earlier ones.
Folders that create a resource create it first, then read and modify it, send invalid requests and finally
delete it. `ingest` and `agents` are longer step-by-step flows.

Each folder describes its structure and where new requests go in the `docs` block of its `folder.bru`, which
the Bruno app shows in the folder's **Docs** tab.

### Rules

- Every folder deletes what it creates, so repeated runs do not leave data behind.
- Names of created resources must not collide with leftovers from earlier runs, for example by adding a
  random suffix in a pre-request script (see `api_groups/post_group.bru`).
- An invalid test is named after its valid counterpart with the suffix `_invalid`
  (`post_series.bru` and `post_series_invalid.bru`). When the valid request changes, update the invalid one too.
