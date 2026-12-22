package suwayomi.tachidesk

import eu.kanade.tachiyomi.source.online.generateHttpSourceId
import suwayomi.tachidesk.manga.impl.util.findOfflineSourceDirectory
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfflineSourceDirectoryTest {
    @Test
    fun resolvesOnlyTheOriginalSourceWhenAnExtensionIsMissing() {
        val root = createTempDirectory().toFile()
        try {
            val sourceId = generateHttpSourceId("Example Reader", "en", 1)
            root.resolve("Another Reader (EN)/Series").mkdirs()
            root.resolve("Example Reader (FR)/Series").mkdirs()
            assertNull(findOfflineSourceDirectory(root, "Series", sourceId))

            root.resolve("Example Reader (EN)/Series").mkdirs()
            assertEquals("Example Reader (EN)", findOfflineSourceDirectory(root, "Series", sourceId))
            assertNull(findOfflineSourceDirectory(root, "Missing title", sourceId))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prefersTheNumericDirectoryForAnExistingDownload() {
        val root = createTempDirectory().toFile()
        try {
            val sourceId = generateHttpSourceId("Sample (Archive)", "pt-br", 3)
            root.resolve("Sample (Archive) (PT-BR)/Series").mkdirs()
            assertEquals("Sample (Archive) (PT-BR)", findOfflineSourceDirectory(root, "Series", sourceId))

            root.resolve("$sourceId/Series").mkdirs()
            assertEquals(sourceId.toString(), findOfflineSourceDirectory(root, "Series", sourceId))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun resolvesASingleSourceDirectoryOnlyWithAChapterMatch() {
        val root = createTempDirectory().toFile()
        try {
            root.resolve("Custom Reader (PT-BR)/Series/Chapter 1").mkdirs()
            val sourceId = 7387610647818309943L

            assertNull(findOfflineSourceDirectory(root, "Series", sourceId))

            assertEquals(
                "Custom Reader (PT-BR)",
                findOfflineSourceDirectory(root, "Series", sourceId, setOf("Chapter 1")),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun usesDownloadedChapterFilesToChooseBetweenCustomIdSources() {
        val root = createTempDirectory().toFile()
        try {
            root.resolve("Reader One (EN)/Series/Chapter 1.cbz").apply {
                parentFile.mkdirs()
                writeText("downloaded chapter")
            }
            root.resolve("Reader Two (EN)/Series/Chapter 2.cbz").apply {
                parentFile.mkdirs()
                writeText("downloaded chapter")
            }

            assertEquals(
                "Reader One (EN)",
                findOfflineSourceDirectory(
                    root = root,
                    mangaDir = "Series",
                    sourceId = 7387610647818309943L,
                    chapterDirs = setOf("Chapter 1"),
                ),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun doesNotChooseBetweenSourcesWithTheSameDownloadedChapter() {
        val root = createTempDirectory().toFile()
        try {
            root.resolve("Reader A (ES)/Series/Chapter 1").mkdirs()
            root.resolve("Reader B (ES)/Series/Chapter 1").mkdirs()

            assertNull(
                findOfflineSourceDirectory(
                    root = root,
                    mangaDir = "Series",
                    sourceId = 7387610647818309943L,
                    chapterDirs = setOf("Chapter 1"),
                ),
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
