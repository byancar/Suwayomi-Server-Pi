# Suwayomi Server on Orange Pi

Technical notes for the `release/orangepi` branch of the `byancar/Suwayomi-Server` fork, dated December 14, 2026. See the [README](../README.md#orange-pi-arm64) for installation instructions and the [ARM64 workflow](../.github/workflows/release_orangepi.yml) for release details.

## Architecture

- The WebUI communicates with the Kotlin/Javalin server over GraphQL at `/api/graphql`. It loads images over HTTP. The WebView streams JPEG frames over WebSocket at `/api/v1/webview`.
- The `server` module integrates Mihon-compatible extensions, OkHttp, the download queue, and persistence through Exposed. `AndroidCompat` provides Android APIs and a bridge to Chromium for navigation.
- H2 is the default database. Its main file is `/data/database.mv.db`. The [optional Compose file](../orangepi/compose.postgres.yaml) uses PostgreSQL. Switching databases requires a migration or a restore.
- The Lite image runs Java 21 and the WebUI. Full adds Xvfb and enables KCEF. `CEFManager` prepares the binaries in `/data/bin/kcef` and initializes Chromium on the first WebView request. The persistent profile lives in `/data/cache/kcef`.
- [start.sh](../orangepi/start.sh) sets the JVM properties. The Balanced profile uses a 768 MiB heap and allows two concurrent sources. The container memory limit must also accommodate Chromium, native memory, and Xvfb.

## Build and distribution

From the repository root, run `make run` to start the server with the WebUI, `make build` to create the JAR, `make test` to run tests, and `make lint` to format the code. The Makefile selects the Gradle Wrapper for Windows or Linux.

A push to the release branch triggers a build using the full Git history and JDK 25 targeting Java 21. The commit count determines `N` in `v2.4.N`. CI checks offline download resolution, builds the Debian ARM64 package with SHA256SUMS, and tests the images on ARM64 runners. Each variant publishes to GHCR once its own tests pass.

After both images are published, CI tags the release commit as `v2.4.N-orangepi`. The suffix keeps Git tags separate from upstream releases.

The Node.js LTS version used by the full-image WebView test lives in `.nvmrc`. The package job copies it into the shared image artifact and the Docker jobs read it with `node-version-file` (they do not check out the repository). The Node.js pin is fork-specific: upstream syncs must not overwrite `.nvmrc` or this workflow setting. Update both together only as a deliberate maintenance change.

Only `CI Pull Request`, `Review upstream changes`, and `Package Suwayomi for Orange Pi` are active in this fork. The upstream `CI build` and `GitHub Wiki upload` workflows are disabled in the repository's Actions settings: syncing the upstream `master` mirror must not publish upstream preview artifacts or wiki pages. `Review upstream changes` runs weekly, on Mondays at 10:47 UTC, and has no push or manual trigger. The scheduled sync pushes that mirror with `GITHUB_TOKEN`, which does not trigger other workflows; do not push the mirror manually with a personal credential.

Upstream publishes `com.github.Suwayomi:android-jar:1.0.0` from its mutable `android-jar` branch without bumping the version. `build.gradle.kts` pins that Maven repository to commit `adb5578fe47f7098b861386635b53e5dec32ea46`, which matches the merged AndroidCompat sources and avoids Gradle reusing a stale cached jar. Move the pin forward with future AndroidCompat syncs.

| Variant | Rolling tag | Pinned tag |
| --- | --- | --- |
| Lite | `orangepi` | `orangepi-v2.4.N` |
| Full | `orangepi-full` | `orangepi-full-v2.4.N` |

The image repository is `ghcr.io/byancar/suwayomi-server`. Tags containing the full commit SHA are also available. Check the running image with `docker inspect suwayomi --format '{{.Config.Image}}'`. To deploy a new release, update the pinned tag in the NAS Compose file.

## Running on the NAS

The Orange Pi 4 Pro runs ARM64 Linux with about 4 GiB of RAM and NVMe storage. The production Compose file maps host port 5555 to server port 4567. FlareSolverr runs on the same network at `http://flaresolverr:8191`. Full uses the Balanced profile, a 2 GiB memory limit, 192 MiB of shared memory, and UID/GID 1000. The [reference Compose file](../orangepi/compose.yaml) uses different defaults.

| Container directory | Contents |
| --- | --- |
| `/data` | Database, settings, extensions, and WebUI |
| `/data/downloads` | Manga and thumbnails on a dedicated volume |
| `/data/local` | Local library |
| `/data/backups` | Automatic backups mapped to the legacy `data/backup` directory |
| `/backup` | Manual recovery copies |
| `/data/tmp` | JVM temporary files and chapters being assembled |

Before switching images, save the Compose file and stop only Suwayomi. Once H2 has shut down, copy the database, settings, and extensions. Validate the Compose file and run `docker compose up -d --no-deps suwayomi`. Check the version and compare the library and category counts with the previous counts. If the database is incompatible, stop the server and restore the backup before restarting with the previous image.

## Offline reading

`fetchChapterPages` checks `ChapterForDownload` and `ChapterDownloadHelper` before requesting pages from the source. Upstream's `StubSourceTable` retains a source's name and language after its extension is uninstalled, so `getSourceOrStub` can resolve the original `Name (LANGUAGE)` directory. `DirName.kt` falls back to the numeric directory, hashes for revisions 1 through 10, retained `SourceTable` metadata, and matching same-title directories by the manga's downloaded chapter names. Ambiguous candidates are not guessed. See the [directory tests](../server/src/test/kotlin/suwayomi/tachidesk/OfflineSourceDirectoryTest.kt) and the [fetchChapterPages regression tests](../server/src/test/kotlin/suwayomi/tachidesk/graphql/OfflineChapterReadingTest.kt).

## WebView and recovery

Error 21 occurs when `SingletonLock` points to a stale hostname and PID. Full uses `flock` on `/data/.suwayomi-full.lock` and records the owner in `/data/.suwayomi-full.owner`. Automatic recovery requires exclusive access and a matching owner. Xvfb uses `-displayfd` to select a free display after restarts.

For legacy profiles or profiles of unknown origin, stop the service, check the processes and mounts of every service using the volume, and copy the profile while preserving symlinks. Move only the `SingletonLock`, `SingletonCookie`, and `SingletonSocket` symlinks to the backup. Keep the profile, cookies, and database intact. If Docker still reports active processes, wait for them to exit before intervening. Recreating the container also clears stale display files from `/tmp`.

[test-profile.sh](../orangepi/test-profile.sh) uses a disposable volume to test concurrent access, restarts, hostname changes, abrupt shutdowns, and unknown owners. It checks a persistent file and JPEG frames. Real session persistence still needs verification.

## Troubleshooting Comix

Check `/health`, the WebUI root, the WebSocket, and the extension in that order. After recovery, the browser opened `https://comix.li/` and streamed images. The extension received HTML when its parser expected JSON for the popular titles query. To reproduce the issue, run `sources { nodes { id name lang } }` in GraphQL and call `fetchSourceManga` with the current ID, type `POPULAR`, and page 1. Check the extension version, HTTP status, and content type. Loading the home page alone does not confirm that the catalog works.

## Full v2.4.2523 validation

The `orangepi-full-v2.4.2523` image from commit `9fae73ea` passed [ARM64 CI](https://github.com/byancar/Suwayomi-Server/actions/runs/49310339184). The NAS deployment preserved the library and recovered from stale symlinks after container recreation. Error 21 did not recur.

- During one startup, a call from `libdbus` to `getenv` triggered a SIGSEGV. The JVM wrote its report to `/data/hs_err_pid7.log`. The cause remains under investigation. After an automatic restart, the service passed its health check and Comix resumed streaming frames through the WebView.
- The English Comix extension still received HTTP 403 from the API and tried to parse HTML as JSON when listing popular titles. The home page and scripts returned HTTP 200. Check the extension integration separately before attributing another failure to the profile.

## Library performance

See the [performance analysis and experiment plan](performance-orangepi.md) for an assessment of the architecture, library summaries, and latency targets.

Migration M0069 indexes the library by user and chapters by manga, chapter number, and tie-breaking fields. The library query uses a direct equality check for `condition.inLibrary = true`. A false value still includes titles without a user record. When a query requests `nodes.chapters.totalCount` alongside reading, download, or favorite counts, GraphQL reuses the aggregation from the request's DataLoader.

On an isolated H2 copy on the Orange Pi 4 Pro with 506 library titles and 65,437 chapters, the warm EXPLAIN ANALYZE time for the query that selects the IDs of the highest-numbered chapters fell from 297 to 35 ms. Selecting uncategorized library IDs took 12 ms, down from 22 ms. Each measurement represents a single run of simplified SQL. The full GraphQL query includes additional fields and may take longer.

H2 ignored the experimental category index. Tests of six chapter selection queries with two or four workers showed no consistent advantage for batches of 100, 250, or 500 IDs over a single batch of 506. We kept the existing DataLoader scheduling and Exposed warnings.

### GraphQL benchmark for Full on the NAS

On December 14, 2026, two isolated replicas using the Balanced profile and a 2 GiB limit queried the same 506 titles with totals, flags, and six chapter selectors. All 21 responses from each image had the same truncated hash. We measured the first query separately from the next 20. The p95 value is the 19th sample in ascending order.

| Image | First query | Warm median | Warm p95 | Cumulative container CPU time during the test |
| --- | ---: | ---: | ---: | ---: |
| v2.4.2523 | 5.142 s | 0.936 s | 1.846 s | 124.9 s |
| 62ba49e1 | 7.618 s | 0.902 s | 2.018 s | 142.1 s |

The new image used 809 MiB at the end of the test. The kernel did not report peak memory usage. The first startup includes the migration, and background tasks can affect timings. One run per image is insufficient to identify the cause of the regression. The median improved by 3.6%, below the 30% target. Production stayed on v2.4.2523. Before updating the NAS, repeat the tests with the migration already applied and alternate the order of the images.

## FlareSolverr and JSON responses

When FlareSolverr reports that it detected no challenge, the server validates the fallback 2xx response body before updating the User-Agent. The interceptor identifies JSON from the Accept header or the declared response content type. If Accept is missing or generic, it also checks for an `api` path segment or a `.json` suffix. Explicit requests for HTML still return HTML.

The server accepts raw JSON or JSON wrapped in a single standalone Chromium `pre` element. It discards the original error response headers. An `Invalid fallback` warning indicates an empty body or an incompatible format and includes the host and original status. HTTP 403 may persist even when the service is healthy. See `FallbackResponseTest` for local tests.

## Origin HTTP status

When FlareSolverr reports that it detected no challenge, the interceptor checks `solution.status` before using the body or cookies. Document errors end the attempt and report the host and HTTP status code. A status of 0 preserves the original code and triggers an unknown status warning. The interceptor does not automatically retry HTTP 429 responses. It displays `Retry-After` in seconds when available. The HTTP status of `POST /v1` describes only the internal service.

## Comix comparison on December 15, 2026

Mihon 0.21.3 displayed titles with Comix EN 1.6.70 on BlueStacks Pie64. Its preferred mirror was `comix.li`. The NAS used `comix.st` in production. Fresh Full replicas used `comix.li`, the Lite memory profile and isolated databases. The tests below used published images before the local diagnostic changes.

| Full build | Package | Result |
| --- | --- | --- |
| 2523 | Installed NAS JAR | 247 classes, popular titles failed with an IOException. The exact status was not captured. |
| 2529 | Installed NAS JAR | 247 classes preserved. Installation only. |
| 2529 | Keiyoushi JAR | 255 classes preserved. Popular titles returned HTTP 403. |
| 2529 | Keiyoushi APK | The JVM rejected converted bytecode in s1 with a bad operand stack type before catalog access. |

The NAS and published JARs share 198 byte-identical classes. Eight class names occur only in the NAS package and sixteen only in the published package. The archives passed CRC checks. Neither class count nor version alone establishes package equivalence. The official JAR loaded but did not restore catalog access. Search, details and chapters remain unverified on the replicas.

## APK conversion and installation validation

The original conversion failed JVM verification for 55 of the 233 classes in the English Comix 1.6.70 APK (SHA-256 `5eb7667c7651a6ae8efea78e3cd530a39254e321cc665acb21d51998e23f3d4e`). The DEX allocated a subclass and called an ancestor constructor. dex2jar 2.4.39 sometimes allocated the ancestor instead. See [Suwayomi issue 2612](https://github.com/Suwayomi/Suwayomi-Server/issues/2612).

ConstructorReader restores missing forwarding constructors before conversion. BytecodeEditor uses the extension's class hierarchy when recomputing stack frames. All 233 classes passed constructor verification on Java 21 without initialization. To include this integration test, set SUWAYOMI_TEST_APK to the APK path and SUWAYOMI_TEST_CLASS_COUNT to 233 before running the ConversionTest and ExtensionInstallTest suites. Without an APK the integration test is skipped.

The installer compares same-version JARs before replacing files. It keeps the previous loader and JAR until activation succeeds. Local tests cover failed activation, successful retirement, same-version differences, constructor chains, branch boundaries and existing constructors.

### ARM64 validation on December 15

A disposable Full 2529 container loaded 47 locally compiled classes ahead of the published server JAR, including experimental HTTP handling tested separately. The replica used an isolated database, the Lite memory profile and a 1350 MiB limit. No production volumes were mounted.

- The APK installed and produced 233 classes. A different JAR with the same version was rejected. The installed JAR hash and source ID survived restart.
- Comix popular titles still failed. The redacted diagnostics did not identify the error or HTTP status in this run. Search and chapter retrieval were not tested for Comix.
- MangaDex 1.6.7 returned 20 popular titles. Search found the selected title and the server loaded its details and nine chapters.
- Sampled memory ranged from 455.8 to 498.9 MiB. These readings do not establish peak usage. The replica was removed. A standalone release build and a production deployment remain untested.
