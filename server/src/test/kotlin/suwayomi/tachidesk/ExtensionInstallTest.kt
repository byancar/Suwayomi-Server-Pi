package suwayomi.tachidesk

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import suwayomi.tachidesk.manga.impl.extension.apkVerificationFailure
import suwayomi.tachidesk.manga.impl.extension.checkJarTarget
import suwayomi.tachidesk.manga.impl.extension.differentJar
import suwayomi.tachidesk.manga.impl.extension.installCandidate
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExtensionInstallTest {
    @Test
    fun failedActivationKeepsTheInstalledFile(
        @TempDir dir: Path,
    ) {
        val old = Files.writeString(dir.resolve("old.jar"), "old")
        val candidate = Files.writeString(dir.resolve("new.jar"), "old")
        assertFalse(differentJar(old, candidate))
        Files.writeString(candidate, "new")
        assertTrue(differentJar(old, candidate))
        assertFailsWith<VerifyError> {
            runBlocking {
                installCandidate({ throw VerifyError() }, { Files.delete(candidate) }, { Files.delete(old) })
            }
        }
        assertEquals("old", Files.readString(old))
        assertFalse(Files.exists(candidate))
    }

    @Test
    fun retiresOnlyAfterActivation() {
        val events = mutableListOf<String>()
        runBlocking {
            installCandidate({ events.add("commit") }, { error("unexpected discard") }, { events.add("retire") })
        }
        assertEquals(listOf("commit", "retire"), events)
    }

    @Test
    fun checksTheTargetBeforePreparingReplacementFiles() {
        val installed = Path.of("extensions", "source-v1.jar")
        checkJarTarget(installed, null)
        checkJarTarget(Path.of("extensions", "source-v2.jar"), installed)
        assertFailsWith<IllegalStateException> { checkJarTarget(installed, installed) }
        assertFailsWith<IllegalStateException> { checkJarTarget(Path.of(".").resolve(installed), installed) }
    }

    @Test
    fun explainsInvalidConvertedBytecodeWithoutEmbeddingTheBytecodeDump() {
        val cause = VerifyError("Bad type on operand stack: private dump")
        val error = apkVerificationFailure(cause)
        assertSame(cause, error.cause)
        assertTrue(error.message.orEmpty().contains("JAR"))
        assertFalse(error.message.orEmpty().contains("private dump"))
    }
}
