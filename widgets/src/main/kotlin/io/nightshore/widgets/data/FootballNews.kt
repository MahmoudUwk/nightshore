package io.nightshore.widgets.data

import android.content.Context
import android.util.JsonReader
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime

/** A football story. [teams] and [comps] are what it is about, the main one first. */
class Story(val title: String, val text: String, val link: String, val at: Long, val headline: Boolean, val teams: List<Side>, val comps: List<String>)

/**
 * Football stories from ESPN's public news feed: the headline, a sentence and a link to the rest. Like the matches, they are
 * fetched only while a Matches widget is placed or its list is open.
 */
object FootballNews {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    const val SITE = "https://www.espn.com/"
    private val memory = LruCache<String, List<Story>>(24)

    /** The general feed is kept with the app's data because the widget shows it; those of single teams are only a cache. */
    private fun file(ctx: Context, team: String) = if (team.isEmpty()) File(ctx.filesDir, "football_news.json") else File(File(ctx.cacheDir, "news").apply { mkdirs() }, "$team.json")

    fun onWidget(ctx: Context): Boolean = Prefs(ctx).sp.getBoolean("football_news", true)
    fun setOnWidget(ctx: Context, on: Boolean) = Prefs(ctx).sp.edit().putBoolean("football_news", on).apply()

    /** The stored stories about [team], or the general ones when it is empty. */
    fun load(ctx: Context, team: String = ""): List<Story> {
        memory.get(team)?.let { return it }
        val f = file(ctx, team)
        return if (!f.exists()) emptyList() else runCatching { decode(JSONArray(f.readText())) }.onFailure { Log.w(TAG, "unreadable stories: $it") }.getOrDefault(emptyList()).also { memory.put(team, it) }
    }

    /** Fetches when the stored copy is older than [maxAge]. Throws when that fails. */
    suspend fun refresh(ctx: Context, team: String = "", maxAge: Long) = withContext(Dispatchers.IO) {
        val f = file(ctx, team)
        if (System.currentTimeMillis() - f.lastModified() in 0 until maxAge) return@withContext
        val url = "${MatchRepo.ESPN}/all/news?limit=50" + (if (team.isEmpty()) "" else "&team=$team")
        val stories = MatchRepo.get(url) { s -> JsonReader(s.bufferedReader()).use { parse(MatchRepo.tree(it, NOISE) as JSONObject) } }
        val tmp = File("${f.path}.${System.nanoTime()}")
        tmp.writeText(encode(stories).toString())
        tmp.renameTo(f)
        memory.put(team, stories)
        if (team.isEmpty()) Log.i(TAG, "Football news ok: ${stories.size} stories")
    }

    /** The general feed and those of the favourite teams. True when at least one of them answered. */
    suspend fun refreshAll(ctx: Context, taste: Taste, maxAge: Long): Boolean = coroutineScope {
        val gate = Semaphore(4)
        (listOf("") + followed(taste)).map { t -> async { gate.withPermit { runCatching { refresh(ctx, t, maxAge) }.onFailure { Log.w(TAG, "football news failed: $it") }.isSuccess } } }.awaitAll().any { it }
    }

    private fun followed(taste: Taste) = if (taste.vip) emptyList() else taste.teams.map { it.id }.filter(::has)

    /** Whether a team can have stories here at all: the ones that only FIFA knows cannot. */
    fun has(team: String) = team.isNotEmpty() && team.all { it.isDigit() }

    /** What is worth reading for this person, latest first: their teams, and the big stories about the rest. */
    fun big(ctx: Context, taste: Taste, now: Long): List<Story> =
        choose(load(ctx) + followed(taste).flatMap { load(ctx, it) }, taste, now, 7 * DAY, perTeam = 4).sortedByDescending { it.at }

    /**
     * What the widget can fill its free room with, best first: one story for each team of the last day and a half, and only
     * after those a second about the same team or an older one.
     */
    fun top(ctx: Context, taste: Taste, now: Long, count: Int = 9): List<Story> =
        (choose(load(ctx), taste, now, 36 * HOUR, perTeam = 1) + choose(load(ctx), taste, now, 3 * DAY, perTeam = 3)).distinctBy { it.link }.take(count)

    private fun choose(all: List<Story>, taste: Taste, now: Long, maxAge: Long, perTeam: Int): List<Story> {
        val mine = if (taste.vip) emptySet() else taste.teams.map { it.id }.toSet()
        fun weight(s: Story): Int {
            val about = s.teams.map { it.id }
            // A round-up names many teams and is about none of them, except perhaps the first.
            val favourite = about.take(if (about.size > 3) 1 else 3).any { it in mine }
            val big = about.take(if (about.size > 3) 1 else 2).any { Football.bigClub(it) }
            // Someone who has switched off a competition has no use for its stories either.
            if (!favourite && s.comps.mapNotNull { Football.comp(it) }.let { c -> c.isNotEmpty() && c.none { it.group in taste.groups } }) return 0
            return (if (favourite) 3 else 0) + (if (big) 2 else if (about.firstOrNull()?.let { Football.big(it) } == true) 1 else 0) + (if (s.headline) 1 else 0)
        }
        val taken = HashMap<String, Int>()
        return all.distinctBy { it.link }.filter { now - it.at < maxAge }.map { it to weight(it) }.filter { it.second >= 2 }
            // A day is worth as much as a favourite: yesterday's big story gives way to today's.
            .sortedByDescending { (s, w) -> w - (now - s.at) / (DAY / 3f) }
            .map { it.first }.filter { s -> s.teams.firstOrNull()?.id.orEmpty().let { t -> taken.merge(t, 1, Int::plus)!! <= perTeam } }
    }

    // --- Feed -----------------------------------------------------------------------------------------------------

    private val NOISE = setOf("images", "byline", "api", "app", "mobile", "athlete", "athletes", "league", "team", "guid", "contributor")

    /** Betting, television listings and running commentary are not news. */
    private val SKIP = Regex("how to watch|\\bodds\\b|\\bbet(s|ting)?\\b|live blog|\\bfantasy\\b|as it happened", RegexOption.IGNORE_CASE)
    private val SKIP_TOPICS = setOf("live blog", "blog - the toe poke")

    private fun parse(d: JSONObject): List<Story> {
        val a = d.getJSONArray("articles")
        return (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { o ->
            val type = o.optString("type")
            if (type != "Story" && type != "HeadlineNews" && type != "Recap") return@mapNotNull null
            val link = o.optJSONObject("links")?.optJSONObject("web")?.optString("href").orEmpty().replaceFirst("http://", "https://")
            val title = o.optString("headline").trim()
            val tags = o.optJSONArray("categories")?.let { c -> (0 until c.length()).mapNotNull { c.optJSONObject(it) } }.orEmpty()
            fun of(kind: String) = tags.filter { it.optString("type") == kind }
            // Only links to the site itself are kept: a tap must never open anything else.
            if (title.isEmpty() || !link.startsWith(SITE) || o.optString("premium") == "true" || SKIP.containsMatchIn(title) || of("topic").any { it.optString("description") in SKIP_TOPICS }) return@mapNotNull null
            Story(
                title, o.optString("description").trim(), link, runCatching { OffsetDateTime.parse(o.getString("published")).toInstant().toEpochMilli() }.getOrNull() ?: return@mapNotNull null,
                type == "HeadlineNews",
                of("team").filter { it.optString("teamId").isNotEmpty() }.distinctBy { it.optString("teamId") }.take(6).map { t ->
                    val id = t.optString("teamId")
                    val name = t.optString("description")
                    Side(id, name, MatchRepo.SHORT[name] ?: name, "https://a.espncdn.com/i/teamlogos/soccer/500/$id.png")
                }.sortedBy { t -> named(title, t.name) },
                of("league").mapNotNull { l -> Regex("~l:(\\d+)").find(l.optString("uid"))?.groupValues?.get(1) }.distinct(),
            )
        }.sortedByDescending { it.at }
    }

    private val COMMON = setOf("Real", "Manchester", "West", "Sporting", "Club", "South", "North", "New", "United")

    /** Where a headline first names a team, so that the one it is about leads and not the one that happens to be tagged first. */
    private fun named(title: String, team: String): Int =
        listOf(team, team.replace("Manchester ", "Man "), team.substringBefore(' ').takeIf { it.length > 3 && it !in COMMON } ?: team)
            .map { title.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: Int.MAX_VALUE

    private fun encode(list: List<Story>) = JSONArray().also { a ->
        for (s in list) a.put(
            JSONObject().put("t", s.title).put("d", s.text).put("l", s.link).put("a", s.at).put("h", s.headline).put("c", JSONArray(s.comps))
                .put("s", JSONArray().also { t -> s.teams.forEach { t.put(JSONArray().put(it.id).put(it.name).put(it.short).put(it.logo)) } }),
        )
    }

    private fun decode(a: JSONArray): List<Story> = (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val t = o.getJSONArray("s")
        val c = o.getJSONArray("c")
        Story(o.getString("t"), o.getString("d"), o.getString("l"), o.getLong("a"), o.getBoolean("h"),
            (0 until t.length()).map { k -> t.getJSONArray(k).let { Side(it.getString(0), it.getString(1), it.getString(2), it.getString(3)) } }, (0 until c.length()).map { c.getString(it) })
    }
}
