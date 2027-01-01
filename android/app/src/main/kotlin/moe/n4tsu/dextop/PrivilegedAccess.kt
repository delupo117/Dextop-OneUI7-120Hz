package moe.n4tsu.dextop

import android.os.IBinder
import android.util.Log
import moe.n4tsu.dextop.privilege.DistributionPrivilegeRuntime
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal class PrivilegedAccess(private val tag: String) {
    fun isAvailable(): Boolean = runCatching {
        PersistentRootShell.isAvailable() ||
            DistributionPrivilegeRuntime.available ||
            Shizuku.getBinder()?.isBinderAlive == true
    }.getOrDefault(false)

    fun isRootAvailable(): Boolean = PersistentRootShell.isAvailable()

    fun service(name: String, interfaceName: String): Any {
        check(
            DistributionPrivilegeRuntime.available || Shizuku.getBinder()?.isBinderAlive == true
        ) { NativeStrings.text("nativeShizukuUnavailable") }
        val binder = DistributionPrivilegeRuntime.serviceBinder(name)
            ?: ShizukuBinderWrapper(SystemServiceHelper.getSystemService(name))
        return Class.forName("$interfaceName\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }

    /** Fast single-line shell command execution (prefers persistent `su`, falls back to Shizuku `sh -c`). */
    fun executeShell(command: String): CommandResult {
        PersistentRootShell.execute(command)?.let { return it }
        return execute("sh", "-c", command)
    }

    fun execute(vararg arguments: String): CommandResult = runCatching {
        if (arguments.isNotEmpty() && PersistentRootShell.isAvailable()) {
            val escaped = arguments.joinToString(" ") { shellQuote(it) }
            PersistentRootShell.execute(escaped)?.let { return@runCatching it }
        }
        DistributionPrivilegeRuntime.execute(arguments)?.let {
            return@runCatching CommandResult(it.exitCode, it.output, it.error)
        }
        val binder = Shizuku.getBinder()
            ?: error(NativeStrings.text("nativeShizukuUnavailable"))
        val process = IShizukuService.Stub.asInterface(binder)
            .newProcess(arguments, null, null)
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(process.inputStream)
            .bufferedReader().use { it.readText() }
        val error = android.os.ParcelFileDescriptor.AutoCloseInputStream(process.errorStream)
            .bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        CommandResult(exitCode, output.trim(), error.trim())
    }.onFailure {
        Log.e(tag, "privileged command failed: ${arguments.joinToString(" ")}", it)
    }.getOrElse { CommandResult(-1, "", it.message.orEmpty()) }

    data class CommandResult(val exitCode: Int, val output: String, val error: String) {
        val succeeded: Boolean get() = exitCode == 0
    }

    /**
     * Lazy, zero-idle persistent root shell (`su`). Avoids spawning a new process per
     * Task Manager or sysfs read. Caches negative result so non-root devices fall back
     * directly to Shizuku with zero retry overhead.
     */
    private object PersistentRootShell {
        private val lock = Any()
        private val unavailable = AtomicBoolean(false)
        @Volatile private var process: Process? = null
        private var writer: BufferedWriter? = null
        private var reader: BufferedReader? = null

        fun isAvailable(): Boolean {
            if (unavailable.get()) return false
            return synchronized(lock) { ensureStartedLocked() }
        }

        fun execute(command: String): CommandResult? {
            if (unavailable.get()) return null
            return synchronized(lock) {
                if (!ensureStartedLocked()) return null
                val out = writer ?: return null
                val inp = reader ?: return null
                val marker = "__DEXTOP_EOF_${UUID.randomUUID()}__"
                try {
                    out.write(command)
                    out.newLine()
                    out.write("printf '\\n%s:%d\\n' '$marker' \$?")
                    out.newLine()
                    out.flush()

                    val sb = StringBuilder(256)
                    var exitCode = 0
                    while (true) {
                        val line = inp.readLine() ?: run {
                            resetLocked()
                            return null
                        }
                        if (line.startsWith("$marker:")) {
                            exitCode = line.substringAfter(':').toIntOrNull() ?: 0
                            break
                        }
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(line)
                    }
                    CommandResult(exitCode, sb.toString().trim(), "")
                } catch (_: Throwable) {
                    resetLocked()
                    null
                }
            }
        }

        private fun ensureStartedLocked(): Boolean {
            if (unavailable.get()) return false
            val current = process
            if (current != null && runCatching { current.exitValue(); false }.getOrDefault(true)) {
                return true
            }
            resetLocked()
            return try {
                val proc = ProcessBuilder("su")
                    .redirectErrorStream(true)
                    .start()
                val w = BufferedWriter(OutputStreamWriter(proc.outputStream))
                val r = BufferedReader(InputStreamReader(proc.inputStream))
                val probe = "__DEXTOP_OK__"
                w.write("echo $probe")
                w.newLine()
                w.flush()
                val reply = r.readLine()
                if (reply?.contains(probe) == true) {
                    process = proc
                    writer = w
                    reader = r
                    true
                } else {
                    proc.destroy()
                    unavailable.set(true)
                    false
                }
            } catch (_: Throwable) {
                unavailable.set(true)
                false
            }
        }

        private fun resetLocked() {
            runCatching { writer?.close() }
            runCatching { reader?.close() }
            runCatching { process?.destroy() }
            writer = null
            reader = null
            process = null
        }
    }

    private companion object {
        fun shellQuote(arg: String): String =
            if (arg.isEmpty()) "''" else "'${arg.replace("'", "'\"'\"'")}'"
    }
}
