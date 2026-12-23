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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Updates query filters chapters only by membership in the authenticated user's library.
 * That shape counts through MANGAUSER and CHAPTER; every more specific filter still has to use
 * the general join because it can change which chapters match.
 */
class ChapterLibraryTotalQueryTest : GraphQLTest() {
    private var otherUserId = 0

    @BeforeEach
    fun createOtherUser() {
        otherUserId = createTestUser("library-total-other")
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
        // Exposed's SQL debug logger and the SQL logger added by data loaders can report the
        // same statement twice. Count distinct statements. PostgreSQL reports identifiers in
        // lower case while H2 keeps their case, so normalise before matching the SQL below.
        return response to appender.list.map { it.formattedMessage.uppercase() }.distinct()
    }

    private fun totalFor(
        filter: Map<String, Any?>? = null,
        condition: Map<String, Any?>? = null,
        user: UserType = admin,
    ): Pair<Int, List<String>> {
        val (response, statements) =
            execute(
                """
                query(${'$'}filter: ChapterFilterInput, ${'$'}condition: ChapterConditionInput) {
                    chapters(filter: ${'$'}filter, condition: ${'$'}condition, first: 1) {
                        totalCount
                    }
                }
                """.trimIndent(),
                mapOf("filter" to filter, "condition" to condition),
                user,
            )
        return (response.dataPath("chapters", "totalCount") as Number).toInt() to statements
    }

    private fun libraryFilter(vararg extra: Pair<String, Any?>): Map<String, Any?> = mapOf("inLibrary" to mapOf("equalTo" to true)) + extra

    private fun chapterIds(mangaId: Int): List<Int> =
        transaction {
            ChapterTable
                .selectAll()
                .where { ChapterTable.manga eq mangaId }
                .orderBy(ChapterTable.id to SortOrder.ASC)
                .map { it[ChapterTable.id].value }
        }

    @Test
    fun `library total counts all chapters of the users library and no others`() {
        val a = createLibraryManga("A")
        createChapters(a, 3, read = false)
        val b = createLibraryManga("B")
        createChapters(b, 2, read = false)
        val c = createLibraryManga("C", otherUserId)
        createChapters(c, 4, read = false)

        val query =
            """
            query(${'$'}filter: ChapterFilterInput) {
                chapters(filter: ${'$'}filter, first: 10) {
                    totalCount
                    nodes {
                        mangaId
                    }
                }
            }
            """.trimIndent()
        val variables = mapOf("filter" to libraryFilter())

        val (ownResponse, ownStatements) = execute(query, variables)
        assertEquals(5, ownResponse.dataPath("chapters", "totalCount"))
        val ownNodes = ownResponse.dataPath("chapters", "nodes") as List<*>
        assertEquals(5, ownNodes.size)
        assertTrue(ownNodes.all { (it as Map<*, *>)["mangaId"] == a || it["mangaId"] == b })

        val countStatement =
            ownStatements.single {
                "SELECT COUNT(*) FROM MANGAUSER INNER JOIN CHAPTER" in it
            }
        assertFalse("CHAPTERUSER" in countStatement, "the library total should not join chapter state:\n$countStatement")

        val (otherResponse, _) = execute(query, variables, UserType.Admin(otherUserId))
        assertEquals(4, otherResponse.dataPath("chapters", "totalCount"))
        val otherNodes = otherResponse.dataPath("chapters", "nodes") as List<*>
        assertEquals(4, otherNodes.size)
        assertTrue(otherNodes.all { (it as Map<*, *>)["mangaId"] == c })
    }

    @Test
    fun `filters and conditions beyond library membership keep the general chapter count`() {
        val a = createLibraryManga("A")
        createChapters(a, 4, read = false)
        val b = createLibraryManga("B")
        createChapters(b, 2, read = true)
        val c = createLibraryManga("C", otherUserId)
        createChapters(c, 3, read = true)

        val aChapterIds = chapterIds(a)
        transaction {
            ChapterUserTable.update({ (ChapterUserTable.chapter eq aChapterIds[0]) and (ChapterUserTable.user eq 1) }) {
                it[isRead] = true
                it[isBookmarked] = true
                it[isDownloaded] = true
            }
            ChapterUserTable.update({ (ChapterUserTable.chapter eq aChapterIds[1]) and (ChapterUserTable.user eq 1) }) {
                it[isBookmarked] = true
            }
        }

        assertEquals(6, totalFor(filter = libraryFilter()).first)
        assertEquals(3, totalFor(filter = libraryFilter("isRead" to mapOf("equalTo" to false))).first)
        assertEquals(2, totalFor(filter = libraryFilter("isBookmarked" to mapOf("equalTo" to true))).first)
        assertEquals(1, totalFor(filter = libraryFilter("isDownloaded" to mapOf("equalTo" to true))).first)

        val readOrBookmarked =
            listOf(
                mapOf("isRead" to mapOf("equalTo" to true)),
                mapOf("isBookmarked" to mapOf("equalTo" to true)),
            )
        assertEquals(4, totalFor(filter = mapOf("inLibrary" to mapOf("equalTo" to true), "or" to readOrBookmarked)).first)
        assertEquals(3, totalFor(filter = libraryFilter("and" to listOf(mapOf("isRead" to mapOf("equalTo" to false))))).first)

        assertEquals(6, totalFor(condition = mapOf("isRead" to true)).first)
        assertEquals(3, totalFor(filter = libraryFilter(), condition = mapOf("isRead" to true)).first)

        val (_, filteredStatements) =
            totalFor(filter = libraryFilter("isRead" to mapOf("equalTo" to false)))
        val filteredCount = filteredStatements.single { "SELECT COUNT(*) FROM CHAPTER" in it }
        assertTrue("CHAPTERUSER" in filteredCount, "a state filter should use the general count:\n$filteredCount")
        assertTrue(
            "FROM MANGAUSER INNER JOIN CHAPTER" !in filteredCount,
            "a state filter must not use the library shortcut:\n$filteredCount",
        )
    }

    @Test
    fun `library total holds at and around one page of chapters`() {
        for (amount in listOf(0, 149, 150, 151, 450)) {
            clearTables(ChapterUserTable, ChapterTable, MangaUserTable, MangaTable)
            val mangaId = createLibraryManga("Chapters $amount")
            if (amount > 0) createChapters(mangaId, amount, read = false)

            val (response, _) =
                execute(
                    """
                    query(${'$'}filter: ChapterFilterInput) {
                        chapters(filter: ${'$'}filter, first: 150) {
                            totalCount
                            pageInfo {
                                hasPreviousPage
                                hasNextPage
                            }
                            nodes {
                                id
                            }
                        }
                    }
                    """.trimIndent(),
                    mapOf("filter" to libraryFilter()),
                )

            assertEquals(amount, (response.dataPath("chapters", "totalCount") as Number).toInt(), "total for $amount")
            val nodes = response.dataPath("chapters", "nodes") as List<*>
            assertEquals(minOf(amount, 150), nodes.size, "node count for $amount")
            assertEquals(amount > 150, response.dataPath("chapters", "pageInfo", "hasNextPage"), "hasNextPage for $amount")
            assertEquals(false, response.dataPath("chapters", "pageInfo", "hasPreviousPage"), "hasPreviousPage for $amount")
        }
    }

    @AfterEach
    fun tearDown() {
        clearTables(ChapterUserTable, ChapterTable, MangaUserTable, MangaTable)
        transaction {
            UserAccountTable.deleteWhere { UserAccountTable.id neq 1 }
        }
    }
}
