package io.nightshore.widgets.data

import android.content.Context
import io.nightshore.widgets.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * An optional look at GitHub for a newer release: off until the user says yes, at most once a day, only when the
 * app is opened, and it never downloads or installs anything. It does not exist at all when an app store such as
 * F-Droid installed the app, since that store delivers the updates; the same APK serves both.
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/MahmoudUwk/nightshore/releases/latest"
    const val PAGE = "https://github.com/MahmoudUwk/nightshore/releases/latest"

    /** Installers that keep the app up to date themselves. */
    private val STORES = setOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "org.fdroid.fdroid.privileged", "com.machiav3lli.fdroid", "com.looker.droidify",
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "com.aurora.store", "app.accrescent.client", "com.android.vending",
    )
    @Volatile private var fromStore: Boolean? = null

    fun available(ctx: Context): Boolean = BuildConfig.UPDATE_CHECK && !(fromStore ?: runCatching {
        ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName in STORES
    }.getOrDefault(false).also { fromStore = it })

    /** null until the question has been answered. */
    fun enabled(ctx: Context): Boolean? = Prefs(ctx).sp.let { if (it.contains("update_check")) it.getBoolean("update_check", false) else null }

    fun setEnabled(ctx: Context, on: Boolean) = Prefs(ctx).sp.edit().putBoolean("update_check", on).remove("update_at").apply()

    /** The newer version found by the last check, or null. */
    fun newer(ctx: Context): String? =
        if (!available(ctx) || enabled(ctx) != true) null
        else Prefs(ctx).sp.getString("update_latest", null)?.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }

    /** Asks GitHub if it is allowed to and has not in the last day. */
    suspend fun check(ctx: Context) = withContext(Dispatchers.IO) {
        val sp = Prefs(ctx).sp
        val now = System.currentTimeMillis()
        if (!available(ctx) || enabled(ctx) != true || now - sp.getLong("update_at", 0L) in 0 until 86_400_000L) return@withContext
        runCatching {
            val c = URL(LATEST).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", "nightshore-widgets")
                if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                val tag = JSONObject(c.inputStream.use { it.bufferedReader().readText() }).getString("tag_name")
                sp.edit().putString("update_latest", tag.removePrefix("v")).putLong("update_at", now).apply()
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
