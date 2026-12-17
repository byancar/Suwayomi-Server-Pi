package suwayomi.tachidesk.server.database

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.sql.ResultSet

object LibrarySummaries {
    private val logger = LoggerFactory.getLogger("LibrarySummaries")
    private val worker by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (isActive) {
                try {
                    delay(if (refreshPending()) 50L else 3000L)
                } catch (e: Exception) {
                    logger.warn("Library summary refresh failed: {}", e.javaClass.simpleName)
                    delay(10000)
                }
            }
        }
    }

    fun start() {
        worker.start()
    }

    fun rebuild(): Int {
        val count =
            transaction {
                (connection.connection as Connection).createStatement().use {
                    it.executeUpdate(
                        """INSERT INTO manga_stats(manga_id) SELECT id FROM manga m
                           WHERE NOT EXISTS (SELECT 1 FROM manga_stats s WHERE s.manga_id=m.id)""",
                    )
                    it.executeUpdate("UPDATE manga_stats SET dirty=TRUE")
                }
            }
        drainPending()
        return count
    }

    internal fun drainPending() {
        while (refreshPending()) { /* Commit small batches independently. */ }
    }

    internal fun refreshPending(): Boolean =
        transaction {
            val db = connection.connection as Connection
            // Writers touch this same row in their transaction. A concurrent change either
            // precedes the scan or leaves the row dirty again after this commit.
            val ids =
                db.createStatement().use { statement ->
                    statement.executeQuery("SELECT manga_id FROM manga_stats WHERE dirty ORDER BY manga_id LIMIT 8 FOR UPDATE").use {
                        buildList { while (it.next()) add(it.getInt(1)) }
                    }
                }
            ids.forEach { refresh(db, it) }
            ids.isNotEmpty()
        }

    private data class Chapter(
        val id: Int,
        val order: Int,
        val upload: Long,
        val fetched: Long,
        val number: Float,
    )

    private data class State(
        val read: Boolean,
        val downloaded: Boolean,
        val bookmark: Boolean,
        val time: Long,
    )

    private fun refresh(
        db: Connection,
        manga: Int,
    ) {
        val chapters = mutableListOf<Chapter>()
        val users = mutableMapOf<Int, MutableMap<Int, State>>()

        fun query(
            sql: String,
            read: (ResultSet) -> Unit,
        ) {
            db.prepareStatement(sql).use { stmt ->
                stmt.setInt(1, manga)
                stmt.executeQuery().use { rows -> while (rows.next()) read(rows) }
            }
        }
        query("SELECT id, source_order, date_upload, fetched_at, chapter_number FROM chapter WHERE manga=? ORDER BY source_order,id") {
            chapters.add(Chapter(it.getInt(1), it.getInt(2), it.getLong(3), it.getLong(4), it.getFloat(5)))
        }
        query("SELECT user_id FROM mangauser WHERE manga=?") { users[it.getInt(1)] = mutableMapOf() }
        query(
            """SELECT u.user_id,u.chapter,u.read,u.is_downloaded,u.bookmark,u.last_read_at
               FROM chapteruser u JOIN chapter c ON c.id=u.chapter WHERE c.manga=?""",
        ) {
            users[it.getInt(1)]?.put(it.getInt(2), State(it.getBoolean(3), it.getBoolean(4), it.getBoolean(5), it.getLong(6)))
        }
        val descending = compareByDescending<Chapter> { it.order }.thenBy { it.id }
        val numbers = hashSetOf<Float>()
        val duplicates = chapters.any { it.number >= 0 && !numbers.add(it.number + 0f) }
        db.prepareStatement("DELETE FROM manga_user_stats WHERE manga_id=?").use {
            it.setInt(1, manga)
            it.executeUpdate()
        }
        db
            .prepareStatement(
                """INSERT INTO manga_user_stats(user_id,manga_id,unread,downloads,bookmarks,last_read,latest_read,first_unread)
               VALUES (?,?,?,?,?,?,?,?)""",
            ).use { stmt ->
                users.forEach { (user, states) ->
                    val last = compareByDescending<Chapter> { states[it.id]?.time }.then(descending)
                    stmt.setInt(1, user)
                    stmt.setInt(2, manga)
                    stmt.setInt(3, chapters.size - states.values.count { it.read })
                    stmt.setInt(4, states.values.count { it.downloaded })
                    stmt.setInt(5, states.values.count { it.bookmark })
                    stmt.setObject(6, chapters.minWithOrNull(last)?.id)
                    stmt.setObject(7, chapters.filter { states[it.id]?.read == true }.minWithOrNull(descending)?.id)
                    stmt.setObject(8, chapters.firstOrNull { states[it.id]?.read != true }?.id)
                    stmt.addBatch()
                }
                if (users.isNotEmpty()) stmt.executeBatch()
            }
        db
            .prepareStatement(
                """UPDATE manga_stats SET dirty=FALSE,total_count=?,duplicates=?,uploaded=?,fetched=?,highest=? WHERE manga_id=?""",
            ).use { stmt ->
                stmt.setInt(1, chapters.size)
                stmt.setBoolean(2, duplicates)
                stmt.setObject(3, chapters.minWithOrNull(compareByDescending<Chapter> { it.upload }.then(descending))?.id)
                stmt.setObject(4, chapters.minWithOrNull(compareByDescending<Chapter> { it.fetched }.then(descending))?.id)
                val highest = chapters.filter { it.number > 0 }.minWithOrNull(compareByDescending<Chapter> { it.number }.then(descending))
                stmt.setObject(5, highest?.id)
                stmt.setInt(6, manga)
                stmt.executeUpdate()
            }
    }
}
