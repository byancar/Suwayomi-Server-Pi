package suwayomi.tachidesk.server.database.migration

import de.neonew.exposed.migrations.helpers.SQLMigration
import suwayomi.tachidesk.graphql.types.DatabaseType
import suwayomi.tachidesk.server.serverConfig

@Suppress("ClassName", "unused")
class M0070_LibrarySummaries : SQLMigration() {
    override val sql =
        """
        CREATE TABLE IF NOT EXISTS manga_stats (
            manga_id INT PRIMARY KEY REFERENCES manga(id) ON DELETE CASCADE,
            dirty BOOLEAN NOT NULL DEFAULT TRUE,
            total_count INT, duplicates BOOLEAN, uploaded INT, fetched INT, highest INT
        );
        CREATE INDEX IF NOT EXISTS manga_stats_pending ON manga_stats(dirty, manga_id);
        CREATE TABLE IF NOT EXISTS manga_user_stats (
            user_id INT REFERENCES useraccount(id) ON DELETE CASCADE,
            manga_id INT REFERENCES manga_stats(manga_id) ON DELETE CASCADE,
            unread INT NOT NULL, downloads INT NOT NULL, bookmarks INT NOT NULL,
            last_read INT, latest_read INT, first_unread INT,
            PRIMARY KEY(user_id, manga_id)
        );
        CREATE INDEX IF NOT EXISTS manga_user_stats_by_manga ON manga_user_stats(manga_id);
        CREATE OR REPLACE VIEW library_summaries AS
            SELECT m.id AS manga_id, m.title, mu.user_id, mu.in_library, mu.in_library_at,
                   s.total_count, s.duplicates, s.uploaded, s.fetched, s.highest,
                   u.unread, u.downloads, u.bookmarks, u.last_read, u.latest_read, u.first_unread
            FROM manga m JOIN mangauser mu ON mu.manga=m.id
            JOIN manga_stats s ON s.manga_id=m.id AND NOT s.dirty
            JOIN manga_user_stats u ON u.manga_id=m.id AND u.user_id=mu.user_id;
        INSERT INTO manga_stats(manga_id) SELECT id FROM manga m
            WHERE NOT EXISTS (SELECT 1 FROM manga_stats s WHERE s.manga_id=m.id);
        ${triggers()}
        """.trimIndent()

    private fun triggers(): String {
        val postgres = serverConfig.databaseType.value == DatabaseType.POSTGRESQL
        return listOf("manga", "chapter", "chapteruser", "mangauser").joinToString("\n") { table ->
            val name = "invalidate_stats_$table"
            val events = if (table == "manga") "INSERT" else "INSERT OR UPDATE OR DELETE"
            if (!postgres) {
                """
                CREATE TRIGGER IF NOT EXISTS $name AFTER ${events.replace(" OR ", ", ")} ON $table
                    FOR EACH ROW CALL "suwayomi.tachidesk.server.database.LibraryStatsTrigger";
                """
            } else {
                fun invalidate(row: String): String {
                    val id = if (table == "chapteruser") "(SELECT manga FROM chapter WHERE id=$row.chapter)" else "$row.manga"
                    return "UPDATE manga_stats SET dirty=TRUE WHERE manga_id=$id;"
                }
                val body =
                    if (table == "manga") {
                        "INSERT INTO manga_stats(manga_id) VALUES (NEW.id);"
                    } else {
                        """
                    IF TG_OP <> 'INSERT' THEN ${invalidate("OLD")} END IF;
                    IF TG_OP <> 'DELETE' THEN ${invalidate("NEW")} END IF;
                    """
                    }
                """
                CREATE OR REPLACE FUNCTION $name() RETURNS trigger AS $$
                BEGIN
                    $body
                    RETURN NULL;
                END;
                $$ LANGUAGE plpgsql;
                DROP TRIGGER IF EXISTS $name ON $table;
                CREATE TRIGGER $name AFTER $events ON $table FOR EACH ROW EXECUTE FUNCTION $name();
                """
            }
        }
    }
}
