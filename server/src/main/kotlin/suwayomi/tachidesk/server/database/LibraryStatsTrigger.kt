package suwayomi.tachidesk.server.database

import org.h2.api.Trigger
import java.sql.Connection

class LibraryStatsTrigger : Trigger {
    private var index = 0
    private lateinit var statement: String

    override fun init(
        conn: Connection,
        schema: String,
        name: String,
        table: String,
        before: Boolean,
        type: Int,
    ) {
        val field =
            when (table.uppercase()) {
                "MANGA" -> "id"
                "CHAPTERUSER" -> "chapter"
                else -> "manga"
            }
        conn.createStatement().use { query ->
            query.executeQuery("SELECT * FROM $table WHERE 1=0").use { index = it.findColumn(field) - 1 }
        }
        statement =
            when (field) {
                "id" -> "INSERT INTO manga_stats(manga_id) VALUES (?)"
                "chapter" -> "UPDATE manga_stats SET dirty=TRUE WHERE manga_id=(SELECT manga FROM chapter WHERE id=?)"
                else -> "UPDATE manga_stats SET dirty=TRUE WHERE manga_id=?"
            }
    }

    override fun fire(
        conn: Connection,
        oldRow: Array<Any?>?,
        newRow: Array<Any?>?,
    ) {
        conn.prepareStatement(statement).use { query ->
            listOfNotNull(oldRow?.get(index), newRow?.get(index)).distinct().forEach {
                query.setObject(1, it)
                query.executeUpdate()
            }
        }
    }
}
