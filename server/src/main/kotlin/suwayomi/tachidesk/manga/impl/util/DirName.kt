package suwayomi.tachidesk.manga.impl.util

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import eu.kanade.tachiyomi.source.online.generateHttpSourceId
import eu.kanade.tachiyomi.util.lang.withIOContext
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import suwayomi.tachidesk.manga.impl.util.source.GetSource
import suwayomi.tachidesk.manga.impl.util.source.StubSource
import suwayomi.tachidesk.manga.model.dataclass.ChapterDataClass
import suwayomi.tachidesk.manga.model.table.ChapterTable
import suwayomi.tachidesk.manga.model.table.MangaTable
import suwayomi.tachidesk.manga.model.table.SourceTable
import suwayomi.tachidesk.server.ApplicationDirs
import uy.kohesive.injekt.injectLazy
import xyz.nulldev.androidcompat.util.SafePath
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.Path
import kotlin.io.path.moveTo
import kotlin.io.path.notExists

private val applicationDirs: ApplicationDirs by injectLazy()

private val logger = KotlinLogging.logger { }

private fun getMangaDir(
    title: String,
    sourceName: String,
): String {
    val sourceDir = SafePath.buildValidFilename(sourceName)
    val mangaDir = SafePath.buildValidFilename(title)

    return "$sourceDir/$mangaDir"
}

private fun matchesSourceId(
    label: String,
    sourceId: Long,
): Boolean {
    val separator = label.lastIndexOf(" (")
    if (separator <= 0 || !label.endsWith(')')) return false

    val name = label.substring(0, separator)
    val lang = label.substring(separator + 2, label.lastIndex).lowercase()
    // Check common extension revisions.
    return (1..10).any { version -> generateHttpSourceId(name, lang, version) == sourceId }
}

private fun countDownloadedChapters(
    mangaDirectory: File,
    chapterDirs: Set<String>,
): Int =
    mangaDirectory.listFiles().orEmpty().count { file ->
        file.name in chapterDirs || file.name.removeSuffix(".cbz") in chapterDirs
    }

// HttpSource names its download directory "Name (LANG)". A missing extension only gives us its ID.
internal fun findOfflineSourceDirectory(
    root: File,
    mangaDir: String,
    sourceId: Long,
): String? = findOfflineSourceDirectory(root, mangaDir, sourceId, emptySet())

internal fun findOfflineSourceDirectory(
    root: File,
    mangaDir: String,
    sourceId: Long,
    chapterDirs: Set<String>,
): String? {
    val numericName = sourceId.toString()
    if (root.resolve(numericName).resolve(mangaDir).isDirectory) return numericName

    val candidates = root.listFiles().orEmpty().filter { it.isDirectory && it.resolve(mangaDir).isDirectory }
    if (candidates.isEmpty()) return null

    // HttpSource generates its ID from its name, language and revision. This does not work for
    // sources with custom IDs (or source directories created under an old name), so fall back to
    // identifying the source by the manga's downloaded chapter files.
    val identifiedCandidates = candidates.filter { matchesSourceId(it.name, sourceId) }
    if (identifiedCandidates.size == 1) return identifiedCandidates.single().name

    val plausibleCandidates = identifiedCandidates.ifEmpty { candidates }
    if (chapterDirs.isEmpty()) return null

    val scoredCandidates =
        plausibleCandidates
            .map { it to countDownloadedChapters(it.resolve(mangaDir), chapterDirs) }
            .filter { (_, matches) -> matches > 0 }
    val bestScore = scoredCandidates.maxOfOrNull { it.second } ?: return null
    return scoredCandidates.singleOrNull { it.second == bestScore }?.first?.name
}

private suspend fun getMangaDir(mangaId: Int): String {
    val (title, sourceId) =
        suspendTransaction {
            val mangaEntry = MangaTable.selectAll().where { MangaTable.id eq mangaId }.first()
            mangaEntry[MangaTable.title] to mangaEntry[MangaTable.sourceReference]
        }
    val source = GetSource.getSourceOrStub(sourceId)
    val mangaDir = SafePath.buildValidFilename(title)
    val root = File(applicationDirs.mangaDownloadsRoot)

    // The stub carries the source name/lang preserved by upstream after the extension is
    // uninstalled. Without that metadata it falls back to the numeric source ID.
    val knownSourceDir = SafePath.buildValidFilename(source.toString())
    if (source !is StubSource || withIOContext { root.resolve(knownSourceDir).resolve(mangaDir).isDirectory }) {
        return "$knownSourceDir/$mangaDir"
    }

    val sourceDisplayName =
        suspendTransaction {
            SourceTable
                .selectAll()
                .where { SourceTable.id eq sourceId }
                .firstOrNull()
                ?.let { "${it[SourceTable.name]} (${it[SourceTable.lang].uppercase()})" }
        }

    // The source record can outlive a broken extension installation. Its metadata is enough to
    // locate the original directory without loading the extension.
    if (sourceDisplayName != null) {
        val sourceDir = SafePath.buildValidFilename(sourceDisplayName)
        if (withIOContext { root.resolve(sourceDir).resolve(mangaDir).isDirectory }) {
            return "$sourceDir/$mangaDir"
        }
    }

    val sourceDir =
        withIOContext { findOfflineSourceDirectory(root, mangaDir, sourceId) }
            ?: run {
                val chapterDirs = getChapterDownloadDirNames(mangaId)
                withIOContext { findOfflineSourceDirectory(root, mangaDir, sourceId, chapterDirs) }
            } ?: sourceId.toString()
    return "$sourceDir/$mangaDir"
}

private fun getChapterDirName(
    title: String,
    scanlator: String?,
): String =
    SafePath.buildValidFilename(
        when {
            scanlator != null -> "${scanlator}_$title"
            else -> title
        },
    )

private suspend fun getChapterDownloadDirNames(mangaId: Int): Set<String> =
    suspendTransaction {
        ChapterTable
            .select(ChapterTable.name, ChapterTable.scanlator)
            .where { ChapterTable.manga eq mangaId }
            .map { getChapterDirName(it[ChapterTable.name], it[ChapterTable.scanlator]) }
            .toSet()
    }

private suspend fun getChapterDir(
    mangaId: Int,
    title: String,
    scanlator: String?,
): String {
    val chapterDir = getChapterDirName(title, scanlator)

    return getMangaDir(mangaId) + "/" + chapterDir
}

private suspend fun getChapterDir(
    mangaId: Int,
    chapterId: Int,
): String =
    suspendTransaction {
        val chapterEntry = ChapterTable.selectAll().where { ChapterTable.id eq chapterId }.first()

        // Get manga directory and combine with chapter directory
        // Note: This creates a nested transaction, but Exposed handles this with useNestedTransactions=true
        getChapterDir(mangaId, chapterEntry[ChapterTable.name], chapterEntry[ChapterTable.scanlator])
    }

fun getThumbnailDownloadPath(mangaId: Int): String = applicationDirs.thumbnailDownloadsRoot + "/$mangaId"

fun getMangaDownloadDir(
    title: String,
    sourceName: String,
): String = applicationDirs.mangaDownloadsRoot + "/" + getMangaDir(title, sourceName)

suspend fun getMangaDownloadDir(mangaId: Int): String = applicationDirs.mangaDownloadsRoot + "/" + getMangaDir(mangaId)

fun getMangaCacheDir(
    title: String,
    sourceName: String,
): String = applicationDirs.tempMangaCacheRoot + "/" + getMangaDir(title, sourceName)

suspend fun getChapterDownloadPath(
    mangaId: Int,
    title: String,
    scanlator: String?,
): String = applicationDirs.mangaDownloadsRoot + "/" + getChapterDir(mangaId, title, scanlator)

suspend fun getChapterDownloadPath(
    mangaId: Int,
    chapterId: Int,
): String = applicationDirs.mangaDownloadsRoot + "/" + getChapterDir(mangaId, chapterId)

suspend fun getChapterCbzPath(
    mangaId: Int,
    title: String,
    scanlator: String?,
): String = getChapterDownloadPath(mangaId, title, scanlator) + ".cbz"

suspend fun getChapterCbzPath(
    mangaId: Int,
    chapterId: Int,
): String = getChapterDownloadPath(mangaId, chapterId) + ".cbz"

suspend fun getChapterCachePath(
    mangaId: Int,
    title: String,
    scanlator: String?,
): String = applicationDirs.tempMangaCacheRoot + "/" + getChapterDir(mangaId, title, scanlator)

suspend fun getChapterCachePath(
    mangaId: Int,
    chapterId: Int,
): String = applicationDirs.tempMangaCacheRoot + "/" + getChapterDir(mangaId, chapterId)

private fun updateDir(
    currentDir: String,
    newDir: String,
): Boolean {
    val currentDirPath = Path(currentDir)
    val newDirPath = Path(newDir)

    if (currentDirPath.notExists()) {
        return true
    }

    return try {
        currentDirPath.moveTo(newDirPath)

        if (newDirPath.notExists()) {
            return false
        }

        return true
    } catch (e: Exception) {
        logger.error(e) { "updateDownloadDir: failed to rename download folder from \"$currentDir\" to \"$newDir\"" }
        false
    }
}

private fun updateDownloadDir(
    currentDownloadDir: String,
    newDownloadDir: String,
    currentCacheDir: String,
    newCacheDir: String,
): Boolean {
    val renamed = updateDir(currentDownloadDir, newDownloadDir)

    val tryToKeepCachedFilesUsable = renamed
    if (tryToKeepCachedFilesUsable) {
        updateDir(currentCacheDir, newCacheDir)
    }

    return renamed
}

private val mutexByManga = ConcurrentHashMap<Int, Mutex>()

suspend fun updateChapterDownloadDir(
    oldChapter: ChapterDataClass,
    newChapter: ChapterDataClass,
): Boolean {
    if (oldChapter.mangaId != newChapter.mangaId) {
        return false
    }

    return mutexByManga.getOrPut(oldChapter.mangaId) { Mutex() }.withLock {
        val currentDownloadDir = getChapterDownloadPath(oldChapter.mangaId, oldChapter.name, oldChapter.scanlator)
        val newDownloadDir = getChapterDownloadPath(oldChapter.mangaId, newChapter.name, newChapter.scanlator)
        val currentDownloadCbz = getChapterCbzPath(oldChapter.mangaId, oldChapter.name, oldChapter.scanlator)
        val newDownloadCbz = getChapterCbzPath(oldChapter.mangaId, newChapter.name, newChapter.scanlator)

        val currentCacheDir = getChapterCachePath(oldChapter.mangaId, oldChapter.name, oldChapter.scanlator)
        val newCacheDir = getChapterCachePath(oldChapter.mangaId, newChapter.name, newChapter.scanlator)

        withIOContext {
            val dirRename = updateDownloadDir(currentDownloadDir, newDownloadDir, currentCacheDir, newCacheDir)
            val cbzRename = updateDownloadDir(currentDownloadCbz, newDownloadCbz, currentCacheDir, newCacheDir)

            dirRename && cbzRename
        }
    }
}

/** return value says if rename/move was successful */
suspend fun updateMangaDownloadDir(
    mangaId: Int,
    title: String,
    sourceName: String,
    newTitle: String,
): Boolean =
    mutexByManga.getOrPut(mangaId) { Mutex() }.withLock {
        val currentDownloadDir = getMangaDownloadDir(title, sourceName)
        val newDownloadDir = getMangaDownloadDir(newTitle, sourceName)

        val currentCacheDir = getMangaCacheDir(title, sourceName)
        val newCacheDir = getMangaCacheDir(newTitle, sourceName)

        withIOContext {
            updateDownloadDir(currentDownloadDir, newDownloadDir, currentCacheDir, newCacheDir)
        }
    }
