package suwayomi.tachidesk.manga.impl.util

import com.googlecode.d2j.Method
import com.googlecode.d2j.node.DexClassNode
import com.googlecode.d2j.node.DexFileNode
import com.googlecode.d2j.node.insn.MethodStmtNode
import com.googlecode.d2j.node.insn.TypeStmtNode
import com.googlecode.d2j.reader.BaseDexFileReader
import com.googlecode.d2j.reader.Op
import com.googlecode.d2j.visitors.DexFileVisitor

// R8 can elide a trivial constructor and invoke the superclass constructor on
// a newly allocated subclass. Restore the allocation type before dex2jar folds
// those two instructions into a single expression (Suwayomi issue 2612).
internal class ConstructorReader(
    private val delegate: BaseDexFileReader,
) : BaseDexFileReader by delegate {
    override fun accept(
        visitor: DexFileVisitor,
        config: Int,
    ) {
        delegate.accept(visitor, config)
        if (visitor is DexFileNode) restoreConstructors(visitor)
    }
}

internal fun restoreConstructors(file: DexFileNode) {
    val classes = file.clzs.associateBy { it.className }
    val bridges = linkedMapOf<Method, Method>()
    for (owner in file.clzs) {
        for (body in owner.methods.orEmpty()) {
            val statements = body.codeNode?.stmts ?: continue
            val allocations = mutableMapOf<Int, String>()
            for ((index, stmt) in statements.withIndex()) {
                when {
                    stmt.op == null || stmt.op.canBranch() || stmt.op.canSwitch() || !stmt.op.canContinue() -> {
                        allocations.clear()
                    }

                    stmt is TypeStmtNode && stmt.op == Op.NEW_INSTANCE -> {
                        allocations[stmt.a] = stmt.type
                    }

                    stmt is MethodStmtNode && stmt.method.name == "<init>" -> {
                        val allocated = allocations.remove(stmt.args.first()) ?: continue
                        val target = stmt.method
                        if (allocated == target.owner) continue
                        val chain = forwardingChain(classes, allocated, target) ?: continue
                        bridges.putAll(chain)
                        statements[index] = MethodStmtNode(stmt.op, stmt.args, chain.keys.first())
                    }
                }
            }
        }
    }
    bridges.forEach { (bridge, target) ->
        addForwarder(classes.getValue(bridge.owner), bridge, target)
    }
}

// Do not guess when the hierarchy is incomplete or an existing constructor
// would be shadowed. Each forwarding call must target its immediate parent.
private fun forwardingChain(
    classes: Map<String, DexClassNode>,
    allocated: String,
    target: Method,
): Map<Method, Method>? {
    val chain = linkedMapOf<Method, Method>()
    var current = Method(allocated, "<init>", target.proto)
    while (current.owner != target.owner) {
        val child = classes[current.owner] ?: return null
        if (current in chain || child.methods.orEmpty().any { it.method == current }) return null
        val parent = Method(child.superClass ?: return null, "<init>", target.proto)
        chain[current] = parent
        current = parent
    }
    return chain
}

private fun addForwarder(
    child: DexClassNode,
    bridge: Method,
    target: Method,
) {
    val width = 1 + bridge.parameterTypes.size + bridge.parameterTypes.count { it == "J" || it == "D" }
    val syntheticConstructor = 0x10000 or 0x1000 or 0x1
    val method = child.visitMethod(syntheticConstructor, bridge)
    val code = method.visitCode()
    code.visitRegister(width)
    code.visitMethodStmt(Op.INVOKE_DIRECT_RANGE, IntArray(width) { it }, target)
    code.visitStmt0R(Op.RETURN_VOID)
    code.visitEnd()
    method.visitEnd()
}
