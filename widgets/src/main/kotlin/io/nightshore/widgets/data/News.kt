package io.nightshore.widgets.data

import android.content.Context
import android.util.Log
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

class NewsItem(val title: String, val link: String, val at: Long, val summary: String)

/**
 * Headlines from HuggingNews' own Atom feed (https://huggingnews.com/feed.xml): the site publishes it for
 * exactly this, so nothing is scraped. Requests are conditional, so an unchanged feed costs a few hundred bytes.
 */
object NewsRepo {
    private const val FEED = "https://huggingnews.com/feed.xml"
    const val SITE = "https://huggingnews.com/"
    private const val SCHEMA = 2
    @Volatile private var cached: Pair<String, List<NewsItem>>? = null

    fun load(context: Context): List<NewsItem> {
        val json = Prefs(context).sp.getString("news_json", null) ?: return emptyList()
        cached?.let { if (it.first == json) return it.second }
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                NewsItem(o.getString("t"), o.getString("l"), o.getLong("a"), o.optString("s"))
            }
        }.getOrDefault(emptyList()).also { cached = json to it }
    }

    fun fetchedAt(context: Context): Long = Prefs(context).sp.getLong("news_at", 0L)

    /** Fetches when the stored copy is older than [maxAgeMs]. Returns true when new stories arrived. */
    fun refresh(context: Context, maxAgeMs: Long): Boolean {
        val sp = Prefs(context).sp
        val age = System.currentTimeMillis() - sp.getLong("news_at", 0L)
        if (sp.contains("news_json") && age in 0 until maxAgeMs) return false
        val c = URL(FEED).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "nightshore-widgets (https://github.com/MahmoudUwk/nightshore)")
        // Stored stories from before full summaries were kept are refetched once, unconditionally.
        if (sp.getInt("news_schema", 1) == SCHEMA) sp.getString("news_modified", null)?.let { c.setRequestProperty("If-Modified-Since", it) }
        try {
            val now = System.currentTimeMillis()
            if (c.responseCode == 304) {
                sp.edit().putLong("news_at", now).apply()
                Log.i(TAG, "HuggingNews: unchanged")
                return false
            }
            if (c.responseCode != 200) error("HTTP ${c.responseCode} from huggingnews.com")
            val items = c.inputStream.use { parse(it) }.sortedByDescending { it.at }.take(40)
            if (items.isEmpty()) error("feed had no entries")
            val arr = JSONArray()
            for (n in items) arr.put(JSONObject().put("t", n.title).put("l", n.link).put("a", n.at).put("s", n.summary))
            val before = load(context).firstOrNull()?.link
            sp.edit().putString("news_json", arr.toString()).putLong("news_at", now)
                .putString("news_modified", c.getHeaderField("Last-Modified")).putInt("news_schema", SCHEMA).apply()
            Log.i(TAG, "HuggingNews ok: ${items.size} stories, newest ${(now - items.first().at) / 60_000} min old")
            return items.first().link != before
        } finally {
            c.disconnect()
        }
    }

    private fun parse(stream: java.io.InputStream): List<NewsItem> {
        val out = ArrayList<NewsItem>()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(stream, null)
        var title = ""; var link = ""; var at = 0L; var summary = ""; var inEntry = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) {
                when (p.name) {
                    "entry" -> { inEntry = true; title = ""; link = ""; at = 0L; summary = "" }
                    "title" -> if (inEntry) title = p.nextText().trim()
                    "link" -> if (inEntry && link.isEmpty()) link = p.getAttributeValue(null, "href") ?: ""
                    "published" -> if (inEntry) at = runCatching { Instant.parse(p.nextText().trim()).toEpochMilli() }.getOrDefault(0L)
                    "updated" -> if (inEntry && at == 0L) at = runCatching { Instant.parse(p.nextText().trim()).toEpochMilli() }.getOrDefault(0L)
                    "summary" -> if (inEntry) summary = p.nextText().replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(2000)
                }
            } else if (p.eventType == XmlPullParser.END_TAG && p.name == "entry") {
                inEntry = false
                // Only https links to the site itself are kept: a widget tap must never open anything else.
                if (title.isNotEmpty() && link.startsWith(SITE)) out += NewsItem(title, link, at, summary)
            }
        }
        return out
    }

    /** "12m", "3h", "2d" */
    fun ago(at: Long, now: Long): String {
        val m = ((now - at) / 60_000).coerceAtLeast(0)
        return when {
            m < 60 -> "${m.coerceAtLeast(1)}m"
            m < 48 * 60 -> "${m / 60}h"
            else -> "${m / 1440}d"
        }
    }
}
