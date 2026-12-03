package com.eglepaw.app.wecom.db

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Single-worker runtime for [WecomDbSyncer]. DB sync never runs concurrently
 * (it saturates CPU during the memory scan and touches the same temp dirs),
 * and it is fully independent from the RPA op queue — no accessibility usage.
 *
 * Progress and data are streamed as `WECOM_DB_SYNC` events; the action
 * response only acknowledges the enqueue.
 */
object WecomDbRuntime {

    private const val TAG = "WecomDbRuntime"

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "wecom-db-sync").apply { isDaemon = false }
    }
    private val current = AtomicReference<String?>(null)

    /** @return the sync id, or null when a sync is already running. */
    fun enqueue(context: Context, params: JSONObject): String? {
        if (!current.compareAndSet(null, null)) {
            return null
        }
        // Server passes its own syncId; echo it so server-side bookkeeping matches.
        val syncId = (params.optString("syncId", "").ifBlank { null })
            ?: "DB${System.currentTimeMillis()}"
        current.set(syncId)
        val appContext = context.applicationContext
        val maxMessages = params.optInt("maxMessages", 3000)
        val batchRows = params.optInt("batch", 200).coerceIn(50, 1000)
        val deep = params.optBoolean("deep", false)
        val stride = params.optInt("stride", if (deep) 8 else 16)
        val full = params.optBoolean("full", false)
        executor.execute {
            try {
                WecomDbSyncer.run(
                    appContext,
                    WecomDbSyncer.Params(
                        syncId = syncId,
                        maxMessages = maxMessages,
                        batchRows = batchRows,
                        stride = stride,
                        includeDalvik = deep,
                        full = full,
                    ),
                )
            } catch (e: Exception) {
                Log.e(TAG, "sync crashed: ${e.message}")
            } finally {
                current.set(null)
            }
        }
        return syncId
    }

    fun status(): JSONObject {
        return JSONObject()
            .put("running", current.get() != null)
            .put("syncId", current.get() ?: JSONObject.NULL)
    }
}
