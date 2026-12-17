package suwayomi.tachidesk.graphql.dataLoaders

import com.expediagroup.graphql.dataloader.KotlinDataLoader
import com.expediagroup.graphql.server.extensions.getValueFromDataLoader
import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import kotlinx.coroutines.future.await
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.graphql.server.getAttribute
import suwayomi.tachidesk.server.JavalinSetup
import suwayomi.tachidesk.server.database.LibraryProbe
import suwayomi.tachidesk.server.user.requireUser
import java.sql.Connection
import java.util.concurrent.CompletableFuture

internal enum class SummaryField(
    val fallback: KotlinDataLoader<Int, *>,
    val column: String? = null,
) {
    FLAGS(ChapterFlagCountForMangaDataLoader()),
    TOTAL(ChapterCountForMangaDataLoader()),
    DUPLICATES(HasDuplicateChaptersForMangaDataLoader()),
    LAST(LastReadChapterForMangaDataLoader(), "last_read"),
    LATEST(LatestReadChapterForMangaDataLoader(), "latest_read"),
    UNREAD(FirstUnreadChapterForMangaDataLoader(), "first_unread"),
    FETCHED(LatestFetchedChapterForMangaDataLoader(), "fetched"),
    UPLOADED(LatestUploadedChapterForMangaDataLoader(), "uploaded"),
    HIGHEST(HighestNumberedChapterForMangaDataLoader(), "highest"),
}

internal data class SummaryKey(
    val manga: Int,
    val field: SummaryField,
)

internal fun <T> DataFetchingEnvironment.summary(
    field: SummaryField,
    id: Int,
): CompletableFuture<T> = getValueFromDataLoader<SummaryKey, T>("LibrarySummaryLoader", SummaryKey(id, field))

internal class LibrarySummaryLoader : KotlinDataLoader<SummaryKey, Any> {
    override val dataLoaderName = "LibrarySummaryLoader"

    override fun getDataLoader(graphQLContext: GraphQLContext): DataLoader<SummaryKey, Any> =
        DataLoaderFactory.newDataLoader { keys ->
            LibraryProbe.batch(graphQLContext, dataLoaderName, keys.size) {
                val user = graphQLContext.getAttribute(JavalinSetup.Attribute.TachideskUser).requireUser()
                val requested = keys.groupBy { it.manga }
                val values = mutableMapOf<SummaryKey, Any?>()
                val references = mutableMapOf<SummaryKey, Int>()
                transaction {
                    val db = connection.connection as Connection
                    // Only typed integer IDs are inlined, matching the H2 inIds optimization.
                    val ids = requested.keys.joinToString(",")
                    db
                        .prepareStatement(
                            "SELECT manga_id,total_count,unread,downloads,bookmarks,duplicates," +
                                "last_read,latest_read,first_unread,fetched,uploaded,highest FROM library_summaries WHERE user_id=? AND manga_id IN ($ids)",
                        ).use { stmt ->
                            stmt.setInt(1, user)
                            stmt.executeQuery().use { rows ->
                                while (rows.next()) {
                                    val id = rows.getInt("manga_id")
                                    for (key in requested.getValue(id)) {
                                        values[key] =
                                            when (key.field) {
                                                SummaryField.TOTAL -> {
                                                    rows.getInt("total_count")
                                                }

                                                SummaryField.FLAGS -> {
                                                    MangaChapterStats(
                                                        rows.getInt("total_count"),
                                                        rows.getInt("unread"),
                                                        rows.getInt("downloads"),
                                                        rows.getInt("bookmarks"),
                                                    )
                                                }

                                                SummaryField.DUPLICATES -> {
                                                    rows.getBoolean("duplicates")
                                                }

                                                else -> {
                                                    val chapter = rows.getInt(key.field.column!!)
                                                    if (!rows.wasNull()) references[key] = chapter
                                                    null
                                                }
                                            }
                                    }
                                }
                            }
                        }
                }
                // Dispatch child batches explicitly after releasing the summary connection.
                val pending = mutableMapOf<SummaryKey, CompletableFuture<*>>()
                if (references.isNotEmpty()) {
                    val loader = ChapterDataLoader().getDataLoader(graphQLContext)
                    references.forEach { (key, id) -> pending[key] = loader.load(id) }
                    loader.dispatch()
                }
                keys.filterNot { it in values }.groupBy { it.field }.forEach { (field, missing) ->
                    val loader = field.fallback.getDataLoader(graphQLContext)
                    missing.forEach { pending[it] = loader.load(it.manga) }
                    loader.dispatch()
                }
                for ((key, result) in pending) values[key] = result.await()
                keys.map { values[it] }
            }
        }
}
