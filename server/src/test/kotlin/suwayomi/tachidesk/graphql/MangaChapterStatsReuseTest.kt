package suwayomi.tachidesk.graphql

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.expediagroup.graphql.server.types.GraphQLResponse
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.slf4j.LoggerFactory
import suwayomi.tachidesk.global.model.table.UserAccountTable
import suwayomi.tachidesk.manga.model.table.ChapterTable
import suwayomi.tachidesk.manga.model.table.ChapterUserTable
import suwayomi.tachidesk.manga.model.table.MangaTable
import suwayomi.tachidesk.manga.model.table.MangaUserTable
import suwayomi.tachidesk.server.user.UserType
import suwayomi.tachidesk.test.GraphQLTest
import suwayomi.tachidesk.test.clearTables
import suwayomi.tachidesk.test.createChapters
import suwayomi.tachidesk.test.createLibraryManga
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Queries that select the per-user chapter statistics can reuse that aggregate for the chapter
 * total. This holds for the nested manga of Updates (loaded through MangaDataLoader) as well as
 * for the top-level mangas list. A selection with only `chapters { totalCount }` must keep the
 * cheaper chapter count loader.
 */
class MangaChapterStatsReuseTest : GraphQLTest() {
    private var otherUserId = 0

    @BeforeEach
    fun createOtherUser() {
        otherUserId = createTestUser("stats-reuse-other")
    }

    private fun execute(
        query: String,
        variables: Map<String, Any?>? = null,
        user: UserType = admin,
    ): Pair<GraphQLResponse<*>, List<String>> {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val exposedLogger = LoggerFactory.getLogger("Exposed") as Logger
        exposedLogger.addAppender(appender)
        val response =
            try {
                graphql(query, variables, user)
            } finally {
                exposedLogger.detachAppender(appender)
            }
        response.assertNoErrors()
        // H2 keeps identifiers upper case while PostgreSQL reports them lower case. These tests
        // only match statements, so normalise the messages before checking them.
        return response to appender.list.map { it.formattedMessage.uppercase() }.distinct()
    }

    private fun List<String>.statisticsAggregates(): List<String> =
        filter { "COUNT(CHAPTER.ID)" in it && "SUM(CASE" in it && "FROM CHAPTER" in it }

    private fun List<String>.countOnlyAggregates(): List<String> =
        filter { "SELECT CHAPTER.MANGA, COUNT(CHAPTER.ID) FROM CHAPTER" in it && "SUM(CASE" !in it }

    private fun chapterIds(mangaId: Int): List<Int> =
        transaction {
            ChapterTable
                .selectAll()
                .where { ChapterTable.manga eq mangaId }
                .orderBy(ChapterTable.id to SortOrder.ASC)
                .map { it[ChapterTable.id].value }
        }

    private fun updatesQuery(): String =
        """
        query(${'$'}filter: ChapterFilterInput) {
            chapters(filter: ${'$'}filter, first: 1) {
                totalCount
                nodes {
                    id
                    manga {
                        unreadCount
                        downloadCount
                        bookmarkCount
                        chapters {
                            totalCount
                        }
                    }
                }
            }
        }
        """.trimIndent()

    @Test
    fun `updates nested manga reuses the statistics aggregate for its chapter total`() {
        val mangaId = createLibraryManga("Updated")
        createChapters(mangaId, 3, read = false)

        val (response, statements) =
            execute(
                updatesQuery(),
                mapOf("filter" to mapOf("inLibrary" to mapOf("equalTo" to true))),
            )

        assertEquals(3, response.dataPath("chapters", "totalCount"))
        assertEquals(3, response.dataPath("chapters", "nodes", "0", "manga", "unreadCount"))
        assertEquals(0, response.dataPath("chapters", "nodes", "0", "manga", "downloadCount"))
        assertEquals(0, response.dataPath("chapters", "nodes", "0", "manga", "bookmarkCount"))
        assertEquals(3, response.dataPath("chapters", "nodes", "0", "manga", "chapters", "totalCount"))
        assertEquals(
            1,
            statements.statisticsAggregates().size,
            "expected one shared statistics aggregate, got:\n${statements.joinToString("\n")}",
        )
        assertTrue(
            statements.countOnlyAggregates().isEmpty(),
            "the chapter count loader should not run together with the statistics aggregate:\n${statements.joinToString("\n")}",
        )
    }

    @Test
    fun `nested manga reuse works through fragments and aliases`() {
        val mangaId = createLibraryManga("Aliased")
        createChapters(mangaId, 3, read = false)
        val chapterId = chapterIds(mangaId).first()

        val (response, statements) =
            execute(
                """
                query(${'$'}id: Int!) {
                    chapter(id: ${'$'}id) {
                        manga {
                            ...MangaStats
                        }
                    }
                }

                fragment MangaStats on MangaType {
                    pending: unreadCount
                    chapters {
                        total: totalCount
                    }
                }
                """.trimIndent(),
                mapOf("id" to chapterId),
            )

        assertEquals(3, response.dataPath("chapter", "manga", "pending"))
        assertEquals(3, response.dataPath("chapter", "manga", "chapters", "total"))
        assertEquals(
            1,
            statements.statisticsAggregates().size,
            "expected the aliased statistics to share the aggregate, got:\n${statements.joinToString("\n")}",
        )
        assertTrue(
            statements.countOnlyAggregates().isEmpty(),
            "expected no separate count loader for an aliased total:\n${statements.joinToString("\n")}",
        )
    }

    @Test
    fun `a manga selecting only the chapter total keeps the cheap count loader`() {
        val mangaId = createLibraryManga("Count only")
        createChapters(mangaId, 3, read = false)

        val (mangaResponse, mangaStatements) =
            execute(
                """
                query {
                    manga(id: $mangaId) {
                        chapters {
                            totalCount
                        }
                    }
                }
                """.trimIndent(),
            )
        assertEquals(3, mangaResponse.dataPath("manga", "chapters", "totalCount"))
        assertTrue(
            mangaStatements.statisticsAggregates().isEmpty(),
            "the statistics are not selected:\n${mangaStatements.joinToString("\n")}",
        )
        assertEquals(1, mangaStatements.countOnlyAggregates().size)

        val (updatesResponse, updatesStatements) =
            execute(
                """
                query(${'$'}filter: ChapterFilterInput) {
                    chapters(filter: ${'$'}filter, first: 1) {
                        totalCount
                        nodes {
                            manga {
                                chapters {
                                    totalCount
                                }
                            }
                        }
                    }
                }
                """.trimIndent(),
                mapOf("filter" to mapOf("inLibrary" to mapOf("equalTo" to true))),
            )
        assertEquals(3, updatesResponse.dataPath("chapters", "nodes", "0", "manga", "chapters", "totalCount"))
        assertTrue(
            updatesStatements.statisticsAggregates().isEmpty(),
            "the nested statistics are not selected:\n${updatesStatements.joinToString("\n")}",
        )
        assertEquals(1, updatesStatements.countOnlyAggregates().size)
    }

    @Test
    fun `top level mangas list also reuses the statistics aggregate`() {
        val mangaId = createLibraryManga("Library")
        createChapters(mangaId, 3, read = false)

        val (response, statements) =
            execute(
                """
                query {
                    mangas(first: 5) {
                        nodes {
                            unreadCount
                            chapters {
                                totalCount
                            }
                        }
                    }
                }
                """.trimIndent(),
            )

        assertEquals(3, response.dataPath("mangas", "nodes", "0", "unreadCount"))
        assertEquals(3, response.dataPath("mangas", "nodes", "0", "chapters", "totalCount"))
        assertEquals(
            1,
            statements.statisticsAggregates().size,
            "expected the list statistics to be shared, got:\n${statements.joinToString("\n")}",
        )
        assertTrue(
            statements.countOnlyAggregates().isEmpty(),
            "expected no separate count loader for the list total:\n${statements.joinToString("\n")}",
        )
    }

    @Test
    fun `edges and inline fragments also reuse the statistics aggregate`() {
        val mangaId = createLibraryManga("Edges")
        createChapters(mangaId, 3, read = false)

        val (response, statements) =
            execute(
                """
                query {
                    mangas(first: 5) {
                        edges {
                            node {
                                ... on MangaType {
                                    pending: unreadCount
                                    chapters {
                                        total: totalCount
                                    }
                                }
                            }
                        }
                    }
                }
                """.trimIndent(),
            )

        assertEquals(3, response.dataPath("mangas", "edges", "0", "node", "pending"))
        assertEquals(3, response.dataPath("mangas", "edges", "0", "node", "chapters", "total"))
        assertEquals(
            1,
            statements.statisticsAggregates().size,
            "expected the edge statistics to be shared, got:\n${statements.joinToString("\n")}",
        )
        assertTrue(
            statements.countOnlyAggregates().isEmpty(),
            "expected no separate count loader for an edge total:\n${statements.joinToString("\n")}",
        )
    }

    @Test
    fun `reused aggregates stay scoped to the authenticated user`() {
        val mangaId = createLibraryManga("Shared")
        createChapters(mangaId, 3, read = false)
        transaction {
            MangaUserTable.insert {
                it[MangaUserTable.manga] = mangaId
                it[MangaUserTable.user] = otherUserId
                it[MangaUserTable.inLibrary] = true
            }
        }
        val firstChapterId = chapterIds(mangaId).first()
        transaction {
            ChapterUserTable.update({ (ChapterUserTable.chapter eq firstChapterId) and (ChapterUserTable.user eq 1) }) {
                it[isRead] = true
            }
        }
        val variables = mapOf("filter" to mapOf("inLibrary" to mapOf("equalTo" to true)))

        val (adminResponse, adminStatements) = execute(updatesQuery(), variables)
        assertEquals(2, adminResponse.dataPath("chapters", "nodes", "0", "manga", "unreadCount"))
        assertEquals(3, adminResponse.dataPath("chapters", "nodes", "0", "manga", "chapters", "totalCount"))
        assertEquals(1, adminStatements.statisticsAggregates().size)

        val (otherResponse, otherStatements) = execute(updatesQuery(), variables, UserType.Admin(otherUserId))
        assertEquals(3, otherResponse.dataPath("chapters", "nodes", "0", "manga", "unreadCount"))
        assertEquals(3, otherResponse.dataPath("chapters", "nodes", "0", "manga", "chapters", "totalCount"))
        assertEquals(1, otherStatements.statisticsAggregates().size)
    }

    @AfterEach
    fun tearDown() {
        clearTables(ChapterUserTable, ChapterTable, MangaUserTable, MangaTable)
        transaction {
            UserAccountTable.deleteWhere { UserAccountTable.id neq 1 }
        }
    }
}
