# Suwayomi performance on Orange Pi 4 Pro

December 14, 2026 · Branch `release/orangepi` · Docker Full ARM64

## Recommendation

**Keep Kotlin/JVM and measure the cost of opening the library before considering a rewrite.** GraphQL loaders may repeat work when computing statistics and selecting chapters for hundreds of titles. Measure how much time the database, JVM and WebUI each contribute.

Mihon/Tachiyomi extensions depend on the JVM, AndroidCompat and OkHttp. A Rust or Go rewrite would need to retain or replace that integration. Switching to Java would keep the JVM and the same queries. Measurements so far have not linked the latency to the programming language.

## Measurements

The [technical notes](memory.md#library-performance) compare Full v2.4.2523 with commit `62ba49e1`. The test used an H2 copy containing 506 library titles and 65,437 chapters, the Balanced profile, a 768 MiB heap and a 2 GiB container limit.

| Metric | v2.4.2523 | 62ba49e1 |
|---|---:|---:|
| Simplified SQL for highest chapter number | 297 ms | 35 ms |
| Simplified SQL for uncategorized titles | 22 ms | 12 ms |
| First GraphQL request | 5.142 s | 7.618 s |
| Median of the next 20 requests | 936 ms | 902 ms |
| P95 of the next 20 requests | 1,846 ms | 2,018 ms |

The SQL timings are single warm-cache samples. The GraphQL median improved by 3.6%, while the first request and p95 slowed down in this round. Startup included a migration. Repeat the comparison with the current version and an already migrated database. Concurrent queries overlap, so summing their durations overstates wait time. GraphQL timings also exclude WebUI rendering.

One idle sample showed 3,848 MiB of RAM on the NAS, 2,264 MiB available and 633 MiB of swap in use. Suwayomi used 738 MiB and 1.09% CPU. FlareSolverr used 532 MiB and 0.30% CPU. vmstat showed no swapping during the sample. Peak usage under load remains unknown.

## Experiments in priority order

1. **Measure the full request path.** Record a Java Flight Recorder profile on a replica, using a compatible JDK if needed. Correlate query counts and durations per DataLoader with connection waits, CPU, allocations, garbage collection pauses and I/O. Measure time to the first usable WebUI screen separately. See the [library benchmark](library-benchmark.md) for the follow-up measurements.
2. **Tune concurrency and logging.** Compare defaults with limits of two and four concurrent heavy loaders. Measure DEBUG logging overhead while retaining warnings and errors. The Balanced profile limits concurrent sources for downloads and updates. It leaves GraphQL concurrency unchanged. Batches of 100, 250 and 500 IDs showed no consistent advantage in the initial trial.
3. **Prototype precomputed statistics.** If repeated chapter reads dominate the profile, test the summaries below. Compare read improvements with the additional cost of writes, synchronization and rebuilding.
4. **Evaluate an in-memory cache.** Compare Caffeine limits of 32 MiB and 64 MiB with caching disabled. Measure hits, evictions, heap and latency. Separate entries by user and permissions, invalidate after mutations and avoid retaining entire chapters. Use HTTP and disk caching for covers.
5. **Reduce initial rendering work.** Test initial WebUI pages of 50 titles with ID, title, cover, progress, unread count and required categories. Load details on demand and virtualize the list. Preserve search, filters, counts and sorting across the entire library.
6. **Measure browser costs.** Track Full's KCEF and FlareSolverr's Chromium separately before use, during navigation and after sessions expire. Check remaining processes, native memory and Docker limits before changing settings.
7. **Compare H2 and PostgreSQL.** Run the [optional Compose configuration](../orangepi/compose.postgres.yaml) on a replica with the same data. Measure concurrent reads during updates, total memory including the database and maintenance costs. Keep H2 as the baseline.
8. **Reassess Rust.** Prototype a separate component only if profiling identifies image processing, thumbnails or CBZ handling as CPU bottlenecks. Include data transfer, memory for both processes and ARM64 maintenance in the comparison.

## Proposed library summaries

These tables are candidates for evaluation. The existing M0069 migration adds indexes.

| Proposed table | Key | Derived data |
|---|---|---|
| `MANGA_STATS` | `manga_id` | Chapter count, IDs of the latest uploaded, latest fetched and highest-numbered chapters, duplicate flag |
| `MANGA_USER_STATS` | `manga_id, user_id` | Unread, downloaded and bookmarked counts, IDs of the last read and first unread chapters |

Recompute only titles affected by chapter insertion or deletion, reading progress, bookmarks, downloads and synchronization. Preserve existing tie-breaking rules and count chapters without user state as unread. After a restore, rebuild summaries from the source data. Use existing queries for missing or stale summaries during the rebuild.

Test two accounts with different progress on the same title, empty titles, duplicates, tied dates and deletion of the selected chapter. Compare GraphQL responses with the existing implementation before enabling summary reads.

## Experimental targets and validation

| Metric | Initial target |
|---|---:|
| First GraphQL request after restart with migrated database | < 2 s |
| Warm median | < 250 ms |
| Warm p95 | < 500 ms |
| Idle Suwayomi | < 550 MiB |
| Idle FlareSolverr after session expiry | < 150 MiB |

Treat these targets as working hypotheses. For each change, alternate image order across at least three rounds using identical data, GraphQL fields and resource limits. Measure the first request separately and run at least 20 warm requests per round. Record median, p95, CPU, memory and swap. Repeat with downloads and source updates in progress.

Before updating the NAS, verify equivalent responses, user isolation and no consistent regression in first-open latency or p95. Keep a database backup and the exact image tags for rollback.
