package com.eglepaw.app.wecom.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.eglepaw.app.events.EventHub
import com.eglepaw.app.events.model.EventType
import com.eglepaw.app.events.model.PortalEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.regex.Pattern

/**
 * Root + memory-scan based WeCom database sync.
 *
 * Pipeline: discover account profiles → snapshot db/wal files via root →
 * scan the live WeCom process memory for the per-group raw keys → decrypt to
 * plaintext SQLite in cache → query new rows (RID watermark) → emit batched
 * `WECOM_DB_SYNC` events to back-paw.
 *
 * Runs entirely on its own worker thread; zero UI/accessibility interaction,
 * zero injection into the WeCom process — reads are passive.
 */
object WecomDbSyncer {

    private const val TAG = "WecomDbSyncer"
    private const val WECOM_DATA_DIR = "/data/data/com.tencent.wework"
    private const val PROFILES_DIR = "$WECOM_DATA_DIR/app_data/Profiles"
    private const val WECOM_PACKAGE = "com.tencent.wework"
    private const val PREFS = "wecom_db_sync"
    private const val MAX_CONTENT_TEXT = 500
    private const val MAX_URL = 800
    private const val MAX_BATCH_ROWS = 200

    /** db relative paths (within a profile dir) that carry the core assets. */
    private val TARGET_DBS = listOf(
        "Messages1/Info.db",
        "Messages1/Session.db",
        "Contact/Contact.db",
    )

    private val CJK_RUN = Pattern.compile(
        "[\\u4e00-\\u9fff\\u3000-\\u303fA-Za-z0-9 ，。！？!?,.:;'\"()（）@#\\-_*~/?%=&$]{2,}"
    )
    private val UNIONID_RUN = Pattern.compile("^o[A-Za-z0-9_-]{16,40}$")
    /** Avatar / CDN urls inside protobuf blobs; runs may be glued to field bytes. */
    private val URL_RUN = Pattern.compile("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
    private val MD5_RUN = Pattern.compile("[0-9a-f]{32}")

    class Params(
        val syncId: String,
        val maxMessages: Int = 3000,
        val batchRows: Int = MAX_BATCH_ROWS,
        val stride: Int = 16,
        val includeDalvik: Boolean = false,
        /** ignore the stored watermark and re-extract the full history */
        val full: Boolean = false,
    )

    /** A target database pulled to the local cache. */
    private class Pulled(
        val profile: String,
        val relPath: String,
        val main: File,
        val wal: File?,
    )

    /** Entry point; blocking — call from the runtime worker thread. */
    fun run(context: Context, params: Params) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            emit(params.syncId, "started", JSONObject().put("package", WECOM_PACKAGE))

            val profiles = listProfiles()
            if (profiles.isEmpty()) throw IllegalStateException("NO_PROFILES")
            emit(
                params.syncId, "started",
                JSONObject()
                    .put("profiles", JSONArray(profiles)),
            )

            // 1. Pull every target db (+wal) for every profile.
            val pulled = mutableListOf<Pulled>()
            val workDir = File(context.cacheDir, "wecom_sync/${params.syncId}").apply { mkdirs() }
            for (profile in profiles) {
                for (rel in TARGET_DBS) {
                    val mainPath = "$PROFILES_DIR/$profile/$rel"
                    val mainBytes = WecomRootShell.catFile(mainPath) ?: continue
                    if (mainBytes.size < 4096) continue
                    val safe = rel.replace('/', '_')
                    val mainFile = File(workDir, "${profile}_$safe").apply {
                        writeBytes(mainBytes)
                    }
                    val walBytes = WecomRootShell.catFile("$mainPath-wal")
                    val walFile = walBytes?.let { bytes ->
                        File(workDir, "${profile}_${safe}-wal").apply { writeBytes(bytes) }
                    }
                    pulled.add(Pulled(profile, rel, mainFile, walFile))
                }
            }
            if (pulled.isEmpty()) throw IllegalStateException("NO_ENCRYPTED_DBS")

            // 2. Build scan targets from wxSQLite-format page-1 headers.
            val formatOf = HashMap<String, WecomDbCrypto.Format>()
            val specPages = HashMap<String, ByteArray>() // specId -> page1 (40B used)
            for (p in pulled) {
                val page1 = p.main.readBytes().copyOfRange(0, 4096)
                val fmt = WecomDbCrypto.detectFormat(page1)
                formatOf["${p.profile}|${p.relPath}"] = fmt
                if (fmt == WecomDbCrypto.Format.WXSQLITE) {
                    specPages["${p.profile}|${p.relPath}"] = page1
                }
            }

            // 3. Resolve raw keys: cached first (fast page-1 validation), memory
            //    scan only for databases whose cache is missing or stale (re-login
            //    rotates keys). Specs previously scanned without a hit are
            //    negatively cached ("") — their profiles are not logged in, so
            //    their keys are not in memory; `full` forces a re-scan.
            //    With a full cache hit the WeCom process is not touched at all.
            val keyBySpec = HashMap<String, String>()
            val needsScan = mutableListOf<String>()
            var cachedKeys = 0
            for ((specId, page1) in specPages) {
                val cached = prefs.getString("key:$specId", null)
                if (cached != null && cached.isNotEmpty() &&
                    WecomDbCrypto.decryptWxSqlitePage(1, page1, cached.hexToBytes()) != null
                ) {
                    keyBySpec[specId] = cached
                    cachedKeys += 1
                } else if (cached == null || params.full) {
                    needsScan.add(specId)
                }
            }
            if (needsScan.isNotEmpty()) {
                val pid = WecomRootShell.pidOf(WECOM_PACKAGE)
                    ?: throw IllegalStateException("WECOM_NOT_RUNNING")
                Log.i(TAG, "memory scan needed for ${needsScan.size}/${specPages.size} dbs (pid=$pid)")
                val regions = WecomMemScanner.parseWritableRegions(
                    WecomRootShell.execText("cat /proc/$pid/maps") ?: "",
                    params.includeDalvik,
                )
                val memDir = File(workDir, "mem").apply { mkdirs() }
                val dumpFiles = mutableListOf<File>()
                for ((index, region) in regions.withIndex()) {
                    val f = File(memDir, "r$index.bin")
                    if (WecomRootShell.dumpMemRange(pid, region.start, region.size, f)) {
                        dumpFiles.add(f)
                    }
                }
                val targets = needsScan.map { specId ->
                    WecomMemScanner.targetFromPage1(specId, specPages[specId]!!)
                }
                val keyHits = WecomMemScanner.scan(dumpFiles, targets, params.stride)
                dumpFiles.forEach { it.delete() }
                memDir.delete()
                for (specId in needsScan) {
                    val hit = keyHits[specId]?.firstOrNull() ?: continue
                    keyBySpec[specId] = hit.keyHex
                }
            }
            val keysJson = JSONObject()
            for (specId in specPages.keys) {
                keysJson.put(specId, keyBySpec[specId] ?: JSONObject.NULL)
            }
            emit(
                params.syncId, "keys",
                keysJson.put("cachedKeys", cachedKeys),
            )

            val selfVid = detectSelfVid()

            // 4. Decrypt + extract per profile.
            var totalMessages = 0
            for (profile in profiles) {
                val profilePulled = pulled.filter { it.profile == profile }
                val plainFiles = HashMap<String, ByteArray>() // relPath -> plaintext bytes

                for (p in profilePulled) {
                    val fmt = formatOf["${p.profile}|${p.relPath}"] ?: continue
                    when (fmt) {
                        WecomDbCrypto.Format.PLAIN -> {
                            plainFiles[p.relPath] = p.main.readBytes()
                        }
                        WecomDbCrypto.Format.WXSQLITE -> {
                            val specId = "${p.profile}|${p.relPath}"
                            val candidates = mutableListOf<String>()
                            keyBySpec[specId]?.let { candidates.add(it) }
                            // fallback: try every key found for this profile
                            for ((specKey, hex) in keyBySpec) {
                                if (specKey.startsWith("$profile|") && hex !in candidates) {
                                    candidates.add(hex)
                                }
                            }
                            for (hex in candidates) {
                                val plain = WecomDbCrypto.decryptWxSqliteDb(
                                    p.main.readBytes(), p.wal?.readBytes(),
                                    hex.hexToBytes(),
                                )
                                if (plain != null) {
                                    keyBySpec[specId] = hex
                                    plainFiles[p.relPath] = plain
                                    break
                                }
                            }
                        }
                        WecomDbCrypto.Format.UNKNOWN -> {}
                    }
                }

                val infoDb = plainFiles["Messages1/Info.db"]
                if (infoDb != null) {
                    val dbFile = File(workDir, "${profile}_info_plain.db").apply { writeBytes(infoDb) }
                    val db = openReadOnly(dbFile)
                    db.use {
                        emitConversations(params.syncId, profile, it)
                        totalMessages += emitMessages(
                            params.syncId, profile, it, prefs, params, selfVid,
                        )
                    }
                    dbFile.delete()
                }

                val contactDb = plainFiles["Contact/Contact.db"]
                if (contactDb != null) {
                    val dbFile = File(workDir, "${profile}_contact_plain.db").apply { writeBytes(contactDb) }
                    val db = openReadOnly(dbFile)
                    db.use {
                        emitContacts(params.syncId, profile, it)
                    }
                    dbFile.delete()
                }
            }

            // Persist the resolved keys (incl. profile-fallback hits from the
            // decrypt pass) so the next sync can skip the memory scan. Specs
            // that were scanned without a hit get a negative marker ("").
            val cacheEditor = prefs.edit()
            for ((specId, hex) in keyBySpec) {
                cacheEditor.putString("key:$specId", hex)
            }
            for (specId in needsScan) {
                if (specId !in keyBySpec) {
                    cacheEditor.putString("key:$specId", "")
                }
            }
            cacheEditor.apply()

            emit(
                params.syncId, "done",
                JSONObject()
                    .put("totalMessages", totalMessages)
                    .put("profiles", JSONArray(profiles)),
            )
        } catch (e: Exception) {
            Log.e(TAG, "sync failed: ${e.message}")
            emit(params.syncId, "error", JSONObject().put("error", e.message ?: e.toString()))
        } finally {
            File(context.cacheDir, "wecom_sync/${params.syncId}").deleteRecursively()
        }
    }

    // ---------- discovery ----------

    private fun listProfiles(): List<String> {
        val text = WecomRootShell.execText("ls '$PROFILES_DIR'")
        Log.d(TAG, "profiles raw output: ${text ?: "<null>"}")
        if (text == null) return emptyList()
        return text.split('\n')
            .map { it.trim() }
            .filter { it.matches(Regex("[A-Za-z0-9]{16,64}")) }
    }

    private fun detectSelfVid(): String? {
        // Account-scoped prefs files are named "<vid>_offline.xml"; the most
        // recently touched one belongs to the currently logged-in account.
        val text = WecomRootShell.execText(
            "ls -t '$WECOM_DATA_DIR/shared_prefs/'*_offline.xml 2>/dev/null | head -1"
        ) ?: return null
        val name = text.substringAfterLast('/')
        return Regex("^[0-9]{6,}(?=_offline)").find(name)?.value
    }

    // ---------- extraction ----------

    /** Probes the WeCom media caches for any of [md5s]; returns the cached size or null. */
    private fun probeMediaCache(md5s: Collection<String>): Long {
        for (md5 in md5s) {
            val size = probeMediaCache(md5)
            if (size != null) return size
        }
        return -1L
    }

    /** Probes the WeCom media caches for [md5]; returns the cached size or null. */
    private fun probeMediaCache(md5: String): Long? {
        if (md5.length != 32) return null
        val ext = "/sdcard/Android/data/com.tencent.wework/files"
        // imagecache/imagemsg2/<c>/<md5>.0; filecache/<vid>/<cc>/<md5>/<md5>
        // (glob across account vids); filecache/emojimsg2/<c>/<md5>.0
        val probes = listOf(
            "stat -c %s '$ext/imagecache/imagemsg2/${md5[0]}/$md5.0' 2>/dev/null",
            "stat -c %s $ext/filecache/*/${md5.substring(0, 2)}/$md5/$md5 2>/dev/null | head -1",
            "stat -c %s '$ext/filecache/emojimsg2/${md5[0]}/$md5.0' 2>/dev/null",
        )
        for (cmd in probes) {
            val size = WecomRootShell.execText(cmd)?.toLongOrNull()
            if (size != null && size > 0) return size
        }
        return null
    }

    private fun openReadOnly(file: File): SQLiteDatabase {
        return SQLiteDatabase.openDatabase(
            file.absolutePath, null, SQLiteDatabase.OPEN_READONLY,
        )
    }

    private fun emitConversations(syncId: String, profile: String, db: SQLiteDatabase) {
        val arr = JSONArray()
        try {
            db.rawQuery(
                "SELECT RID, name, conversationtype, sort_time FROM CONVERSATION " +
                    "WHERE hidden=0 ORDER BY sort_time DESC",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    arr.put(
                        JSONObject()
                            .put("rid", cursor.getLong(0))
                            .put("name", cursor.getString(1))
                            .put("type", cursor.getInt(2))
                            .put("sortTime", cursor.getLong(3)),
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "conversations query failed: ${e.message}")
        }
        emit(syncId, "conversations", JSONObject().put("profile", profile).put("rows", arr))
    }

    /** Returns the number of message rows emitted. */
    private fun emitMessages(
        syncId: String,
        profile: String,
        db: SQLiteDatabase,
        prefs: android.content.SharedPreferences,
        params: Params,
        selfVid: String?,
    ): Int {
        val wmKey = "wm:$profile:Info.db"
        val watermark = if (params.full) 0L else prefs.getLong(wmKey, 0L)
        var rows = JSONArray()
        var count = 0
        var lastRid = watermark
        var hasMore = false
        try {
            db.rawQuery(
                "SELECT m.RID, m.conv_id, c.name, m.sender_id, m.content_type, " +
                    "m.send_time, m.seq, m.url, m.content, c.conversationtype " +
                    "FROM MESSAGE m LEFT JOIN CONVERSATION c ON m.conv_id=c.RID " +
                    "WHERE m.RID > ? ORDER BY m.RID ASC",
                arrayOf(watermark.toString()),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val rid = cursor.getLong(0)
                    val convId = cursor.getLong(1)
                    val senderId = cursor.getLong(3)
                    val contentType = cursor.getInt(4)
                    // Single chats carry the peer vid as conversation RID, so
                    // direction survives even without a detected selfVid.
                    val convType = cursor.getInt(9)
                    val direction = when {
                        selfVid != null && senderId.toString() == selfVid -> "out"
                        selfVid == null && convType == 0 && senderId != convId -> "out"
                        else -> "in"
                    }
                    val url = cursor.getString(7) ?: ""
                    val contentBytes = cursor.getBlob(8)
                    // WeCom content_type: 0=text, 2=text(received), 573=system,
                    // 101/105=media with CDN url, 1xxx=app cards.
                    val msgType = when {
                        contentType == 101 || contentType == 105 -> "media"
                        contentType == 573 -> "system"
                        contentType == 0 || contentType == 1 || contentType == 2 -> "text"
                        else -> "other"
                    }
                    // Media metadata lives in the content protobuf (field 3 =
                    // CDN url + md5/filesize runs); the url column only holds a
                    // placeholder ("wwwx").
                    var cdnUrl = ""
                    var mediaMd5 = ""
                    var cachedSize = -1L
                    if (msgType == "media") {
                        val blob = contentBytes?.toString(Charsets.UTF_8) ?: ""
                        val urlMatcher = URL_RUN.matcher(blob)
                        while (urlMatcher.find()) {
                            val u = urlMatcher.group()
                            if (u.length > cdnUrl.length) cdnUrl = u
                        }
                        // all md5 candidates: cache files are named after the
                        // downloaded variant (thumbnail) md5, not the original
                        val md5Matcher = MD5_RUN.matcher(blob)
                        val md5s = LinkedHashSet<String>()
                        while (md5Matcher.find() && md5s.size < 6) md5s.add(md5Matcher.group())
                        mediaMd5 = md5s.firstOrNull() ?: ""
                        cachedSize = probeMediaCache(md5s)
                    }
                    val text = when (msgType) {
                        "media" -> cdnUrl.ifEmpty { url }
                        else -> extractText(contentBytes)
                    }
                    val row = JSONObject()
                        .put("rid", rid)
                        .put("convId", convId)
                        .put("convName", cursor.getString(2) ?: "")
                        .put("senderId", senderId)
                        .put("dir", direction)
                        .put("contentType", contentType)
                        .put("sendTime", cursor.getLong(5))
                        .put("seq", cursor.getLong(6))
                        .put(
                            "text",
                            when (msgType) {
                                "media" -> text.take(MAX_URL)
                                else -> text.take(MAX_CONTENT_TEXT)
                            },
                        )
                        .put("msgType", msgType)
                    if (msgType == "media") {
                        row.put("cdnUrl", cdnUrl.take(MAX_URL))
                        if (mediaMd5.isNotEmpty()) row.put("md5", mediaMd5)
                        if (cachedSize >= 0) row.put("cachedSize", cachedSize)
                    }
                    rows.put(row)
                    count += 1
                    lastRid = rid
                    if (count >= params.maxMessages) {
                        hasMore = true
                        break
                    }
                    if (count % params.batchRows == 0) {
                        flushMessages(syncId, profile, rows, lastRid, true, selfVid)
                        rows = JSONArray()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "messages query failed: ${e.message}")
        }
        if (rows.length() > 0) {
            flushMessages(syncId, profile, rows, lastRid, hasMore, selfVid)
        }
        if (!hasMore) {
            prefs.edit().putLong(wmKey, lastRid).apply()
        }
        return count
    }

    private fun flushMessages(syncId: String, profile: String, rows: JSONArray, watermark: Long, hasMore: Boolean, selfVid: String?) {
        emit(
            syncId, "messages",
            JSONObject()
                .put("profile", profile)
                .put("rows", rows)
                .put("watermark", watermark)
                .put("hasMore", hasMore)
                .put("selfVid", selfVid ?: JSONObject.NULL),
        )
    }

    private fun emitContacts(syncId: String, profile: String, db: SQLiteDatabase) {
        val arr = JSONArray()
        val seen = HashSet<String>()
        try {
            val names = mutableListOf<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name LIKE 'MultiSyncBusiness_%'",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) names.add(cursor.getString(0))
            }
            for (table in names) {
                db.rawQuery("SELECT serial_info FROM `$table`", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val blob = cursor.getBlob(0) ?: continue
                        for (contact in heuristicContact(blob)) {
                            val unionid = contact.optString("unionid")
                            if (unionid.isEmpty() || unionid in seen) continue
                            seen.add(unionid)
                            arr.put(contact)
                            if (arr.length() >= 5000) break
                        }
                    }
                }
                if (arr.length() >= 5000) break
            }
        } catch (e: Exception) {
            Log.w(TAG, "contacts query failed: ${e.message}")
        }
        emit(
            syncId, "contacts",
            JSONObject()
                .put("profile", profile)
                .put("rows", arr)
                .put("note", "heuristic-extracted; protobuf schema pending"),
        )
    }

    /** Best-effort field extraction from the contacts sync protobuf blobs. */
    private fun heuristicContact(blob: ByteArray): List<JSONObject> {
        val text = String(blob, Charsets.UTF_8)
        val matcher = CJK_RUN.matcher(text)
        val runs = mutableListOf<String>()
        while (matcher.find()) runs.add(matcher.group().trim())
        // URLs can be glued to protobuf field bytes ('fhttp...'), so pull them
        // out with a dedicated matcher instead of the run list.
        val avatars = mutableListOf<String>()
        val urlMatcher = URL_RUN.matcher(text)
        while (urlMatcher.find()) avatars.add(urlMatcher.group())
        if (runs.isEmpty()) return emptyList()
        val unionids = runs.filter { UNIONID_RUN.matcher(it).matches() }.distinct()
        val names = runs.filter { run ->
            run.any { it.code in 0x4E00..0x9FFF } && !run.contains("http") && run.length <= 32
        }.distinct()
        if (names.isEmpty()) return emptyList()
        val out = mutableListOf<JSONObject>()
        val count = maxOf(names.size, unionids.size, 1)
        for (i in 0 until count) {
            out.add(
                JSONObject()
                    .put("unionid", unionids.getOrNull(i) ?: "")
                    .put("name", names.getOrNull(i) ?: "")
                    .put("avatar", avatars.getOrNull(i) ?: ""),
            )
        }
        return out
    }

    /** Extracts readable text runs from protobuf blobs (best effort). */
    private fun extractText(blob: ByteArray?): String {
        if (blob == null) return ""
        val text = String(blob, Charsets.UTF_8)
        val matcher = CJK_RUN.matcher(text)
        val runs = mutableListOf<String>()
        while (matcher.find()) runs.add(matcher.group().trim())
        return runs.joinToString(" ")
    }

    private fun emit(syncId: String, phase: String, payload: JSONObject) {
        val body = payload
            .put("syncId", syncId)
            .put("phase", phase)
        EventHub.emit(PortalEvent(type = EventType.WECOM_DB_SYNC, payload = body))
        Log.d(TAG, "db sync $phase: ${body.toString().take(200)}")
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
