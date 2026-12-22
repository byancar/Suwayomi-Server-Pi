package suwayomi.tachidesk.server.database

import graphql.GraphQLContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import suwayomi.tachidesk.server.JavalinSetup.future
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.CallableStatement
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Statement
import java.util.concurrent.atomic.AtomicLong
import javax.sql.DataSource

/** Opt-in diagnostics. Never serialize SQL, arguments, exceptions or GraphQL input. */
internal object LibraryProbe {
    val enabled = System.getProperty("suwayomi.libraryProbe") == "true"
    private val logger = LoggerFactory.getLogger("LibraryProbe")
    private val sequence = AtomicLong()
    private val key = Any()
    private val current = ThreadLocal<Batch>()

    private class Batch(
        val request: Long,
        val loader: String,
    ) {
        val id = sequence.incrementAndGet()
        val queries = AtomicLong()
        val acquisition = AtomicLong()
    }

    fun <T> batch(
        context: GraphQLContext,
        name: String,
        size: Int,
        block: suspend CoroutineScope.() -> T,
    ) = future {
        if (!enabled) return@future block()
        val request =
            synchronized(context) {
                context.get<Long>(key) ?: sequence.incrementAndGet().also { context.put(key, it) }
            }
        val batch = Batch(request, name)
        val start = System.nanoTime()
        try {
            withContext(current.asContextElement(batch), block)
        } finally {
            val end = System.nanoTime()
            logger.info(
                "library_batch request={} batch={} loader={} ids={} startNs={} endNs={} durationNs={} queries={} acquireNs={} {}",
                request,
                batch.id,
                name,
                size,
                start,
                end,
                end - start,
                batch.queries.get(),
                batch.acquisition.get(),
                DBManager.getPoolStats().orEmpty(),
            )
        }
    }

    fun wrap(source: DataSource): DataSource {
        if (!enabled) return source
        return object : DataSource by source {
            override fun getConnection(): Connection {
                val batch = current.get()
                val start = System.nanoTime()
                val connection =
                    try {
                        source.connection
                    } finally {
                        batch?.acquisition?.addAndGet(System.nanoTime() - start)
                    }
                return monitor(connection, Connection::class.java)
            }
        }
    }

    private fun <T> monitor(
        target: Any,
        type: Class<T>,
    ): T {
        val proxy =
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                val execute = method.name.startsWith("execute")
                val start = if (execute) System.nanoTime() else 0L
                val result =
                    try {
                        method.invoke(target, *(args ?: emptyArray()))
                    } catch (e: InvocationTargetException) {
                        throw e.targetException
                    } finally {
                        if (execute) {
                            val elapsed = System.nanoTime() - start
                            val batch = current.get()
                            val ordinal = batch?.queries?.incrementAndGet()
                            if (elapsed > 100_000_000L) {
                                logger.info(
                                    "library_slow request={} batch={} loader={} ordinal={} method={} durationNs={}",
                                    batch?.request,
                                    batch?.id,
                                    batch?.loader,
                                    ordinal,
                                    method.name,
                                    elapsed,
                                )
                            }
                        }
                    }
                when (result) {
                    is CallableStatement -> monitor(result, CallableStatement::class.java)
                    is PreparedStatement -> monitor(result, PreparedStatement::class.java)
                    is Statement -> monitor(result, Statement::class.java)
                    else -> result
                }
            }
        return type.cast(proxy)
    }
}
