package suwayomi.tachidesk

import com.googlecode.d2j.Method
import com.googlecode.d2j.node.DexFileNode
import com.googlecode.d2j.node.insn.MethodStmtNode
import com.googlecode.d2j.reader.Op
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import suwayomi.tachidesk.manga.impl.util.PackageTools
import suwayomi.tachidesk.manga.impl.util.restoreConstructors
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversionTest {
    @Test
    fun respectsDeclaredConstructorsAndBranchBoundaries() {
        for (declared in listOf(true, false)) {
            val file = DexFileNode()
            val child = file.visit(1, "LChild;", "LParent;", emptyArray())
            if (declared) child.visitMethod(1, Method("LChild;", "<init>", emptyArray(), "V"))
            val caller = file.visit(1, "LCaller;", "Ljava/lang/Object;", emptyArray())
            val code = caller.visitMethod(9, Method("LCaller;", "run", emptyArray(), "V")).visitCode()
            val init = Method("LParent;", "<init>", emptyArray(), "V")
            code.visitTypeStmt(Op.NEW_INSTANCE, 0, -1, "LChild;")
            if (!declared) code.visitLabel(com.googlecode.d2j.DexLabel())
            code.visitMethodStmt(Op.INVOKE_DIRECT, intArrayOf(0), init)
            restoreConstructors(file)
            val call =
                file.clzs
                    .last()
                    .methods
                    .single()
                    .codeNode.stmts
                    .last() as MethodStmtNode
            assertEquals(init, call.method)
        }
    }

    @Test
    fun preservesAllocatedTypeAndWideArguments() {
        val file = DexFileNode()
        file.visit(1, "LChild;", "LMiddle;", emptyArray())
        file.visit(1, "LMiddle;", "LParent;", emptyArray())
        val caller = file.visit(1, "LCaller;", "Ljava/lang/Object;", emptyArray())
        val code = caller.visitMethod(9, Method("LCaller;", "run", emptyArray(), "V")).visitCode()
        val init = Method("LParent;", "<init>", arrayOf("J", "I"), "V")
        code.visitTypeStmt(Op.NEW_INSTANCE, 0, -1, "LChild;")
        code.visitMethodStmt(Op.INVOKE_DIRECT, intArrayOf(0, 1, 2, 3), init)
        restoreConstructors(file)
        val forward =
            file.clzs
                .first()
                .methods
                .single()
                .codeNode
        assertEquals(4, forward.totalRegister)
        assertEquals("LMiddle;", (forward.stmts.first() as MethodStmtNode).method.owner)
        val middle =
            file.clzs[1]
                .methods
                .single()
                .codeNode
        assertEquals(init, (middle.stmts.first() as MethodStmtNode).method)
        restoreConstructors(file)
        assertEquals(
            1,
            file.clzs
                .first()
                .methods.size,
        )
        val call =
            file.clzs
                .last()
                .methods
                .single()
                .codeNode.stmts
                .last() as MethodStmtNode
        assertEquals("LChild;", call.method.owner)
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "SUWAYOMI_TEST_APK", matches = ".+")
    fun verifiesConvertedClasses(
        @TempDir dir: Path,
    ) {
        val jar = dir.resolve("converted.jar")
        PackageTools.dex2jar(Path.of(System.getenv("SUWAYOMI_TEST_APK")), jar)
        val failures = mutableListOf<String>()
        URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
            JarFile(jar.toFile()).use { archive ->
                val names =
                    archive
                        .entries()
                        .asSequence()
                        .map { it.name }
                        .filter { it.endsWith(".class") }
                        .toList()
                assertTrue(names.isNotEmpty())
                System.getenv("SUWAYOMI_TEST_CLASS_COUNT")?.let { assertEquals(it.toInt(), names.size) }
                for (name in names) {
                    try {
                        Class.forName(name.removeSuffix(".class").replace('/', '.'), false, loader).declaredConstructors
                    } catch (e: LinkageError) {
                        failures.add(name + ": " + e.toString().take(440))
                    }
                }
                assertTrue(failures.isEmpty(), "Failed " + failures.size + " of " + names.size + ": " + failures.take(3))
            }
        }
    }
}
