package dev.lelonio.square.scripting

import android.app.Service
import android.content.Intent
import android.os.Process
import android.os.SharedMemory
import androidx.annotation.RequiresApi
import com.dokar.quickjs.QuickJs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Runs with an isolated UID. No host functions, file loader, network or account state. */
@RequiresApi(29)
class IsolatedScriptService : Service() {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(null, task, "Script runtime", 6L * 1024 * 1024)
    }
    private var engine: QuickJs? = null

    override fun onBind(intent: Intent): IScriptRuntime.Stub {
        check(Process.isIsolated())
        return object : IScriptRuntime.Stub() {
            override fun evaluate(source: SharedMemory): String {
                val code = source.use {
                    require(it.size in 1..MAX_SOURCE_BYTES)
                    val input = it.mapReadOnly()
                    try { Charsets.UTF_8.decode(input).toString() } finally { SharedMemory.unmap(input) }
                }
                try {
                    return worker.submit<String> {
                        val js = engine ?: QuickJs.create(Dispatchers.Default).apply {
                            memoryLimit = 256L * 1024 * 1024
                            maxStackSize = 4L * 1024 * 1024
                            evaluationTimeoutMillis = 28_000L
                        }.also { engine = it }
                        runBlocking { js.evaluate<String>(code) }.also { require(it.length <= 65_536) }
                    }.get(29, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    // Never pass script text, error details or stack traces over Binder.
                    val kind = (e.cause ?: e).javaClass.simpleName
                    android.util.Log.w("SquareScript", "Evaluation failed ($kind)")
                    throw IllegalStateException("Isolated script evaluation failed ($kind)")
                }
            }
        }
    }

    override fun onDestroy() {
        worker.execute { engine?.close() }
        worker.shutdown()
        super.onDestroy()
    }
}
