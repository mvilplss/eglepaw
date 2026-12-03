package com.eglepaw.app.wecom.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.eglepaw.app.events.EventHub
import com.eglepaw.app.events.model.EventType
import com.eglepaw.app.events.model.PortalEvent
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.regex.Pattern

/**
 * On-demand media fetch for the WeCom DB channel (`wecom/db/media`).
 *
 * Locates the MESSAGE row by rid across account profiles (decrypting with the
 * on-device key cache), extracts the media md5/CDN url from the content blob,
 * then pulls the bytes:
 *   1. local WeCom media cache hit (plaintext files, root cat) — fast path;
 *   2. cache miss → download from the CDN url on-device (the device already
 *      holds the network context WeCom downloaded with).
 *
 * The result is emitted as a `WECOM_DB_SYNC` event (phase=media) carrying
 * base64 bytes — the event channel has no RPC timeout, unlike a blocking RPC.
 */
object WecomDbMedia {

    private const val TAG = "WecomDbMedia"
    private const val PREFS = "wecom_db_sync"
    private const val PROFILES_DIR = "/data/data/com.tencent.wework/app_data/Profiles"
    private const val EXT_FILES = "/sdcard/Android/data/com.tencent.wework/files"
    private const val MAX_MEDIA_BYTES = 24L * 1024L * 1024L
    private const val DOWNLOAD_TIMEOUT_MS = 20_000

    private val URL_RUN = Pattern.compile("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
    private val MD5_RUN = Pattern.compile("[0-9a-fA-F]{32}")

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "wecom-db-media").apply { isDaemon = false }
    }

    /** Enqueues a fetch; the RPC returns immediately and the result arrives as an event. */
    fun enqueue(context: Context, rid: Long) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                emit(rid, fetch(appContext, rid))
            } catch (e: Exception) {
                Log.e(TAG, "media fetch failed: rid=$rid ${e.message}")
                emit(rid, JSONObject().put("error", e.message ?: e.toString()))
            }
        }
    }

    /** Blocking fetch; returns the result payload (without rid). */
    private fun fetch(context: Context, rid: Long): JSONObject {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val workDir = File(context.cacheDir, "wecom_media/$rid").apply { mkdirs() }
        try {
            for (profile in listProfiles()) {
                val mainPath = "$PROFILES_DIR/$profile/Messages1/Info.db"
                val mainBytes = WecomRootShell.catFile(mainPath) ?: continue
                if (mainBytes.size < 4096) continue
                val page1 = mainBytes.copyOfRange(0, 4096)
                if (WecomDbCrypto.detectFormat(page1) != WecomDbCrypto.Format.WXSQLITE) continue
                val walBytes = WecomRootShell.catFile("$mainPath-wal")
                val plain = decryptWithCachedKeys(prefs, "$profile|Messages1/Info.db", profile, mainBytes, walBytes, page1)
                    ?: continue
                val row = queryRow(workDir, plain, rid) ?: continue
                val (contentBlob, sendTimeSec) = row
                val (md5s, cdnUrl) = extractMediaMeta(contentBlob)
                // cache files are named by the md5 of the downloaded variant
                // (e.g. thumbnail), which differs from the original-file md5 —
                // probe every candidate from the blob, then fall back to the
                // newest cache file newer than the message itself.
                val fromCache = probeCachePath(md5s) ?: probeCacheByTime(sendTimeSec)
                val bytes = fromCache?.let { WecomRootShell.catFile(it) }
                    ?: (if (cdnUrl.isEmpty()) null else download(cdnUrl, workDir))
                    ?: throw IllegalStateException("MEDIA_NOT_AVAILABLE")
                if (bytes.size > MAX_MEDIA_BYTES) throw IllegalStateException("MEDIA_TOO_LARGE")
                return JSONObject()
                    .put("profile", profile)
                    .put("md5", md5s.firstOrNull() ?: "")
                    .put("md5s", org.json.JSONArray(md5s))
                    .put("cdnUrl", cdnUrl)
                    .put("source", if (fromCache != null) "cache" else "download")
                    .put("size", bytes.size)
                    .put("mime", sniffMime(bytes))
                    .put("base64", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            }
            throw IllegalStateException("RID_NOT_FOUND")
        } finally {
            workDir.deleteRecursively()
        }
    }

    // ---------- message lookup ----------

    private fun listProfiles(): List<String> {
        val text = WecomRootShell.execText("ls '$PROFILES_DIR'") ?: return emptyList()
        return text.split('\n')
            .map { it.trim() }
            .filter { it.matches(Regex("[A-Za-z0-9]{16,64}")) }
    }

    /** Decrypts with the profile's cached keys (syncer persists them); null when unavailable. */
    private fun decryptWithCachedKeys(
        prefs: android.content.SharedPreferences,
        specId: String,
        profile: String,
        main: ByteArray,
        wal: ByteArray?,
        page1: ByteArray,
    ): ByteArray? {
        val candidates = mutableListOf<String>()
        prefs.getString("key:$specId", null)?.takeIf { it.isNotEmpty() }?.let { candidates.add(it) }
        for ((key, hex) in prefs.all) {
            if (key is String && key.startsWith("key:$profile|") &&
                hex is String && hex.isNotEmpty() && hex !in candidates
            ) {
                candidates.add(hex)
            }
        }
        for (hex in candidates) {
            val keyBytes = hex.hexToBytes()
            if (WecomDbCrypto.decryptWxSqlitePage(1, page1, keyBytes) == null) continue
            val plain = WecomDbCrypto.decryptWxSqliteDb(main, wal, keyBytes)
            if (plain != null) return plain
        }
        return null
    }

    /** Returns (content blob, send_time) for [rid], or null when this db has no such row. */
    private fun queryRow(workDir: File, plain: ByteArray, rid: Long): Pair<ByteArray, Long>? {
        val dbFile = File(workDir, "info_plain.db").apply { writeBytes(plain) }
        return try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(
                    "SELECT content, send_time FROM MESSAGE WHERE RID = ? LIMIT 1",
                    arrayOf(rid.toString()),
                ).use { cursor ->
                    if (cursor.moveToNext()) {
                        Pair(cursor.getBlob(0) ?: ByteArray(0), cursor.getLong(1))
                    } else {
                        null
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "media row query failed: ${e.message}")
            null
        } finally {
            dbFile.delete()
        }
    }

    // ---------- media bytes ----------

    /** (md5 候选列表, cdnUrl) from the message content protobuf blob. */
    private fun extractMediaMeta(blob: ByteArray?): Pair<List<String>, String> {
        if (blob == null) return emptyList<String>() to ""
        val text = blob.toString(Charsets.UTF_8)
        var cdnUrl = ""
        val urlMatcher = URL_RUN.matcher(text)
        while (urlMatcher.find()) {
            val u = urlMatcher.group()
            if (u.length > cdnUrl.length) cdnUrl = u
        }
        val md5s = LinkedHashSet<String>()
        val md5Matcher = MD5_RUN.matcher(text)
        while (md5Matcher.find() && md5s.size < 8) md5s.add(md5Matcher.group().lowercase())
        return md5s.toList() to cdnUrl
    }

    /** Local cache path for any of [md5s], or null on miss. */
    private fun probeCachePath(md5s: List<String>): String? {
        for (md5 in md5s) {
            val hit = probeCachePath(md5)
            if (hit != null) return hit
        }
        return null
    }

    /** Local cache path for [md5], or null on miss. */
    private fun probeCachePath(md5: String): String? {
        if (md5.length != 32) return null
        val probes = listOf(
            "$EXT_FILES/imagecache/imagemsg2/${md5[0]}/$md5.0",
            "$EXT_FILES/filecache/emojimsg2/${md5[0]}/$md5.0",
        )
        for (p in probes) {
            if (WecomRootShell.execText("stat -c %s '$p' 2>/dev/null")?.toLongOrNull() ?: 0L > 0L) {
                return p
            }
        }
        // filecache/<account vid>/<cc>/<md5>/<md5> — glob across account vids
        val hit = WecomRootShell.execText(
            "ls $EXT_FILES/filecache/*/${md5.substring(0, 2)}/$md5/$md5 2>/dev/null | head -1"
        )
        return hit?.takeIf { it.isNotEmpty() }
    }

    /**
     * Fallback for thumbnails whose md5 is not stored in the message: the
     * image cache is filled when the chat gets opened (RPA or human), so the
     * newest cache file newer than the message is the best match.
     */
    private fun probeCacheByTime(sendTimeSec: Long): String? {
        if (sendTimeSec <= 0) return null
        val listing = WecomRootShell.execText(
            "stat -c '%Y %n' $EXT_FILES/imagecache/imagemsg2/*/*.0 2>/dev/null | sort -rn | head -5"
        ) ?: return null
        return listing.lineSequence()
            .mapNotNull { line ->
                val sp = line.indexOf(' ')
                if (sp <= 0) return@mapNotNull null
                val mtime = line.substring(0, sp).toLongOrNull() ?: return@mapNotNull null
                val path = line.substring(sp + 1).trim()
                if (path.isEmpty()) return@mapNotNull null
                mtime to path
            }
            .filter { (mtime, _) -> mtime >= sendTimeSec - 120 }
            .maxByOrNull { (mtime, _) -> mtime }
            ?.second
    }

    private fun download(url: String, workDir: File): ByteArray? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = DOWNLOAD_TIMEOUT_MS
            conn.readTimeout = DOWNLOAD_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299) {
                Log.w(TAG, "media download http ${conn.responseCode}")
                return null
            }
            conn.inputStream.use { input ->
                val out = File(workDir, "download.bin")
                out.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                out.readBytes()
            }
        } catch (e: IOException) {
            Log.w(TAG, "media download failed: ${e.message}")
            null
        }
    }

    private fun sniffMime(bytes: ByteArray): String = when {
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size >= 6 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() -> "image/gif"
        bytes.size >= 8 && bytes[1] == 0x23.toByte() && bytes[3] == 0x21.toByte() -> "audio/silk"
        else -> "application/octet-stream"
    }

    private fun emit(rid: Long, payload: JSONObject) {
        val body = payload
            .put("rid", rid)
            .put("phase", "media")
        EventHub.emit(PortalEvent(type = EventType.WECOM_DB_SYNC, payload = body))
        Log.i(TAG, "db media: rid=$rid ${payload.optString("error", "size=${payload.optLong("size")}")}")
    }

    private fun String.hexToBytes(): ByteArray {
        val out = ByteArray(length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(this[i * 2], 16) shl 4) or
                Character.digit(this[i * 2 + 1], 16)).toByte()
        }
        return out
    }
}
