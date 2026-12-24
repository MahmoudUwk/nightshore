package io.nightshore.widgets.data

import android.content.Context
import io.nightshore.widgets.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Looks on GitHub for a newer release, only when the button in the app is tapped. Nothing is checked, downloaded or
 * installed in the background. The button is not there when an app store such as F-Droid installed the app, since
 * that store delivers the updates; the same APK serves both.
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/MahmoudUwk/nightshore/releases/latest"
    private const val PAGE = "https://github.com/MahmoudUwk/nightshore/releases/latest"
    private const val DOWNLOADS = "https://github.com/MahmoudUwk/nightshore/releases/download/"

    /** [download] is the APK itself, or the release page if there is none. */
    class Release(val version: String, val download: String)

    /** Installers that keep the app up to date themselves. */
    private val STORES = setOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "org.fdroid.fdroid.privileged", "com.machiav3lli.fdroid", "com.looker.droidify",
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "com.aurora.store", "app.accrescent.client", "com.android.vending",
    )
    @Volatile private var fromStore: Boolean? = null

    fun available(ctx: Context): Boolean = BuildConfig.UPDATE_CHECK && !(fromStore ?: runCatching {
        ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName in STORES
    }.getOrDefault(false).also { fromStore = it })

    /** The newer release if there is one, or null when this is the latest. */
    suspend fun find(): Result<Release?> = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(LATEST).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", "nightshore-widgets")
                if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                val release = JSONObject(c.inputStream.use { it.bufferedReader().readText() })
                val version = release.getString("tag_name").removePrefix("v")
                val files = release.getJSONArray("assets")
                val apk = (0 until files.length()).map { files.getJSONObject(it).getString("browser_download_url") }
                    .firstOrNull { it.startsWith(DOWNLOADS) && it.endsWith(".apk") }
                if (isNewer(version, BuildConfig.VERSION_NAME)) Release(version, apk ?: PAGE) else null
            } finally {
                c.disconnect()
            }
        }
    }

    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
