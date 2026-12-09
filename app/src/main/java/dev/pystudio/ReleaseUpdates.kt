package dev.pystudio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val RELEASE_PAGE = "https://github.com/Arjunren/PyDa/releases/latest"
internal const val CHECK_INTERVAL = 86_400_000L

internal fun newerRelease(tag: String, installed: String): Boolean {
    fun parts(text: String): List<Int>? {
        val version = text.removePrefix("v")
        if (!Regex("[0-9]+\\.[0-9]+\\.[0-9]+").matches(version)) return null
        return version.split('.').map { it.toIntOrNull() ?: return null }
    }
    val candidate = parts(tag) ?: return false
    val current = parts(installed) ?: return false
    for (i in current.indices) {
        if (candidate[i] != current[i]) return candidate[i] > current[i]
    }
    return false
}

internal class ReleaseUpdates(private val context: Context) {
    private val prefs = context.getSharedPreferences("release-alerts", Context.MODE_PRIVATE)

    fun available(now: Long, installed: String): String? {
        val tag = prefs.getString("latest", "").orEmpty()
        val deferred = prefs.getString("later", "") == tag && now < prefs.getLong("remindAt", 0)
        return tag.takeIf { newerRelease(it, installed) && !deferred }
    }

    fun remindLater(tag: String, now: Long) {
        prefs.edit().putString("later", tag).putLong("remindAt", now + CHECK_INTERVAL).apply()
    }

    @Synchronized fun refresh(now: Long = System.currentTimeMillis()) {
        val elapsed = now - prefs.getLong("checked", 0)
        if (elapsed in 0 until CHECK_INTERVAL) return
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager.getNetworkCapabilities(manager.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) return
        prefs.edit().putLong("checked", now).apply()
        val connection = URL("https://api.github.com/repos/Arjunren/PyDa/releases/latest")
            .openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (connection.responseCode != 200) return
            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            if (!release.getBoolean("draft") && !release.getBoolean("prerelease")) {
                prefs.edit().putString("latest", release.getString("tag_name")).apply()
            }
        } finally { connection.disconnect() }
    }
}
