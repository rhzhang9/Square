package dev.lelonio.square.scripting

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SharedMemory
import android.system.OsConstants
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

internal interface ScriptRuntime : Closeable {
    val isAlive: Boolean get() = true
    fun evaluateJavaScriptAsync(source: String): Future<String>
}

/** A private process, independent of the system WebView and its cookie store. */
@RequiresApi(29)
internal class LocalScriptRuntime(context: Context) : ScriptRuntime {
    private val app = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val connected = CompletableFuture<IScriptRuntime>()
    // An already completed future cannot become exceptional if Android later
    // reclaims the isolated process. Check the binder before reusing it.
    override val isAlive: Boolean
        get() = !connected.isDone || runCatching { connected.getNow(null)?.asBinder()?.isBinderAlive == true }
            .getOrDefault(false)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            connected.complete(IScriptRuntime.Stub.asInterface(service))
        }

        override fun onNullBinding(name: ComponentName) = disconnected()
        override fun onBindingDied(name: ComponentName) = disconnected()
        override fun onServiceDisconnected(name: ComponentName) = disconnected()
        private fun disconnected() {
            connected.completeExceptionally(IllegalStateException("Script process unavailable"))
        }
    }

    init {
        val intent = Intent(app, IsolatedScriptService::class.java)
        check(app.bindService(intent, connection, Context.BIND_AUTO_CREATE)) { "No script service" }
    }

    override fun evaluateJavaScriptAsync(source: String): Future<String> = worker.submit<String> {
        val runtime = connected.get(10, TimeUnit.SECONDS)
        val bytes = source.toByteArray()
        require(bytes.size in 1..MAX_SOURCE_BYTES)
        SharedMemory.create("script", bytes.size).use { shared ->
            val mapped = shared.mapReadWrite()
            try { mapped.put(bytes) } finally { SharedMemory.unmap(mapped) }
            check(shared.setProtect(OsConstants.PROT_READ))
            runtime.evaluate(shared)
        }
    }

    override fun close() {
        worker.shutdownNow()
        app.unbindService(connection)
    }
}

internal const val MAX_SOURCE_BYTES = 16 * 1024 * 1024
