# Library benchmarks on Orange Pi

We tested branch `perf/library-instrumentation` based on `f7d66981` on December 17, 2026, using copies of the December 14 backup. We mounted the branch's JAR over the one in `suwayomi-local:2531-custom-h2-20261216`. The replica used two CPUs, 1,400 MiB of memory, a 768 MiB heap, KCEF disabled, a migrated H2 database and no extension APKs. Production continued running on the same host.

## Reproduce the measurements

1. Build with Java 21 and `./gradlew :server:shadowJar`. Copy `database.mv.db` and the matching `settings/migrations.xml` from an offline backup to a private temporary directory. Give each server a separate volume. Never open the live database. To test installed sources, include the same extensions in both replicas.
2. Mount the compiled JAR at `/opt/server.jar` and the copy at `/data` in the Orange Pi image. Set `JAVA_HEAP=768m` and `WEBVIEW=false`. For API tests, disable external networking and pass the JVM options below when creating the container. Keep SQL debug logging off and restrict access to logs and JFR recordings. JDBC instrumentation requires the default HikariCP pool. Acquisition time includes both waiting for and obtaining a connection.
3. Wait for `/health`, shut down cleanly after migrations finish and restart the replica. Run the benchmark from a Linux host with Docker, Python 3.10+, cgroups v2 and curl in the image.

```sh
export JAVA_TOOL_OPTIONS="-Dsuwayomi.libraryProbe=true -Dsuwayomi.tachidesk.config.server.webUIEnabled=false -XX:StartFlightRecording=filename=/data/server.jfr,settings=profile,dumponexit=true,maxsize=64m"
# Pass JAVA_TOOL_OPTIONS to the replica when creating it.
python3 scripts/benchmark.py REPLICA --runs 50 > run.jsonl
docker logs REPLICA 2>&1 | python3 scripts/library_metrics.py
docker stop -t 45 REPLICA
jfr summary REPLICA_DATA/server.jfr
jfr print --events jdk.ExecutionSample --stack-depth 1 REPLICA_DATA/server.jfr
```

The queries expand the fragments from WebUI-Pi commit `737f9d75`. Compare only matching request SHA-256 hashes. The `default` scenario opens the default category, `index` reads category membership, `category` selects the lowest non-default category ID and `library` removes the category filter. Use `--category` to pin an ID and `--scenario` to isolate a case after restart. Only the first request after restart is cold. The `changed` field counts responses that differed from the first in the same series. Curl timing includes loopback transfer and excludes Docker startup overhead for each command. Cgroup counters include helper processes.

For concurrent tests, start identical download and update queues on the replicas with controlled sources and separate local files. Verify that the queues remain active throughout the run. The `--load` values `downloads`, `updates` and `both` only label the workload. Alternate version order across at least three rounds before deploying an optimization.

For browser tests, install Playwright in a separate environment and run `python scripts/library_screen.py LIBRARY_URL --channel msedge --runs 3`. Use `--assets BUILD_DIRECTORY` to serve local assets on the API origin. The script measures navigation until the first visible card is actionable, using a trial click. The session needs access to a nonempty library. The script blocks requests to other hosts.

## GraphQL results

Both versions include instrumentation and narrower projections. B also loads sources and extensions together. Each scenario had one round of 50 warm requests. Responses stayed consistent within each series. We excluded A's first index run because it omitted the order variable. The repeat with ORDER overlapped another workload.

| Operation | Titles | A median / p95 (ms) | B median / p95 (ms) |
|---|---:|---:|---:|
| Default grid | 466 | 1,085 / 2,485 | 1,171 / 2,651 |
| Category | 30 | 164 / 248 | 180 / 242 |
| Library | 506 | 877 / 1,428 | 1,038 / 1,707 |
| Index with ORDER | 506 | 59 / 685 (concurrent) | 88 / 113 |

The first grid request took 12,937 ms in A and 10,197 ms in B. Across 153 batches, SourceDataLoader issued 5,253 queries in A and 153 in B. Median batch time fell from 446 to 290 ms. Missing APKs increase the cost of cache misses. Overall warm performance regressed in this round. Repeat the comparison before deployment.

In B, median batch times for chapter counts, last read and first unread were 738, 684 and 663 ms respectively. Median connection acquisition for the latest uploaded chapter took 275 ms. Batch intervals overlap. `library_metrics.py` calculates their union per request, excluding gaps and work outside loaders. For JDBC executions over 100 ms, `library_slow` records batch and statement position without SQL text or parameters. Executions outside batches have no resolver attribution.

Across the full measurement window, A and B consumed 294 and 310 CPU seconds respectively. Final memory was 738 and 642 MiB, with zero swap at both endpoints. Device 259:0 recorded about 6 MB of reads and 33 MB of writes in B. A's JFR recording captured 45,641 allocation samples, 183 garbage collections and 10,318 execution samples. The most frequent top frames were H2's Value.compareToNotNullable (1,047), RowDataType.compareSearchRows (646) and CacheLongKeyLIRS.Segment.find (634).

## SQL and indexes

Run `java -cp SERVER_JAR scripts/LibraryPlans.java OFFLINE_COPY.mv.db` with JDK 21. The tool uses temporary copies, creates missing M0069 indexes and disables result reuse. It inspects the index catalog, including M0061, M0067 and unique constraints. Each candidate ran separately with five warmups and 21 measurements on one CPU with a 620 MiB heap. These queries approximate the generated SQL. H2 reports scanCount per plan access, so adding the counts would overstate distinct rows.

| Candidate | Median µs before/after | scanCount before/after | Index used | Write and rollback ms before/after |
|---|---:|---|---|---:|
| Category by user and title ID | 369/373 | 49/49 | UC_CATEGORYMANGA_UNIQUE → candidate | 85/28 |
| Library addition date | 1,944/898 | 893/507 | FK_MANGAUSER_USER_ID → candidate | 518/252 |
| Title | 4,007/2,766 | 507+1,012 unchanged | MANGAUSER_USER_LIBRARY_MANGA and PK | 110/145 |
| Chapter order | 19,607/13,556 | 4+507 unchanged | CHAPTER_MANGA_SOURCE_ORDER and PK | 333/148 |
| User state | 95,087/84,100 | 25,854+49,627 unchanged | IDX_CHAPTER_MANGA and unique (chapter,user_id) | 199/128 |

The addition date, title and chapter order queries use ORDER BY. H2 did not report index sorted. All files remained at 333,578,240 bytes. Internal free space prevents estimating physical index size from file growth alone. Each write measurement included a single rollback of up to 500 rows. Category and user state tests reassigned the same key, limiting what they reveal about actual maintenance costs. Only the addition date changed the plan and reduced scans, saving about 1 ms. We added no migration.

The `compareChapterCountWithJdbc` test alternates Exposed and parameterized JDBC counts over 256 chapters in an H2 test database. One local run recorded medians of 431 and 211 µs respectively. A decision on ORM changes requires a comparison of the full aggregation on the replica.

## First usable screen and limitations

With headless Edge on Windows, a local WebUI-Pi build and the replica API reached through an SSH tunnel on an internal network, the first card became actionable after 16,222, 5,727 and 4,193 ms. Each run used a new browser context and the same JVM. Timings include the tunnel and Playwright routing overhead. The API ran with `webUIEnabled=false`. The replica had no external network access, installed extensions or controlled content servers. Tests with real downloads and source updates remain pending.

Repeat with instrumentation disabled to quantify JDBC proxy and JFR overhead. Keep JFR recordings, user data and full logs private.

## December 23, 2026 follow-up: server query reuse

This branch starts from `release/orangepi` at `e330e888` (`v2.4.2585-orangepi`), which already includes the server update evaluated in the follow-up study with H2 2.5.252. No version bump or migration was added.

Two server-side refinements from the follow-up recommendations were implemented:

- **Library-only chapter total.** [ChapterQuery.chapters](../server/src/main/kotlin/suwayomi/tachidesk/graphql/queries/ChapterQuery.kt) now counts `MANGAUSER` joined to `CHAPTER` for `user_id` with `in_library = true` when the caller selects `totalCount`, passes no `condition` and uses only `filter: { inLibrary: { equalTo: true } }`. Other filters, ordering, cursors, page bounds and node loading keep the existing query path. This targets Updates while a client still requests `totalCount`.
- **Shared per-manga aggregate.** [MangaType.chapters](../server/src/main/kotlin/suwayomi/tachidesk/graphql/types/MangaType.kt) now decides whether the selection surrounding the manga requests the per-user chapter statistics by inspecting that selection, including fragments, inline fragments and aliases. When it does, a `chapters { totalCount }` selection reuses `ChapterFlagCountForMangaDataLoader` instead of running `ChapterCountForMangaDataLoader`. This covers the nested `manga` of Updates loaded by `MangaDataLoader`; a selection with only the chapter count keeps the cheaper count loader.

`ChapterLibraryTotalQueryTest` and `MangaChapterStatsReuseTest` cover per-user isolation, general filters, the 0/149/150/151/450 chapter boundaries, fragments and aliases, top-level lists and the count-only path.

The WebUI changes recommended separately (the Updates operation without `totalCount` and lazy Library chapter selectors) belong in `Suwayomi-WebUI-Pi` and are not part of this repository. This branch adds no index or cache migration. Warm-replica acceptance thresholds and cold-start checks still need a run on the NAS copy.
