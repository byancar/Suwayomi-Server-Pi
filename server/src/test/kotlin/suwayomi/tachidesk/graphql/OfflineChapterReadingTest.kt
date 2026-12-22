package suwayomi.tachidesk.graphql

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.AfterEach
import suwayomi.tachidesk.manga.impl.Page
import suwayomi.tachidesk.manga.impl.util.getMangaDownloadDir
import suwayomi.tachidesk.manga.impl.util.lang.EMPTY
import suwayomi.tachidesk.manga.model.table.ChapterTable
import suwayomi.tachidesk.manga.model.table.ChapterUserTable
import suwayomi.tachidesk.manga.model.table.MangaTable
import suwayomi.tachidesk.manga.model.table.MangaUserTable
import suwayomi.tachidesk.manga.model.table.StubSourceTable
import suwayomi.tachidesk.test.GraphQLTest
import suwayomi.tachidesk.test.clearTables
import suwayomi.tachidesk.test.createLibraryManga
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class OfflineChapterReadingTest : GraphQLTest() {
    private val createdDownloadDirs = mutableListOf<File>()

    @Test
    fun `fetchChapterPages serves a downloaded chapter when its source is not installed`() {
        val (mangaId, chapterId) =
            createOfflineChapter(
                title = "OFFLINE_SOURCE_GRAPHQL_TEST",
                isDownloaded = true,
                pageCount = 2,
            )

        val response = fetchChapterPages(chapterId)

        response.assertNoErrors()
        val pages = response.dataPath("fetchChapterPages", "pages") as List<*>
        assertEquals(
            listOf(
                "/api/v1/manga/$mangaId/chapter/1/page/0",
                "/api/v1/manga/$mangaId/chapter/1/page/1",
            ),
            pages,
        )
        assertEquals(chapterId, response.dataPath("fetchChapterPages", "chapter", "id"))
        assertEquals(2, response.dataPath("fetchChapterPages", "chapter", "pageCount"))
        transaction {
            val chapter = ChapterTable.selectAll().where { ChapterTable.id eq chapterId }.single()
            assertEquals(true, chapter[ChapterTable.isDownloaded])
            assertEquals(2, chapter[ChapterTable.pageCount])
        }
        runTest {
            val (stream, _) = Page.getPageImage(mangaId, chapterIndex = 1, index = 0)
            stream.use { assertContentEquals(byteArrayOf(1, 2, 3), it.readBytes()) }
        }
    }

    @Test
    fun `fetchChapterPages recovers a downloaded chapter whose database flags were reset`() {
        val (mangaId, chapterId) =
            createOfflineChapter(
                title = "OFFLINE_SOURCE_RESET_GRAPHQL_TEST",
                isDownloaded = false,
                pageCount = -1,
            )

        val response = fetchChapterPages(chapterId)

        response.assertNoErrors()
        val pages = response.dataPath("fetchChapterPages", "pages") as List<*>
        assertEquals(
            listOf(
                "/api/v1/manga/$mangaId/chapter/1/page/0",
                "/api/v1/manga/$mangaId/chapter/1/page/1",
            ),
            pages,
        )
        transaction {
            val chapter = ChapterTable.selectAll().where { ChapterTable.id eq chapterId }.single()
            assertEquals(true, chapter[ChapterTable.isDownloaded])
            assertEquals(2, chapter[ChapterTable.pageCount])
        }
    }

    @Test
    fun `fetchChapterPages uses the preserved stub source name after the extension is uninstalled`() {
        val (mangaId, chapterId) =
            createOfflineChapter(
                title = "OFFLINE_SOURCE_STUB_NAME_TEST",
                isDownloaded = true,
                pageCount = 2,
            )
        transaction {
            StubSourceTable.insert {
                it[id] = 7387610647818309943L
                it[name] = "Legacy Reader"
                it[lang] = "pt-br"
            }
        }

        val response = fetchChapterPages(chapterId)

        response.assertNoErrors()
        val pages = response.dataPath("fetchChapterPages", "pages") as List<*>
        assertEquals(2, pages.size)
        assertEquals("/api/v1/manga/$mangaId/chapter/1/page/0", pages[0])
        assertEquals("/api/v1/manga/$mangaId/chapter/1/page/1", pages[1])
    }

    private fun createOfflineChapter(
        title: String,
        isDownloaded: Boolean,
        pageCount: Int,
    ): Pair<Int, Int> {
        val legacySourceId = 7387610647818309943L
        val chapterName = "Chapter 1"
        val mangaId = createLibraryManga(title)
        transaction {
            MangaTable.update({ MangaTable.id eq mangaId }) {
                it[sourceReference] = legacySourceId
            }
        }
        val chapterId =
            transaction {
                ChapterTable
                    .insertAndGetId {
                        it[url] = "chapter-1"
                        it[name] = chapterName
                        it[sourceOrder] = 1
                        it[chapter_number] = 1f
                        it[manga] = mangaId
                        it[ChapterTable.isDownloaded] = isDownloaded
                        it[ChapterTable.pageCount] = pageCount
                        it[memo] = JsonObject.EMPTY
                    }.value
            }

        val downloadedMangaDir = File(getMangaDownloadDir(title, "Legacy Reader (PT-BR)"))
        createdDownloadDirs += downloadedMangaDir
        File(downloadedMangaDir, chapterName).apply { mkdirs() }.resolve("001.jpg").writeBytes(byteArrayOf(1, 2, 3))
        File(downloadedMangaDir, chapterName).resolve("002.jpg").writeBytes(byteArrayOf(4, 5, 6))

        // Another source has a same-title directory, so matching only by manga title is ambiguous.
        val decoyMangaDir = File(getMangaDownloadDir(title, "Other Source (PT-BR)"))
        createdDownloadDirs += decoyMangaDir
        File(decoyMangaDir, "Chapter 0").apply { mkdirs() }.resolve("001.jpg").writeBytes(byteArrayOf(7, 8, 9))

        return mangaId to chapterId
    }

    private fun fetchChapterPages(chapterId: Int) =
        graphql(
            """
            mutation(${'$'}input: FetchChapterPagesInput!) {
                fetchChapterPages(input: ${'$'}input) {
                    pages
                    chapter {
                        id
                        pageCount
                    }
                }
            }
            """.trimIndent(),
            mapOf("input" to mapOf("chapterId" to chapterId)),
        )

    @AfterEach
    internal fun tearDown() {
        createdDownloadDirs.forEach { it.deleteRecursively() }
        createdDownloadDirs.clear()
        transaction {
            StubSourceTable.deleteWhere { StubSourceTable.id eq 7387610647818309943L }
        }
        clearTables(
            ChapterUserTable,
            ChapterTable,
            MangaUserTable,
            MangaTable,
        )
    }
}
