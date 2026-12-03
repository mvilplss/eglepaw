package com.eglepaw.app.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import com.eglepaw.app.location.AndroidLocationSource

/**
 * Extra device facts reported on the reverse-connection handshake, so the backend can show
 * what kind of device logged in: OS, model, app version, network, ANDROID_ID fingerprint,
 * and the last known location when the location permission is granted.
 *
 * IMEI is not used: Android 10+ restricts it to system apps (READ_PRIVILEGED_PHONE_STATE).
 */
object DeviceHandshakeHeaders {

    const val OS_HEADER = "X-Device-OS"
    const val MODEL_HEADER = "X-Device-Model"
    const val APP_VERSION_HEADER = "X-Device-App-Version"
    const val ANDROID_ID_HEADER = "X-Device-Android-ID"
    const val NETWORK_HEADER = "X-Device-Network"
    const val LOCATION_HEADER = "X-Device-Location"

    fun build(context: Context): Map<String, String> {
        val headers = mutableMapOf<String, String>()

        headers[OS_HEADER] = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        Build.MODEL?.takeIf { it.isNotBlank() }?.let { headers[MODEL_HEADER] = it }
        headers[APP_VERSION_HEADER] = appVersion(context)
        headers[ANDROID_ID_HEADER] =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                ?.takeIf { it.isNotBlank() } ?: "unknown"

        networkDescription(context)?.let { headers[NETWORK_HEADER] = it }
        lastKnownLocation(context)?.let { headers[LOCATION_HEADER] = it }

        return headers
    }

    private fun appVersion(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }
    }

    /** e.g. "wifi", "cellular-China Mobile", "ethernet", "none". */
    private fun networkDescription(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "none"
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                "cellular" + carrierName(context)?.let { "-$it" }.orEmpty()

            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "none"
        }
    }

    private fun carrierName(context: Context): String? {
        return try {
            val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
            tm.networkOperatorName?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            // getNetworkOperatorName needs READ_PHONE_STATE; skip the carrier when denied.
            null
        }
    }

    /** "lat,lng" from the freshest cached fix, or a fresh 3s fix when nothing is cached. */
    private fun lastKnownLocation(context: Context): String? {
        return try {
            val source = AndroidLocationSource(context)
            if (!source.hasForegroundPermission()) return null
            val fix = source.lastKnown().maxByOrNull { it.elapsedRealtimeNanos }
                ?: source.current(3_000L)
                ?: return null
            String.format(java.util.Locale.US, "%.6f,%.6f", fix.latitude, fix.longitude)
        } catch (_: SecurityException) {
            null
        }
    }
}
