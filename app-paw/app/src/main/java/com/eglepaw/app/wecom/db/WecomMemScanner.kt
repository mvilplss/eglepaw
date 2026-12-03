package com.eglepaw.app.wecom.db

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Scans the WeCom process memory for the wxSQLite3 global raw keys.
 *
 * Candidate verification per 16-byte window is one MD5 (page-key derivation)
 * plus one AES-128 block decrypt against the target database page-1 first
 * ciphertext block; a hit must reproduce the plaintext header fragment stored
 * in the file. This mirrors the on-device PoC scanner (~19M windows/s in C;
 * the JVM version runs tens of seconds per dump across cores with stride=4).
 */
object WecomMemScanner {

    private const val TAG = "WecomMemScanner"
    private val SALT = "sAlT".toByteArray(Charsets.UTF_8)

    /** One verification target assembled from an encrypted db's first page. */
    class Target(
        val id: String,
        /** page1 file bytes [8:16] + [24:40] — the first CBC ciphertext block. */
        val ctBlock: ByteArray,
        /** decrypted block must equal this (the plaintext header fragment). */
        val plainPrefix: ByteArray,
        /** page-1 IV, deterministic from the LCG. */
        val iv: ByteArray,
    )

    class KeyHit(
        val targetId: String,
        val keyHex: String,
        val file: String,
        val offset: Long,
    )

    /** Builds a scan target from the first 40 bytes of an encrypted db. */
    fun targetFromPage1(id: String, page1: ByteArray): Target {
        val ct = ByteArray(16)
        System.arraycopy(page1, 8, ct, 0, 8)
        System.arraycopy(page1, 24, ct, 8, 8)
        return Target(id, ct, page1.copyOfRange(16, 24), WecomDbCrypto.wxPageIv(1))
    }

    class Region(val start: Long, val size: Long, val name: String)

    /** Parses `/proc/<pid>/maps` text into scannable writable regions.
     *
     * @param includeDalvik include small dalvik regions (deep scan only);
     *   the wxSQLite codec keys live in native heap allocations.
     */
    fun parseWritableRegions(mapsText: String, includeDalvik: Boolean = false): List<Region> {
        val regions = mutableListOf<Region>()
        val lineRe = Regex("^([0-9a-f]+)-([0-9a-f]+) (....) \\S+ \\S+ \\S+\\s*(.*)$")
        for (line in mapsText.split('\n')) {
            val m = lineRe.find(line.trimEnd()) ?: continue
            val start = m.groupValues[1].toLong(16)
            val end = m.groupValues[2].toLong(16)
            val perms = m.groupValues[3]
            val name = m.groupValues[4].trim()
            val size = end - start
            if ('w' !in perms) continue
            if (size <= 0L || size > 64L * 1024L * 1024L) continue
            val isNative = name.isEmpty() || name.contains("libc_malloc") ||
                name.contains("scudo") || name == "[heap]"
            val isSmallDalvik = name.contains("dalvik") &&
                !name.contains("main space") && !name.contains("large object")
            if (isNative || (includeDalvik && isSmallDalvik)) {
                regions.add(Region(start, size, name))
            }
        }
        return regions
    }

    /**
     * Scans [dumpFiles] for every [Target]; returns hits grouped by target id.
     * Targets stop being tested once found, so the scan exits early when every
     * key has been located. [stride] 16 matches the 16-byte heap-allocation
     * alignment observed for codec keys; use smaller strides only for deep scans.
     */
    fun scan(dumpFiles: List<File>, targets: List<Target>, stride: Int = 16): Map<String, List<KeyHit>> {
        if (targets.isEmpty() || dumpFiles.isEmpty()) return emptyMap()
        val threads = minOf(8, Runtime.getRuntime().availableProcessors())
        val pool: ExecutorService = Executors.newFixedThreadPool(threads)
        val hits = HashMap<String, MutableList<KeyHit>>()
        val hitLock = Any()
        try {
            val futures = mutableListOf<Future<*>>()
            for (file in dumpFiles) {
                futures.add(pool.submit { scanFile(file, targets, stride, hits, hitLock) })
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        return hits
    }

    private fun scanFile(
        file: File,
        targets: List<Target>,
        stride: Int,
        hits: MutableMap<String, MutableList<KeyHit>>,
        hitLock: Any,
    ) {
        // Only windows whose key has not been found yet get tested.
        val pending = synchronized(hitLock) {
            targets.filter { t -> hits[t.id].isNullOrEmpty() }
        }
        if (pending.isEmpty()) return
        val buf = file.readBytes()
        val md = MessageDigest.getInstance("MD5")
        val material = ByteArray(24)
        System.arraycopy(SALT, 0, material, 20, 4)
        material[16] = 1
        material[17] = 0
        material[18] = 0
        material[19] = 0
        var off = 0
        val limit = buf.size - 16
        val ciphers = pending.associate { it.id to Cipher.getInstance("AES/ECB/NoPadding") }
        while (off < limit) {
            var allZero = true
            for (i in 0 until 16) {
                if (buf[off + i] != 0.toByte()) {
                    allZero = false
                    break
                }
            }
            if (allZero) {
                off += stride
                continue
            }
            System.arraycopy(buf, off, material, 0, 16)
            val pageKey = md.digest(material)
            var remaining = 0
            for (target in pending) {
                if (synchronized(hitLock) { !hits[target.id].isNullOrEmpty() }) continue
                remaining += 1
                val cipher = ciphers[target.id]!!
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(pageKey, "AES"))
                val pt = cipher.doFinal(target.ctBlock, 0, 16)
                var match = true
                for (i in 0 until 8) {
                    if ((pt[i].toInt() xor target.iv[i].toInt()) !=
                        target.plainPrefix[i].toInt()
                    ) {
                        match = false
                        break
                    }
                }
                if (match) {
                    synchronized(hitLock) {
                        hits.getOrPut(target.id) { mutableListOf() }.add(
                            KeyHit(
                                target.id,
                                buf.copyOfRange(off, off + 16).toHex(),
                                file.name,
                                off.toLong(),
                            )
                        )
                    }
                }
            }
            if (remaining == 0) return
            off += stride
        }
    }

    private fun ByteArray.toHex(): String {
        val digits = "0123456789abcdef"
        val sb = StringBuilder(size * 2)
        for (b in this) {
            sb.append(digits[(b.toInt() shr 4) and 0xF])
            sb.append(digits[b.toInt() and 0xF])
        }
        return sb.toString()
    }
}
