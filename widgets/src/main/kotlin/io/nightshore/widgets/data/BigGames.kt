package io.nightshore.widgets.data

import android.content.Context
import android.util.JsonReader
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** [ink] tints a sport's mark; [hours] is how long one of its games can take. */
enum class Sport(val label: String, val ink: Int, val hours: Float) {
    AMERICAN_FOOTBALL("American football", 0xFFD9A06B.toInt(), 4.5f), BASKETBALL("Basketball", 0xFFF0975A.toInt(), 3.2f), HOCKEY("Ice hockey", 0xFF8CCBF2.toInt(), 3.5f),
    BASEBALL("Baseball", 0xFFEE8B8B.toInt(), 4.5f), FIGHTS("MMA", 0xFFF0707A.toInt(), 5f), BOXING("Boxing", 0xFFE79AC0.toInt(), 6f),
    MUAY_THAI("Muay Thai", 0xFFF2B36B.toInt(), 5f), RACING("Motor racing", 0xFFF3C94B.toInt(), 3f),
    TENNIS("Tennis", 0xFFCFE26A.toInt(), 5.5f), GOLF("Golf", 0xFF7EE0B5.toInt(), 12f), RUGBY("Rugby", 0xFFB9A5F2.toInt(), 2.3f), CRICKET("Cricket", 0xFF9BB4E8.toInt(), 9f),
}

/** One of two opponents. [score] is empty before the start, and sets won in tennis. */
class Rival(val side: Side, val score: String, val won: Boolean)

/**
 * A final, a title fight, a major: something people who don't follow the sport tune in for. [rivals] is empty until both
 * are known, and always for a race or a golf tournament, where [result] says who leads or won.
 */
class BigGame(
    val id: String, val sport: Sport, val title: String, val series: String, val detail: String, val at: Long, val timeKnown: Boolean,
    val state: MatchState, val clock: String, val rivals: List<Rival>, val result: String, val venue: String, val tv: String, val link: String,
    /** Where to ask for this one alone while it is on: the feed's path, the event and, for one of several contests in it, that contest. */
    internal val feed: String, internal val event: String, internal val contest: String,
) {
    private val length get() = (sport.hours * 3_600_000L).toLong()

    /** The day it is on. Without a time the feed means a day in America, whatever the time zone here. */
    fun date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(if (timeKnown) zone else BigGameRepo.EASTERN).toLocalDate()

    fun running(now: Long): Boolean = state == MatchState.LIVE || (state == MatchState.PRE && timeKnown && now >= at && now - at < length)
    fun over(now: Long): Boolean = state == MatchState.POST || (state == MatchState.PRE && now - at >= if (timeKnown) length else 18 * 3_600_000L)

    /** About when it ended, for sorting out what is still news. */
    fun ended(): Long = at + if (timeKnown) length else 24 * 3_600_000L

    /** "Van v Kape", or empty while nobody knows who will be in it. */
    fun pairing(): String = if (rivals.size == 2) "${rivals[0].side.short} v ${rivals[1].side.short}" else ""
}

/**
 * The biggest events of every sport but football, mostly from ESPN's public scoreboards. Which ones count is decided here by
 * fixed rules: see [FEEDS]. Fetched only while the widget is placed or its list is open.
 */
object BigGameRepo {
    private const val BASE = "https://site.api.espn.com/apis/site/v2/sports"
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    val EASTERN: ZoneId = ZoneId.of("America/New_York")
    private val lock = Mutex()
    @Volatile private var cached: List<BigGame>? = null

    private fun dir(ctx: Context) = File(ctx.filesDir, "big").apply { mkdirs() }
    fun fetchedAt(ctx: Context): Long = Prefs(ctx).sp.getLong("big_at", 0L)

    fun off(ctx: Context): Set<Sport> = Prefs(ctx).sp.getStringSet("sports_off", emptySet()).orEmpty().mapNotNull { n -> Sport.entries.firstOrNull { it.name == n } }.toSet()
    fun setOff(ctx: Context, off: Set<Sport>) = Prefs(ctx).sp.edit().putStringSet("sports_off", off.map { it.name }.toSet()).apply()

    /** Everything known, in order of time, from the sports that are switched on. */
    fun load(ctx: Context): List<BigGame> {
        val all = cached ?: dir(ctx).listFiles { f -> f.name.endsWith(".json") }.orEmpty().flatMap { read(it) }.distinctBy { it.id }.sortedBy { it.at }.also { cached = it }
        val off = off(ctx)
        return all.filter { it.sport !in off && it.state != MatchState.OFF }
    }

    /** Asks again for whatever can have changed. True when anything was fetched; throws when nothing could be. */
    suspend fun refresh(ctx: Context, force: Boolean): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            val off = off(ctx)
            val wanted = FEEDS.filter { it.sport !in off }.flatMap { f -> f.periods(now).map { f to it } }
            val known = wanted.map { (f, p) -> f.file(p) }.toSet() + FEEDS.filter { it.sport in off }.flatMap { f -> f.periods(now).map { f.file(it) } }
            dir(ctx).listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() } // seasons gone by
            val due = wanted.filter { (f, p) -> stale(File(dir(ctx), f.file(p)), p, now, force) }
            val gate = Semaphore(4)
            val results = coroutineScope {
                due.map { (f, p) ->
                    async { gate.withPermit { runCatching { write(File(dir(ctx), f.file(p)), ask(f, p, now)) }.onFailure { Log.w(TAG, "${f.path} $p failed: $it") } } }
                }.awaitAll()
            }
            cached = null
            val failed = results.mapNotNull { it.exceptionOrNull() }
            if (due.isNotEmpty() && failed.size == due.size) throw failed.first()
            if (due.isNotEmpty()) {
                Prefs(ctx).sp.edit().putLong("big_at", now).apply()
                Log.i(TAG, "Big games ok: ${due.size} asked, ${failed.size} failed, ${load(ctx).count { !it.over(now) }} to come")
            }
            due.isNotEmpty()
        }
    }

    /** The same games, asked for by their event alone. What they are called and why they count stays as it was. */
    internal fun again(f: Feed, event: String, games: List<BigGame>, now: Long): List<BigGame> {
        val e = MatchRepo.get("$BASE/${f.path}/scoreboard/$event") { s -> JsonReader(s.bufferedReader()).use { event(it, f) } }
        return games.map { g -> fill(f, Pick(e, contest(e, g.contest), g.title, g.detail, g.at, g.timeKnown, g.id), now) }
    }

    internal fun ask(f: Feed, period: String, now: Long): List<BigGame> = f.load?.invoke(f, now) ?: f.pick(events("$BASE/${f.path}/scoreboard?dates=$period&limit=400", f)).map { fill(f, it, now) }

    private fun stale(f: File, period: String, now: Long, force: Boolean): Boolean {
        val age = now - f.lastModified()
        if (!f.exists() || age < 0) return true
        // A whole schedule at once: a game on it is followed by itself while it is on.
        if (period == WHOLE) return age > if (force) HOUR else DAY
        val near = read(f).any { it.at - now < 36 * HOUR && now - it.ended() < 6 * HOUR }
        val first = if (period.length == 6) LocalDate.of(period.take(4).toInt(), period.drop(4).toInt(), 1) else LocalDate.of(period.toInt(), 1, 1)
        val soon = first.atStartOfDay(EASTERN).toInstant().toEpochMilli() - now < 35 * DAY
        return age > when {
            near -> if (force) 60_000L else 3 * HOUR
            soon -> if (force) HOUR else DAY
            else -> 7 * DAY
        }
    }

    /** Only the events that are on, one small request each. A tennis tournament comes with every match, so it is asked less often. */
    suspend fun refreshLive(ctx: Context, running: List<BigGame>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            var any = false
            for ((key, games) in running.filter { '/' in it.feed }.groupBy { it.feed to it.event }) {
                val f = FEEDS.firstOrNull { it.path == key.first } ?: continue
                val file = dir(ctx).listFiles().orEmpty().firstOrNull { d -> read(d).any { it.id == games[0].id } } ?: continue
                if (f.sport == Sport.TENNIS && now - Prefs(ctx).sp.getLong("big_tennis_at", 0L) in 0 until 5 * 60_000L) continue
                runCatching {
                    val fresh = again(f, key.second, games, now).associateBy { it.id }
                    val age = file.lastModified()
                    write(file, read(file).map { fresh[it.id] ?: it })
                    file.setLastModified(age)
                    if (f.sport == Sport.TENNIS) Prefs(ctx).sp.edit().putLong("big_tennis_at", now).apply()
                    any = true
                }.onFailure { Log.w(TAG, "live failed for ${f.path}: $it") }
            }
            cached = null
            if (any) Prefs(ctx).sp.edit().putLong("big_at", now).apply()
        }
    }

    // --- What counts ----------------------------------------------------------------------------------------------

    /** An event worth showing and the contest in it that matters: the main fight, the race itself, the final. */
    internal class Pick(val event: JSONObject, val contest: JSONObject?, val title: String, val detail: String, val at: Long, val timeKnown: Boolean, val id: String)

    /**
     * One scoreboard. It is asked by month, in the [months] when it can hold something big, or by year when [months] is null.
     * [years] leaves out the years without a tournament.
     */
    internal class Feed(
        val path: String, val sport: Sport, val series: String, val months: Set<Int>?, val years: (Int) -> Boolean = { true },
        /** Names of events whose contents are needed; those of others are skipped unread, which for golf saves megabytes. */
        val open: Regex? = null, val pick: (List<JSONObject>) -> List<Pick> = { emptyList() },
        /** For what is not on a scoreboard: reads its own source, in the [months] given. */
        val load: ((Feed, Long) -> List<BigGame>)? = null,
    ) {
        fun file(period: String) = "${path.replace('/', '-')}_$period.json"

        fun periods(now: Long): List<String> {
            fun month(ms: Long) = YearMonth.from(Instant.ofEpochMilli(ms).atZone(EASTERN))
            val first = month(now - 2 * DAY)
            if (load != null) return if (months == null || month(now).monthValue in months) listOf(WHOLE) else emptyList()
            if (months == null) return listOf(first.year, month(now + 300 * DAY).year).distinct().filter(years).map { "$it" }
            // A sport that is on all year is only worth looking a few months ahead.
            return (0L..if (months.size == 12) 3L else 10L).map { first.plusMonths(it) }.filter { it.monthValue in months && years(it.year) }.map { "%04d%02d".format(it.year, it.monthValue) }
        }
    }

    /** Team sports name the round of each game in a note: "Super Bowl LXI", "NBA Finals - Game 3". */
    private fun rounds(vararg rules: Pair<String, ((MatchResult) -> String)?>): (List<JSONObject>) -> List<Pick> {
        val compiled = rules.map { (r, title) -> Regex(r) to title }
        return { events ->
            events.mapNotNull { e ->
                val c = e.contests().firstOrNull() ?: return@mapNotNull null
                val note = c.optJSONArray("notes").objects().firstOrNull()?.str("headline").orEmpty()
                compiled.firstNotNullOfOrNull { (r, title) -> r.find(note)?.let { m -> title?.invoke(m) ?: note.replace(" - ", ", ") } }?.let { pick(e, c, it) }
            }
        }
    }

    private fun pick(e: JSONObject, c: JSONObject?, title: String, detail: String = "", id: String = e.str("id")) =
        Pick(e, c, title, detail, instant(c?.str("date").orEmpty().ifEmpty { e.str("date") }), (c ?: e).optString("timeValid") != "false", id)

    private const val LAST_TWO = "(East|West)(?:ern)?(?: Conf\\w*)? Finals? - Game 7"
    private val GOLD: Pair<String, ((MatchResult) -> String)?> = "(?i)gold medal|(?<!quarter|semi|quarter-|semi-)\\bfinal\\b|championship( game)?$" to { _ -> "Final" }
    private val ALL_YEAR = (1..12).toSet()
    private const val WHOLE = "all"

    internal val FEEDS: List<Feed> = listOf(
        Feed("football/nfl", Sport.AMERICAN_FOOTBALL, "NFL", setOf(1, 2), pick = rounds("^Super Bowl.*" to null, "^(AFC|NFC) Championship" to { it.value })),
        Feed("football/college-football", Sport.AMERICAN_FOOTBALL, "College football", setOf(1), pick = rounds("Playoff National Championship" to { _ -> "National Championship" })),
        Feed("basketball/nba", Sport.BASKETBALL, "NBA", setOf(5, 6), pick = rounds("^NBA Finals.*" to null, "(East|West)(?:ern)?(?: Conf\\w*)? Finals - (Game \\d)" to { "${it.groupValues[1]} Finals, ${it.groupValues[2]}" })),
        Feed("basketball/nba", Sport.BASKETBALL, "NBA", setOf(11, 12, 1, 2, 3, 4), load = ::topTeams),
        Feed("basketball/mens-college-basketball", Sport.BASKETBALL, "College basketball", setOf(4), pick = rounds("^NCAA.*National Championship$" to { _ -> "March Madness final" })),
        Feed("basketball/fiba", Sport.BASKETBALL, "Basketball World Cup", setOf(8, 9), { it % 4 == 3 }, pick = rounds(GOLD)),
        Feed("basketball/mens-olympics-basketball", Sport.BASKETBALL, "Olympic basketball", setOf(7, 8), { it % 4 == 0 }, pick = rounds(GOLD)),
        Feed("hockey/nhl", Sport.HOCKEY, "NHL", setOf(5, 6), pick = rounds("^Stanley Cup Final.*" to null, LAST_TWO to { "${it.groupValues[1]} Final, Game 7" })),
        Feed("hockey/hockey-world-cup", Sport.HOCKEY, "World Cup of Hockey", setOf(2), { it % 4 == 0 }, pick = rounds(GOLD)),
        Feed("hockey/olympics-mens-ice-hockey", Sport.HOCKEY, "Olympic hockey", setOf(2), { it % 4 == 2 }, pick = rounds(GOLD)),
        Feed("baseball/mlb", Sport.BASEBALL, "MLB", setOf(10, 11), pick = rounds("^World Series.*" to null, "([AN]LCS).*Game 7" to { "${it.groupValues[1]}, Game 7" })),
        Feed("baseball/world-baseball-classic", Sport.BASEBALL, "World Baseball Classic", setOf(3), pick = rounds(GOLD)),
        Feed("mma/ufc", Sport.FIGHTS, "UFC", ALL_YEAR, open = Regex("^UFC \\d+"), pick = ::fights),
        Feed("mma/mvp", Sport.FIGHTS, "MMA", null, pick = { l -> l.map { e -> pick(e, e.contests().lastOrNull(), e.str("name").substringBefore(':')) } }),
        Feed("boxing", Sport.BOXING, "Boxing", null, load = ::boxing),
        Feed("one", Sport.MUAY_THAI, "ONE Championship", null, load = ::oneChampionship),
        Feed("racing/f1", Sport.RACING, "Formula 1", null, pick = ::grandsPrix),
        Feed("racing/irl", Sport.RACING, "IndyCar", setOf(5), pick = { races(it, "Indianapolis 500") }),
        Feed("racing/nascar-premier", Sport.RACING, "NASCAR", setOf(2), pick = { races(it, "Daytona 500") }),
        Feed("tennis/atp", Sport.TENNIS, "Tennis", setOf(1, 2, 5, 6, 7, 8, 9, 11), open = Regex("Australian Open|Roland Garros|Wimbledon|^US Open|^(?!Next).*ATP Finals"), pick = ::tennis),
        Feed("golf/pga", Sport.GOLF, "Golf", setOf(4, 5, 6, 7, 9), open = GOLF_MAJORS, pick = ::majors),
        Feed("rugby/180659", Sport.RUGBY, "Six Nations", setOf(2, 3), pick = ::sixNations),
        Feed("rugby/164205", Sport.RUGBY, "Rugby World Cup", null, { it % 4 == 3 }, pick = ::rugbyWorldCup),
        Feed("cricket/8039", Sport.CRICKET, "Cricket World Cup", null, { it % 4 == 3 }, pick = ::cricket),
        Feed("cricket/8604", Sport.CRICKET, "T20 World Cup", null, { it % 2 == 0 }, pick = ::cricket),
    )

    /**
     * The regular season has 1,230 games, so only the summits count: two of the five best teams of the moment, on national
     * television, in the coming month. Which five changes with the standings.
     */
    private fun topTeams(f: Feed, now: Long): List<BigGame> {
        fun json(url: String) = MatchRepo.get(url) { s -> JsonReader(s.bufferedReader()).use { MatchRepo.tree(it, setOf("links", "tickets", "leaders", "seasons")) } as JSONObject }
        val best = json("https://site.api.espn.com/apis/v2/sports/${f.path}/standings").optJSONArray("children").objects().flatMap { it.optJSONObject("standings")?.optJSONArray("entries").objects() }.map { e ->
            val stats = e.optJSONArray("stats").objects().associate { it.str("name") to (it.str("value").toFloatOrNull() ?: 0f) }
            Triple(e.getJSONObject("team").str("id"), stats["winPercent"] ?: 0f, (stats["wins"] ?: 0f) + (stats["losses"] ?: 0f))
        }.sortedByDescending { it.second }.take(5)
        // In the first weeks the standings mean little.
        if (best.size < 5 || best.any { it.third < 12 }) return emptyList()
        val rank = best.withIndex().associate { (i, t) -> t.first to i + 1 }
        return best.flatMap { json("$BASE/${f.path}/teams/${it.first}/schedule").optJSONArray("events").objects() }.distinctBy { it.str("id") }.mapNotNull { e ->
            val c = e.contests().firstOrNull() ?: return@mapNotNull null
            val places = c.optJSONArray("competitors").objects().sortedBy { it.str("homeAway") != "home" }.mapNotNull { rank[it.str("id")] }
            val at = instant(c.str("date"))
            if (places.size < 2 || at < now - 2 * DAY || at > now + 31 * DAY || national(c).none { it != "NBA TV" && it != "NBA League Pass" }) null
            else fill(f, pick(e, c, "", "No. ${places[0]} v no. ${places[1]} in the NBA"), now).titled { it.pairing() }
        }.filter { it.title.isNotEmpty() }
    }

    private fun national(c: JSONObject) = c.optJSONArray("broadcasts").objects().filter { (it.optJSONObject("market")?.str("type") ?: it.str("market")).equals("national", ignoreCase = true) }.flatMap(::channels)

    private fun channels(b: JSONObject): List<String> = b.optJSONArray("names")?.let { n -> (0 until n.length()).map { n.getString(it) } } ?: listOfNotNull(b.optJSONObject("media")?.str("shortName")?.ifEmpty { null })

    private fun BigGame.titled(title: (BigGame) -> String) = BigGame(id, sport, title(this), series, detail, at, timeKnown, state, clock, rivals, result, venue, tv, link, feed, event, contest)

    private val WEIGHT = Regex("((?:women['\u2019]s )?(?:junior |super |light )?(?:straw|fly|bantam|feather|light|welter|middle|cruiser|heavy)weight)s?")
    private val FIGHT = Regex("(.+?) vs\\. (.+?), \\d+ rounds, (.*)")

    /**
     * ESPN keeps one page with every fight, and picks the "key dates" itself. Those count, and so do heavyweight title fights
     * and the main fight of a pay-per-view or Netflix card. The page has days but no hours, and no results.
     */
    private fun boxing(f: Feed, now: Long): List<BigGame> {
        val page = MatchRepo.get("https://content.core.api.espn.com/v1/sports/news/12508267") { s -> JSONObject(s.bufferedReader().readText()) }.getJSONArray("headlines").getJSONObject(0)
        fun plain(s: String) = android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        val html = page.getString("story")
        val written = Instant.ofEpochMilli(instant(page.str("lastModified"))).atZone(EASTERN).toLocalDate()
        val out = LinkedHashMap<String, BigGame>()
        fun add(head: String, fight: String) {
            // "Feb. 27: Atlanta, Georgia (TNT and DAZN)" and "Jaron Ennis vs. Josh Kelly, 12 rounds, for Ennis' WBO and WBA junior middleweight titles"
            val (month, day, rest) = Regex("^([A-Z][a-z]{2})[a-z]*\\.? (\\d+): (.*)").find(head)?.destructured ?: return
            val (one, two, stake) = FIGHT.find(fight.substringAfter("Title fight:").replace(Regex("[\"\u201C][^\"\u201D]*[\"\u201D] ?"), "").trim())?.destructured ?: return
            if (one.contains("TBA") || two.contains("TBA")) return
            val m = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").indexOf(month) + 1
            // The page names no years. A month well behind the day it was written is next year's.
            val date = runCatching { LocalDate.of(written.year, m, day.toInt()) }.getOrNull()?.let { if (it < written.minusDays(60)) it.plusYears(1) else it } ?: return
            val weight = WEIGHT.find(stake)?.groupValues?.get(1).orEmpty().replaceFirstChar { it.uppercase() }
            val title = fight.startsWith("Title fight") || " title" in stake
            fun rival(name: String) = Rival(Side("box-" + TeamDirectory.plain(name).replace(Regex("[^a-z]"), ""), name, name.substringAfter(' ', name), ""), "", false)
            val rivals = listOf(rival(one), rival(two))
            val id = "box-$date-${rivals[0].side.id}"
            out.putIfAbsent(id, BigGame(
                id, f.sport, "${rivals[0].side.short} v ${rivals[1].side.short}", f.series, if (title) "$weight title".trim() else weight, date.atTime(12, 0).atZone(EASTERN).toInstant().toEpochMilli(), false,
                MatchState.PRE, "", rivals, "", rest.substringBefore(" ("), rest.substringAfter(" (", "").substringBefore(')').replace(" and ", ", "), "https://www.espn.com/boxing/story/_/id/12508267/boxing-schedule", f.path, id, "",
            ))
        }
        val items = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL)
        items.findAll(html.substringAfter("Key dates", "").substringBefore("<h2")).forEach { li -> plain(li.groupValues[1]).let { add(it.substringBefore(" -- "), it.substringAfter(" -- ", "")) } }
        for (card in html.substringAfter("Full schedule", "").split("<h3>").drop(1)) {
            val head = plain(card.substringBefore("</h3>"))
            val fights = items.findAll(card.substringBefore("<h2")).map { plain(it.groupValues[1]) }.toList()
            if ("PPV" in head || "Netflix" in head) fights.firstOrNull()?.let { add(head, it) }
            fights.filter { it.startsWith("Title fight") && Regex("(?<!light |women's )heavyweight title").containsMatchIn(it) }.forEach { add(head, it) }
        }
        if (out.isEmpty()) error("no fights on the page")
        return out.values.filter { it.at > now - 2 * DAY }
    }

    /** ONE's calendar has had this date wrong since November, against its own event page. Used only while it still says so. */
    private val MOVED = mapOf("ONE Fight Night 51" to ("20270109T0200" to "2027-01-30T02:00:00Z"))

    /** The home of Muay Thai, from the calendar it publishes for subscribing: the monthly Fight Nights and the big arena shows, not the weekly cards. */
    private fun oneChampionship(f: Feed, now: Long): List<BigGame> {
        val text = MatchRepo.get("https://calendar.onefc.com/ONE-Championship-events.ics") { s -> s.bufferedReader().readText() }.replace(Regex("\r?\n[ \t]"), "")
        val events = text.split("BEGIN:VEVENT").drop(1)
        if (events.isEmpty()) error("the calendar is empty")
        return events.mapNotNull { e ->
            fun field(k: String) = Regex("^$k(?:;[^:\r\n]*)?:(.*)$", RegexOption.MULTILINE).find(e)?.groupValues?.get(1)?.trim().orEmpty().replace("\\,", ",").replace("\\;", ";")
            val name = field("SUMMARY")
            if (!Regex("^ONE( Fight Night \\d+|:? ?\\d{3}\\b|: ).*").matches(name) || field("STATUS") == "CANCELLED") return@mapNotNull null
            val start = field("DTSTART")
            val at = MOVED[name]?.takeIf { start.startsWith(it.first) }?.let { instant(it.second) }
                ?: runCatching { java.time.LocalDateTime.parse(start.take(13) + "00", DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
            val id = "one-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
            BigGame(id, f.sport, name, f.series, "Muay Thai and MMA", at, true, MatchState.PRE, "", emptyList(), "", field("LOCATION"), "", field("URL").takeIf { trusted(it) }.orEmpty(), f.path, id, "")
        }.filter { it.at > now - 2 * DAY && it.at < now + 200 * DAY }
    }

    /** The numbered events, by the fight they are named after, which is also the last on the card. */
    private fun fights(events: List<JSONObject>): List<Pick> = events.filter { Regex("^UFC \\d+").containsMatchIn(it.str("name")) }.map { e ->
        val named = e.str("name").substringAfter(':')
        val main = e.contests().lastOrNull { c -> c.optJSONArray("competitors").objects().all { a -> a.optJSONObject("athlete")?.str("displayName").orEmpty().let { it.isNotEmpty() && it.substringAfterLast(' ') in named } } } ?: e.contests().lastOrNull()
        pick(e, main, e.str("name").substringBefore(':'), main?.optJSONObject("type")?.str("abbreviation").orEmpty())
    }

    /** The first and the last race of the season, and the three that everyone knows. */
    private fun grandsPrix(events: List<JSONObject>): List<Pick> {
        val season = events.filter { stateOf(it.optJSONObject("status")) != MatchState.OFF }.sortedBy { it.str("date") }
        return season.mapIndexedNotNull { i, e ->
            val name = plainRace(e.str("name"))
            val detail = if (i == 0) "Season opener" else if (i == season.lastIndex && season.size > 10) "Season finale" else ""
            if (detail.isEmpty() && name.substringBefore(" Grand") !in setOf("Monaco", "British", "Italian")) null
            else pick(e, e.contests().firstOrNull { it.optJSONObject("type")?.str("abbreviation") == "Race" }, name, detail)
        }
    }

    private val PLACES = listOf(
        "Bahrain", "Saudi Arabian", "Australian", "Japanese", "Chinese", "Miami", "Emilia Romagna", "Monaco", "Canadian", "Portuguese", "British", "Austrian", "Belgian", "Hungarian", "Dutch",
        "Italian", "Spanish", "Barcelona", "Madrid", "Azerbaijan", "Turkish", "Singapore", "United States", "Mexico City", "S\u00E3o Paulo", "Las Vegas", "Qatar", "Abu Dhabi", "South African", "Korean", "Thai",
    )

    /** "Louis Vuitton Monaco Grand Prix" without its sponsor; the place is the last one named, as in "Qatar Airways Azerbaijan". */
    private fun plainRace(name: String): String = PLACES.maxOf { name.lastIndexOf(it) }.let { if (it > 0) name.substring(it) else name }

    private fun races(events: List<JSONObject>, name: String) = events.filter { it.str("name").contains(name) }.map { pick(it, it.contests().lastOrNull(), name) }

    /**
     * Grand Slam singles finals, semi-finals between two of the top four seeds, and the final of the ATP Finals. A slam's
     * finals are always on its last two days, so they are known long before anyone has qualified.
     */
    private fun tennis(events: List<JSONObject>): List<Pick> = events.flatMap { e ->
        val name = e.str("name")
        val slam = e.optString("major") == "true"
        if (!slam && !(name.contains("ATP Finals") && !name.startsWith("Next"))) return@flatMap emptyList()
        val lastDay = instant(e.str("endDate")).let { Instant.ofEpochMilli(it).atZone(EASTERN).toLocalDate() }
        listOf("mens-singles" to "men\u2019s", "womens-singles" to "women\u2019s").flatMap { (slug, whose) ->
            val contests = e.optJSONArray("groupings").objects().firstOrNull { it.optJSONObject("grouping")?.str("slug") == slug }?.contests().orEmpty()
            fun round(c: JSONObject) = c.optJSONObject("round")?.str("displayName").orEmpty()
            fun seeds(c: JSONObject) = c.optJSONArray("competitors").objects().map { it.optJSONObject("curatedRank")?.str("current")?.toIntOrNull() ?: 99 }
            val event = if (slam) name else "ATP Finals"
            val final = contests.firstOrNull { round(it) == "Final" }
            val id = "${e.str("id")}-$slug"
            listOfNotNull(
                if (final != null) pick(e, final, if (slam) "$event, $whose final" else "$event, final", id = "$id-final")
                else if (slam) Pick(e, null, "$event, $whose final", "", lastDay.minusDays(if (slug == "mens-singles") 0 else 1).atTime(12, 0).atZone(EASTERN).toInstant().toEpochMilli(), false, "$id-final") else null,
            ) + (if (!slam) emptyList() else contests.filter { round(it) == "Semifinal" && seeds(it).let { s -> s.size == 2 && s.max() <= 4 } }.map { pick(e, it, "$event, $whose semi-final", id = "$id-${it.str("id")}") })
        }
    }

    private val GOLF_MAJORS get() = Regex("^(Masters Tournament|PGA Championship|U\\.S\\. Open|The Open|Ryder Cup)$")

    /** Four majors and the Ryder Cup, by their last day. */
    private fun majors(events: List<JSONObject>): List<Pick> = events.filter { GOLF_MAJORS.matches(it.str("name")) }.map { e ->
        val name = when (e.str("name")) { "Masters Tournament" -> "The Masters"; "The Open" -> "The Open Championship"; "U.S. Open" -> "US Open golf"; else -> e.str("name") }
        val lastDay = Instant.ofEpochMilli(instant(e.str("endDate"))).atZone(EASTERN).toLocalDate()
        Pick(e, e.contests().firstOrNull(), name, if (name == "Ryder Cup") "Last day" else "Final round", lastDay.atTime(12, 0).atZone(EASTERN).toInstant().toEpochMilli(), false, e.str("id"))
    }

    private fun names(e: JSONObject) = e.contests().firstOrNull()?.optJSONArray("competitors").objects().map { it.optJSONObject("team")?.str("displayName").orEmpty() }

    private fun sixNations(events: List<JSONObject>) = events.filter { names(it).count { n -> n in setOf("England", "France", "Ireland") } == 2 }.map { pick(it, it.contests().first(), "Six Nations") }

    /** The feed does not name the rounds, but the schedule does: 36 pool matches, then sixteen teams playing on. */
    private fun rugbyWorldCup(events: List<JSONObject>): List<Pick> = events.sortedBy { it.str("date") }.mapIndexedNotNull { i, e ->
        val round = when (i) { in 44..47 -> "quarter-final"; 48, 49 -> "semi-final"; 51 -> "final"; else -> null }
        val giants = names(e).count { it in setOf("New Zealand", "South Africa", "France", "England", "Ireland", "Australia") } == 2
        if (round != null) pick(e, e.contests().firstOrNull(), "Rugby World Cup, $round") else if (giants && i != 50) pick(e, e.contests().firstOrNull(), "Rugby World Cup") else null
    }

    private fun cricket(events: List<JSONObject>): List<Pick> = events.mapNotNull { e ->
        val c = e.contests().firstOrNull() ?: return@mapNotNull null
        val round = c.str("description").ifEmpty { e.str("description") }.lowercase()
        val cup = if (e.optJSONObject("season")?.str("type") == "8604") "T20 World Cup" else "Cricket World Cup"
        when {
            Regex("^final").containsMatchIn(round) -> pick(e, c, "$cup, final")
            Regex("semi-?final").containsMatchIn(round) -> pick(e, c, "$cup, semi-final")
            names(e).containsAll(listOf("India", "Pakistan")) -> pick(e, c, cup)
            else -> null
        }
    }

    // --- Reading --------------------------------------------------------------------------------------------------

    private val NOISE = setOf(
        "links", "statistics", "leaders", "odds", "headlines", "highlights", "geoBroadcasts", "tickets", "situation", "playByPlayAthletes", "form", "records", "hitting", "featuredAthletes",
        "previousWinners", "calendar", "leadersFeed", "probables", "series", "uid", "guid", "weather", "class", "logos", "logoDark",
    )

    private fun events(url: String, f: Feed): List<JSONObject> = MatchRepo.get(url) { stream ->
        val out = ArrayList<JSONObject>()
        JsonReader(stream.bufferedReader()).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "events") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) out += event(r, f)
                r.endArray()
            }
            r.endObject()
        }
        out.filter { it.has("name") }
    }

    /** The name comes before the contents, so an event nobody asked for is never read. */
    private fun event(r: JsonReader, f: Feed): JSONObject = JSONObject().also { o ->
        // Only tennis needs the parts of a score, and a golfer's fill pages.
        val noise = if (f.sport == Sport.TENNIS) NOISE else NOISE + "linescores"
        r.beginObject()
        while (r.hasNext()) {
            val k = r.nextName()
            when {
                k == "links" -> o.put(k, MatchRepo.tree(r, emptySet()))
                k !in setOf("id", "date", "endDate", "name", "season", "status", "major", "venue", "circuit", "description", "competitions", "groupings", "timeValid") -> r.skipValue()
                (k == "competitions" || k == "groupings") && f.open?.containsMatchIn(o.optString("name")) == false -> r.skipValue()
                else -> o.put(k, MatchRepo.tree(r, noise))
            }
        }
        r.endObject()
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.contests() = optJSONArray("competitions").objects()
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)
    private fun instant(s: String): Long = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)

    private fun contest(e: JSONObject, id: String): JSONObject? = (e.contests() + e.optJSONArray("groupings").objects().flatMap { it.contests() }).firstOrNull { it.str("id") == id }

    private fun stateOf(status: JSONObject?): MatchState {
        val type = status?.optJSONObject("type") ?: return MatchState.PRE
        return when {
            listOf("POSTPONED", "CANCELED", "CANCELLED", "ABANDONED", "SUSPENDED", "FORFEIT").any { it in type.str("name") } -> MatchState.OFF
            type.str("state") == "in" -> MatchState.LIVE
            type.str("state") == "post" -> MatchState.POST
            else -> MatchState.PRE
        }
    }

    private fun fill(f: Feed, p: Pick, now: Long): BigGame {
        val e = p.event
        val c = p.contest
        val status = (c ?: e).optJSONObject("status") ?: e.optJSONObject("status")
        val whole = stateOf(e.optJSONObject("status"))
        val today = Instant.ofEpochMilli(now).atZone(EASTERN).toLocalDate() >= Instant.ofEpochMilli(p.at).atZone(EASTERN).toLocalDate()
        val state = when {
            // A tournament is "on" for four days, but only its last one is meant here.
            f.sport == Sport.GOLF -> if (whole == MatchState.LIVE && !today) MatchState.PRE else whole
            c == null -> if (whole == MatchState.OFF) whole else MatchState.PRE
            // A final is moved, never dropped, and the feed calls some that are weeks away postponed.
            f.sport == Sport.TENNIS && stateOf(status) == MatchState.OFF -> MatchState.PRE
            // The main fight starts whenever the ones before it are over. From the main card on, the evening counts as live.
            f.sport == Sport.FIGHTS && whole == MatchState.LIVE && now >= p.at && stateOf(status) == MatchState.PRE -> MatchState.LIVE
            else -> stateOf(status)
        }
        val short = status?.optJSONObject("type")?.str("shortDetail").orEmpty()
        val rivals = rivals(f, c, state)
        val field = if (rivals.isNotEmpty()) emptyList() else c?.optJSONArray("competitors").objects().sortedBy { it.str("order").toIntOrNull() ?: 999 }
        val first = field.firstOrNull()?.optJSONObject("athlete")?.str("displayName").orEmpty()
        val figure = if (f.sport == Sport.GOLF) field.firstOrNull()?.str("score").orEmpty().replace("-", "\u2212") else ""
        val summary = status?.str("summary").orEmpty() // "India won by 96 runs"
        val venue = (c?.optJSONObject("venue") ?: e.optJSONObject("circuit") ?: e.optJSONObject("venue"))?.let { v ->
            val city = v.optJSONObject("address")?.let { a -> a.str("city").ifEmpty { a.str("country") } }.orEmpty()
            v.str("fullName").let { if (it.isEmpty() || city.isEmpty() || it.contains(city)) it.ifEmpty { city } else "$it, $city" }
        }.orEmpty()
        return BigGame(
            p.id, f.sport, p.title, f.series, p.detail, p.at, p.timeKnown, state,
            clock = when (state) {
                MatchState.LIVE -> if (f.sport == Sport.FIGHTS && stateOf(status) == MatchState.PRE) "Main card" else short.ifEmpty { "Live" }
                MatchState.POST -> if (short.startsWith("Final") || short == "FT") short else "Final"
                else -> ""
            },
            rivals = rivals,
            result = when {
                summary.isNotEmpty() && (state == MatchState.LIVE || state == MatchState.POST) -> summary
                rivals.isNotEmpty() || first.isEmpty() -> ""
                state == MatchState.POST -> if (figure.isEmpty()) "$first won" else "$first won at $figure"
                state == MatchState.LIVE -> if (figure.isEmpty()) "$first leads" else "$first leads at $figure"
                else -> ""
            },
            venue = venue, tv = c?.let { x -> national(x).ifEmpty { x.optJSONArray("broadcasts").objects().flatMap(::channels) } }.orEmpty().distinct().take(3).joinToString(", "),
            link = e.optJSONArray("links").objects().map { it.str("href") }.firstOrNull { trusted(it) } ?: if (f.path == "basketball/nba") "https://www.espn.com/nba/game/_/gameId/${e.str("id")}" else "",
            feed = f.path, event = e.str("id"), contest = c?.str("id").orEmpty(),
        )
    }

    /** ESPN sends cricket to its Indian site. A tap must never open anything else than the sources themselves. */
    fun trusted(link: String) = link.startsWith("https://www.espn.com/") || link.startsWith("https://www.espn.in/") || link.startsWith("https://watch.onefc.com/")

    private fun rivals(f: Feed, c: JSONObject?, state: MatchState): List<Rival> {
        val two = c?.optJSONArray("competitors").objects()
        if (two.size != 2 || f.sport == Sport.GOLF || f.sport == Sport.RACING) return emptyList()
        val teams = two.all { it.has("team") }
        val ordered = if (teams) two.sortedBy { it.str("homeAway") != "home" } else two.sortedBy { it.str("order").toIntOrNull() ?: 9 }
        val all = ordered.map { o ->
            val t = o.optJSONObject("team")
            val a = o.optJSONObject("athlete")
            val full = (t ?: a)?.str("displayName").orEmpty()
            // A fighter or a player is known by the family name.
            val short = if (f.sport == Sport.CRICKET) full else t?.str("shortDisplayName")?.ifEmpty { full } ?: full.substringAfter(' ', full)
            val sets = if (f.sport == Sport.TENNIS) o.optJSONArray("linescores").objects().count { it.optString("winner") == "true" }.toString() else null
            val score = if (f.sport == Sport.FIGHTS || state == MatchState.PRE || state == MatchState.OFF) "" else sets ?: (o.optJSONObject("score")?.str("displayValue") ?: o.str("score")).substringBefore(" (")
            val key = "${f.path.substringAfter('/')}-${o.str("id")}" // team numbers start over in every league
            Rival(
                Side(key, full, short, t?.let { x -> x.str("logo").ifEmpty { x.optJSONArray("logos").objects().firstOrNull()?.str("href").orEmpty() } } ?: a?.optJSONObject("flag")?.str("href").orEmpty(), if (t == null) 0 else TeamColors.pick(t.str("color"), t.str("alternateColor"))),
                score, o.optString("winner") == "true",
            )
        }
        return if (all.any { it.side.name.isEmpty() || it.side.name in setOf("TBD", "TBC", "TBA", "To Be Determined") }) emptyList() else all
    }

    // --- Storage --------------------------------------------------------------------------------------------------

    private fun write(f: File, list: List<BigGame>) {
        val a = JSONArray()
        for (g in list) a.put(
            JSONObject().put("i", g.id).put("s", g.sport.name).put("t", g.title).put("n", g.series).put("d", g.detail).put("a", g.at).put("k", g.timeKnown).put("st", g.state.name).put("c", g.clock)
                .put("r", JSONArray().also { r -> g.rivals.forEach { x -> r.put(JSONArray().put(x.side.id).put(x.side.name).put(x.side.short).put(x.side.logo).put(x.side.tint).put(x.score).put(x.won)) } })
                .put("rs", g.result).put("v", g.venue).put("tv", g.tv).put("l", g.link).put("f", g.feed).put("e", g.event).put("ct", g.contest),
        )
        val tmp = File(f.path + ".tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(f)) error("could not store ${f.name}")
    }

    private fun read(f: File): List<BigGame> = runCatching {
        if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val r = o.getJSONArray("r")
            BigGame(
                o.getString("i"), Sport.valueOf(o.getString("s")), o.getString("t"), o.getString("n"), o.getString("d"), o.getLong("a"), o.getBoolean("k"), MatchState.valueOf(o.getString("st")), o.getString("c"),
                (0 until r.length()).map { k -> r.getJSONArray(k).let { x -> Rival(Side(x.getString(0), x.getString(1), x.getString(2), x.getString(3), x.getInt(4)), x.getString(5), x.getBoolean(6)) } },
                o.getString("rs"), o.getString("v"), o.getString("tv"), o.getString("l"), o.getString("f"), o.getString("e"), o.getString("ct"),
            )
        }
    }.onFailure { Log.w(TAG, "unreadable ${f.name}: $it") }.getOrDefault(emptyList())
}

/** Which big games the widget shows, and in what order. */
object BigPick {
    /** The one to put first: on now, or else the next. Then what has just ended, then the rest as it comes. */
    fun pick(all: List<BigGame>, now: Long, capacity: Int): List<BigGame> {
        val (on, rest) = all.filter { !it.over(now) }.partition { it.running(now) }
        val ended = all.filter { it.state == MatchState.POST && now - it.ended() < 30 * 3_600_000L }.sortedByDescending { it.at }.take(2)
        val lead = (on + rest).firstOrNull()
        return (listOfNotNull(lead) + on.filter { it !== lead } + ended + rest.filter { it !== lead }).take(capacity)
    }
}

/** Made-up opponents in real kinds of events, for the preview before anything is loaded and for pictures. */
object BigDemo {
    fun games(now: Long): List<BigGame> {
        val day = 86_400_000L
        val zone = ZoneId.systemDefault()
        val base = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        fun side(n: String, ink: Long) = Side("demo-$n", n, n, "", ink.toInt())
        fun g(i: Int, s: Sport, title: String, series: String, detail: String, days: Int, a: Rival? = null, b: Rival? = null, state: MatchState = MatchState.PRE, clock: String = "", result: String = "", known: Boolean = true) =
            BigGame("demo$i", s, title, series, detail, base + days * day, known, state, clock, listOfNotNull(a, b), result, "National Stadium", "", "", "", "", "")
        return listOf(
            g(1, Sport.HOCKEY, "Stanley Cup Final, Game 7", "NHL", "", 0, Rival(side("Northport", 0xFF3D7DE0), "3", false), Rival(side("Lakewood", 0xFFE4002B), "2", false), MatchState.LIVE, "8:42 - 3rd"),
            g(2, Sport.TENNIS, "Wimbledon, women\u2019s final", "Tennis", "", -1, Rival(side("Moreau", 0xFFF1F4F9), "2", true), Rival(side("Lindqvist", 0xFFF2B632), "1", false), MatchState.POST, "Final"),
            g(3, Sport.RACING, "British Grand Prix", "Formula 1", "", 3), g(4, Sport.FIGHTS, "UFC 340", "UFC", "Lightweight", 6, Rival(side("Okafor", 0xFFE4002B), "", false), Rival(side("Santana", 0xFF2FA36B), "", false)),
            g(5, Sport.GOLF, "The Open Championship", "Golf", "Final round", 13, known = false), g(6, Sport.RUGBY, "Rugby World Cup, final", "Rugby World Cup", "", 41), g(7, Sport.AMERICAN_FOOTBALL, "Super Bowl LXI", "NFL", "", 76),
        )
    }
}
