package suwayomi.tachidesk.graphql

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import kotlinx.serialization.json.JsonObject
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.AfterEach
import suwayomi.tachidesk.manga.impl.util.lang.EMPTY
import suwayomi.tachidesk.manga.model.table.ChapterTable
import suwayomi.tachidesk.manga.model.table.ChapterUserTable
import suwayomi.tachidesk.manga.model.table.MangaTable
import suwayomi.tachidesk.test.GraphQLTest
import suwayomi.tachidesk.test.clearTables
import suwayomi.tachidesk.test.createLibraryManga
import kotlin.test.Test
import kotlin.test.assertEquals

// Freshly fetched chapters have no ChapterUserTable row
class MangaChapterFieldsQueryTest : GraphQLTest() {
    private fun createFetchedChapters(
        mangaId: Int,
        amount: Int,
    ): List<Int> =
        transaction {
            ChapterTable
                .batchInsert(1..amount) {
                    this[ChapterTable.url] = "$mangaId-$it"
                    this[ChapterTable.name] = "$it"
                    this[ChapterTable.sourceOrder] = it
                    this[ChapterTable.manga] = mangaId
                    this[ChapterTable.memo] = JsonObject.EMPTY
                }.map { it[ChapterTable.id].value }
        }

    private fun queryMangaChapter(
        mangaId: Int,
        field: String,
    ): Any? {
        val response =
            graphql(
                """
                query(${'$'}id: Int!) {
                    manga(id: ${'$'}id) {
                        $field {
                            id
                        }
                    }
                }
                """.trimIndent(),
                mapOf("id" to mangaId),
            )
        response.assertNoErrors()
        return response.dataPath("manga", field, "id")
    }

    @Test
    fun firstUnreadChapterIncludesChaptersWithoutUserRow() {
        val mangaId = createLibraryManga("Manga")
        val chapterIds = createFetchedChapters(mangaId, 3)

        assertEquals(chapterIds.first(), queryMangaChapter(mangaId, "firstUnreadChapter"))
    }

    @Test
    fun lastReadChapterIgnoresChaptersWithoutUserRow() {
        val mangaId = createLibraryManga("Manga")
        val chapterIds = createFetchedChapters(mangaId, 3)
        transaction {
            ChapterUserTable.insert {
                it[chapter] = chapterIds[1]
                it[user] = 1
                it[isRead] = true
                it[lastReadAt] = 100L
            }
        }

        assertEquals(chapterIds[1], queryMangaChapter(mangaId, "lastReadChapter"))
    }

    @Test
    fun totalsWithAliasesAndFragments() {
        createFetchedChapters(createLibraryManga("Test"), 3)
        for (path in listOf("nodes { ...Stats }", "edges { node { ...Stats } }")) {
            val result =
                graphql(
                    """
                    query { mangas(condition: {inLibrary: true}) { $path } }
                    fragment Stats on MangaType {
                        counts: chapters { totalCount }
                        user { pending: unreadCount }
                    }
                    """.trimIndent(),
                )
            result.assertNoErrors()
            val keys = if (path.startsWith("nodes")) arrayOf("nodes", "0") else arrayOf("edges", "0", "node")
            assertEquals(3, result.dataPath("mangas", *keys, "counts", "totalCount"))
            assertEquals(3, result.dataPath("mangas", *keys, "user", "pending"))
        }
    }

    @Test
    fun compareChapterCountWithJdbc() {
        val id = createLibraryManga("Benchmark")
        createFetchedChapters(id, 256)
        transaction {
            val count = ChapterTable.id.count()
            val jdbc = connection.connection as java.sql.Connection
            val times = Array(2) { mutableListOf<Long>() }
            repeat(25) { round ->
                for (method in listOf(round % 2, 1 - round % 2)) {
                    val start = System.nanoTime()
                    val result =
                        if (method == 0) {
                            ChapterTable.select(count).where { ChapterTable.manga eq id }.single()[count]
                        } else {
                            jdbc.prepareStatement("SELECT count(id) FROM chapter WHERE manga = ?").use { statement ->
                                statement.setInt(1, id)
                                statement.executeQuery().use { rows ->
                                    check(rows.next())
                                    rows.getLong(1)
                                }
                            }
                        }
                    if (round >= 4) times[method].add(System.nanoTime() - start)
                    assertEquals(256L, result)
                }
            }
            println("count median ns Exposed=${times[0].sorted()[10]} JDBC=${times[1].sorted()[10]}")
        }
    }

    @Test
    fun summaryAndFallbackReturnTheSameFields() {
        val manga = createLibraryManga("Summary")
        createFetchedChapters(manga, 3)
        val query = """
            query { manga(id: $manga) {
                chapters { totalCount }
                user { unreadCount bookmarkCount downloadCount lastReadChapter { id } firstUnreadChapter { id } }
                highestNumberedChapter { id } latestUploadedChapter { id } latestFetchedChapter { id }
                hasDuplicateChapters
            } }
        """
        val before = graphql(query)
        before.assertNoErrors()
        graphql("mutation { rebuildLibrarySummaries }").assertNoErrors()
        val after = graphql(query)
        after.assertNoErrors()
        assertEquals(before.data, after.data)
    }

    @Test
    fun regularUsersCannotRebuildLibrarySummaries() {
        val user =
            suwayomi.tachidesk.server.user.UserType
                .User(1, emptyList())
        val response = graphql("mutation { rebuildLibrarySummaries }", user = user)
        kotlin.test.assertTrue(!response.errors.isNullOrEmpty())
    }

    @AfterEach
    internal fun tearDown() {
        clearTables(ChapterTable, MangaTable)
    }
}
