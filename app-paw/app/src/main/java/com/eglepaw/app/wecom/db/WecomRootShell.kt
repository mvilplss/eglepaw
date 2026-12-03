package com.eglepaw.app.wecom.db

import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Root-shell bridge for the WeCom DB sync pipeline.
 *
 *  All commands run with `su --mount-master -c`: the master mount namespace is
 *  required because an app-inherited namespace cannot see other apps'
 *  `/data/data/<pkg>` on MIUI (isolation mounts), which would yield
 *  "No such file or directory" even as root.
 */
object WecomRootShell {

    private const val TAG = "WecomRootShell"
    private const val DEFAULT_TIMEOUT_SECONDS = 60L
    private const val DUMP_TIMEOUT_SECONDS = 180L
    private val SU_PREFIX = listOf("su", "--mount-master", "-c")

    /** Runs [cmd] through `su --mount-master -c` and returns raw stdout bytes. */
    fun execBytes(cmd: String, timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS): ByteArray? {
        return try {
            val process = ProcessBuilder(SU_PREFIX + listOf(cmd))
                .redirectErrorStream(false)
                .start()
            val out = process.inputStream.readBytes()
            val err = process.errorStream.readBytes()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                Log.w(TAG, "su timeout: $cmd")
                return null
            }
            if (process.exitValue() != 0) {
                Log.w(TAG, "su exit=${process.exitValue()} stderr=${String(err).take(200)} cmd=$cmd")
                return null
            }
            out
        } catch (e: IOException) {
            Log.w(TAG, "su io failed: ${e.message} cmd=$cmd")
            null
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    /** Runs `su -c <cmd>` and returns trimmed stdout text, or null on failure. */
    fun execText(cmd: String, timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS): String? {
        val bytes = execBytes(cmd, timeoutSeconds) ?: return null
        return String(bytes, Charsets.UTF_8).trim()
    }

    /** Runs [cmd] through `su --mount-master -c` and streams stdout into [out]. */
    fun execToFile(cmd: String, out: File, timeoutSeconds: Long = DUMP_TIMEOUT_SECONDS): Boolean {
        return try {
            val process = ProcessBuilder(SU_PREFIX + listOf(cmd))
                .redirectErrorStream(false)
                .start()
            process.inputStream.use { input ->
                out.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return false
            }
            process.exitValue() == 0
        } catch (e: IOException) {
            false
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    fun pidOf(pkg: String): Int? {
        val text = execText("pidof $pkg") ?: return null
        val pid = text.split(Regex("\\s+")).firstOrNull()?.toIntOrNull() ?: return null
        return if (pid > 0) pid else null
    }

    /** Streams `/proc/<pid>/mem[start, start+size)` into [out] via root dd. */
    fun dumpMemRange(pid: Int, start: Long, size: Long, out: File): Boolean {
        val cmd = "dd if=/proc/$pid/mem iflag=skip_bytes,count_bytes " +
            "skip=$start count=$size bs=262144 2>/dev/null"
        return execToFile(cmd, out)
    }

    /** Reads a whole file as root (used for WeCom db/wal snapshots). */
    fun catFile(path: String): ByteArray? = execBytes("cat '$path'")
}
