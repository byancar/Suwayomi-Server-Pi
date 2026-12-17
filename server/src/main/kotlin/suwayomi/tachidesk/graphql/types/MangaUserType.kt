package suwayomi.tachidesk.graphql.types

import graphql.schema.DataFetchingEnvironment
import org.jetbrains.exposed.v1.core.ResultRow
import suwayomi.tachidesk.graphql.dataLoaders.MangaChapterStats
import suwayomi.tachidesk.graphql.dataLoaders.SummaryField
import suwayomi.tachidesk.graphql.dataLoaders.summary
import suwayomi.tachidesk.graphql.server.primitives.Node
import suwayomi.tachidesk.manga.model.table.MangaUserTable
import java.util.concurrent.CompletableFuture

class MangaUserType(
    val inLibrary: Boolean,
    val inLibraryAt: Long,
    val mangaId: Int,
) : Node {
    constructor(row: ResultRow) : this(
        row[MangaUserTable.inLibrary],
        row[MangaUserTable.inLibraryAt],
        row[MangaUserTable.manga].value,
    )

    fun downloadCount(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<Int> =
        dataFetchingEnvironment.summary<MangaChapterStats>(SummaryField.FLAGS, mangaId).thenApply {
            it.downloadCount
        }

    fun unreadCount(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<Int> =
        dataFetchingEnvironment.summary<MangaChapterStats>(SummaryField.FLAGS, mangaId).thenApply {
            it.unreadCount
        }

    fun bookmarkCount(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<Int> =
        dataFetchingEnvironment.summary<MangaChapterStats>(SummaryField.FLAGS, mangaId).thenApply {
            it.bookmarkCount
        }

    fun lastReadChapter(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<ChapterType?> =
        dataFetchingEnvironment.summary(SummaryField.LAST, mangaId)

    fun latestReadChapter(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<ChapterType?> =
        dataFetchingEnvironment.summary(SummaryField.LATEST, mangaId)

    fun firstUnreadChapter(dataFetchingEnvironment: DataFetchingEnvironment): CompletableFuture<ChapterType?> =
        dataFetchingEnvironment.summary(SummaryField.UNREAD, mangaId)
}
