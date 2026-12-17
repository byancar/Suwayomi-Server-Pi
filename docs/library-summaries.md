# Persistent library summaries

Migration M0070 creates two derived tables and the library_summaries view on H2 and PostgreSQL.
The original chapter and user tables remain authoritative. Back up the database before upgrading.

Each title has a manga_stats row. Chapter, chapter state and library membership triggers mark affected titles dirty in the writing transaction. Moving a chapter invalidates both titles. The view excludes dirty rows and joins manga_user_stats on both title and user. LibrarySummaryLoader additionally binds the authenticated user and batches only the requested chapter references. Missing rows, including titles without a mangauser record, use the existing field loaders.

A background worker locks up to eight dirty titles per transaction, refreshes their global statistics and every associated user's state, then clears the dirty flag. It waits three seconds between idle checks. Writes to the same title synchronize through that row. A failed refresh rolls back and the worker retries. A normal backup restore drains pending work. Synchronization uses the background worker.

An administrator can force a full rebuild after importing a database or repairing derived data.

```graphql
mutation {
  rebuildLibrarySummaries
}
```

The result is the number of titles marked for rebuilding. The operation can take time on large libraries. Readers use live queries while a title is pending. Check the backlog with `SELECT COUNT(*) FROM manga_stats WHERE dirty`.

The library benchmark in [library-benchmark.md](library-benchmark.md) describes how to compare cold and warm queries on a replica. Wait for the backlog to reach zero before measuring steady state. Also compare results during updates, when fallback is expected.
