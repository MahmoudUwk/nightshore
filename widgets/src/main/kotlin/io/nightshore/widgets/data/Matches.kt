package io.nightshore.widgets.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import android.util.LruCache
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
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.min

enum class MatchState { PRE, LIVE, POST, OFF }

enum class CompKind { LEAGUE, CUP, SUPER_CUP, CONTINENTAL, NATIONS, FRIENDLY }

/**
 * Competitions as people choose them in the app. The [niche] ones matter a lot to some and not at all to others,
 * so VIP, which is on to begin with, hides them.
 */
enum class Group(val label: String, val niche: Boolean = false) {
    WORLD("World Cup"), NATIONS("Euro, Copa Am\u00E9rica & Nations League"), QUALIFIERS("World Cup & Euro qualifying"),
    CHAMPIONS("Champions League"), EUROPA("Europa & Conference League"), CLUB_WORLD("Club World Cup"),
    ENGLAND("Premier League & cups"), SPAIN("LaLiga & cups"), ITALY("Serie A & cups"), GERMANY("Bundesliga & cups"), FRANCE("Ligue 1 & cups"),
    FRIENDLIES("Friendlies between big teams"),
    AFCON("Africa Cup of Nations", niche = true), CAF("CAF club cups", niche = true),
    EGYPT("Egyptian League", niche = true), TURKEY("S\u00FCper Lig & cups", niche = true),
    SAUDI("Saudi Pro League", niche = true), MLS("MLS", niche = true),
}

/**
 * A competition worth showing. [slug] is ESPN's name for it, or "" for the few that only FIFA's feed carries, and
 * [lateFrom] the round from which every match counts as a big one (see [Match.round]); [NEVER] leaves that to who is playing.
 */
class Comp(val id: String, val slug: String, val name: String, val group: Group, val kind: CompKind, val lateFrom: Int = NEVER) {
    companion object {
        const val NEVER = 9

        /** One that is not in [Football.COMPS], met on a team's page. Its group means nothing, because it is never filtered. */
        fun other(id: String, slug: String, name: String, tournament: Boolean): Comp = Comp(
            id, slug, name, Group.FRIENDLIES, if ("friendly" in slug || "gamper" in slug) CompKind.FRIENDLY else if (tournament) CompKind.CUP else CompKind.LEAGUE,
        )
    }
}

/** [tint] is the team's own colour as the feed gives it, or 0; see [TeamColors] for one that is fit to draw. */
class Side(val id: String, val name: String, val short: String, val logo: String, val tint: Int = 0) {
    override fun toString() = "$id $name"
}

/** [home] says which team it counts for. [note] is " (pen)", " (og)" or empty. */
class Goal(val home: Boolean, val who: String, val minute: String, val note: String = "")

class Match(
    val id: String, val comp: Comp, val stage: String, val at: Long, val timeKnown: Boolean,
    val home: Side, val away: Side, val homeScore: Int, val awayScore: Int, val state: MatchState,
    /** "67'", "HT", "FT", "AET", "Pens", "Postponed"; empty before kick-off. */
    val clock: String,
    /** Shoot-out score, "4-3", or empty. */
    val pens: String, val venue: String, val goals: List<Goal>,
) {
    /** 1 = round of 16, 2 = quarter-final, 3 = semi-final, 4 = final, 0 = anything earlier. */
    val round: Int = stage.lowercase().let { s ->
        when {
            "quarter" in s -> 2
            "semi" in s -> 3
            "round of 16" in s -> 1
            Regex("\\bfinal\\b").containsMatchIn(s) -> 4
            else -> 0
        }
    }

    /** Started and, as far as anyone has said, not over. */
    fun running(now: Long): Boolean =
        state == MatchState.LIVE || (state == MatchState.PRE && timeKnown && now >= at && now - at < MAX_LENGTH)

    /** Should have a new score or a result by now, however long ago it was last looked at. */
    fun unsettled(now: Long): Boolean = timeKnown && now >= at - 10 * 60_000L && (state == MatchState.PRE || state == MatchState.LIVE)

    /** One line for each of a team's scorers: "J. Mateta 35', 59' (pen)". */
    fun scorers(home: Boolean): List<String> =
        goals.filter { it.home == home }.groupBy { it.who }.map { (who, g) -> "$who ${g.joinToString(", ") { it.minute + it.note }}".trim() }

    fun withGoals(goals: List<Goal>) = Match(id, comp, stage, at, timeKnown, home, away, homeScore, awayScore, state, clock, pens, venue, goals)

    fun over(now: Long): Boolean = state == MatchState.POST || state == MatchState.OFF || now - at >= MAX_LENGTH

    companion object {
        /** Ninety minutes, extra time, penalties and a delay. */
        const val MAX_LENGTH = 200 * 60_000L
    }
}

/** What counts as important. Team ids are ESPN's; clubs and national teams share one id space. */
object Football {
    const val ZAMALEK = "8392"
    const val PYRAMIDS = "20220"

    private val BIG_CLUBS = setOf(
        "359", "363", "364", "382", "360", "367",       // Arsenal, Chelsea, Liverpool, Man City, Man United, Tottenham
        "86", "83", "1068",                             // Real Madrid, Barcelona, Atlético
        "110", "103", "111", "114", "104",              // Inter, Milan, Juventus, Napoli, Roma
        "132", "124", "131",                            // Bayern, Dortmund, Leverkusen
        "160", "176",                                   // PSG, Marseille
        "8377", "7084", "8618",                         // Espérance, Sundowns, Raja
    )
    private val BIG_NATIONS = setOf(
        "202", "205", "478", "448", "164", "481", "482", // Argentina, Brazil, France, England, Spain, Germany, Portugal
        "449", "162", "459", "477", "212",              // Netherlands, Italy, Belgium, Croatia, Uruguay
        "2869", "654", "624", "657", "4789", "656",     // Morocco, Senegal, Algeria, Nigeria, Ivory Coast, Cameroon
    )
    private val DERBIES = setOf(
        setOf("364", "368"), setOf("361", "366"),       // Liverpool-Everton, Newcastle-Sunderland
        setOf("83", "88"), setOf("243", "244"),         // Barcelona-Espanyol, Sevilla-Betis
        setOf("104", "112"), setOf("111", "239"),       // Roma-Lazio, Juventus-Torino
        setOf("124", "133"),                            // Dortmund-Schalke
        setOf("432", "436"), setOf("432", "1895"), setOf("436", "1895"), // Galatasaray, Fenerbahçe, Beşiktaş
    )

    fun bigTie(a: String, b: String): Boolean =
        (a in BIG_CLUBS && b in BIG_CLUBS) || (a in BIG_NATIONS && b in BIG_NATIONS) || setOf(a, b) in DERBIES

    fun big(id: String) = id in BIG_CLUBS || id in BIG_NATIONS
    fun bigClub(id: String) = id in BIG_CLUBS

    const val EGYPT_LEAGUE = "2000000054"

    /** Every competition shown, in the order the full list groups them. */
    val COMPS: List<Comp> = listOf(
        Comp("606", "fifa.world", "World Cup", Group.WORLD, CompKind.NATIONS, 1),
        Comp("3908", "caf.nations", "Africa Cup of Nations", Group.AFCON, CompKind.NATIONS, 1),
        Comp("781", "uefa.euro", "Euro", Group.NATIONS, CompKind.NATIONS, 1),
        Comp("780", "conmebol.america", "Copa Am\u00E9rica", Group.NATIONS, CompKind.NATIONS, 2),
        Comp("775", "uefa.champions", "Champions League", Group.CHAMPIONS, CompKind.CONTINENTAL, 2),
        Comp("2391", "caf.champions", "CAF Champions League", Group.CAF, CompKind.CONTINENTAL, 2),
        Comp("18000", "caf.confed", "CAF Confederation Cup", Group.CAF, CompKind.CONTINENTAL, 3),
        Comp("22dnvpi8qeluhs1f7y9l07a2x", "", "CAF Super Cup", Group.CAF, CompKind.SUPER_CUP, 0),
        Comp(EGYPT_LEAGUE, "", "Egyptian League", Group.EGYPT, CompKind.LEAGUE),
        Comp("eouu80nhnzhj89311896c5j9x", "", "Egyptian Super Cup", Group.EGYPT, CompKind.SUPER_CUP),
        Comp("5501", "fifa.cwc", "Club World Cup", Group.CLUB_WORLD, CompKind.CONTINENTAL, 2),
        Comp("22902", "fifa.intercontinental_cup", "Intercontinental Cup", Group.CLUB_WORLD, CompKind.CONTINENTAL, 4),
        Comp("5462", "uefa.super_cup", "UEFA Super Cup", Group.CHAMPIONS, CompKind.SUPER_CUP, 0),
        Comp("2395", "uefa.nations", "Nations League", Group.NATIONS, CompKind.NATIONS, 3),
        Comp("700", "eng.1", "Premier League", Group.ENGLAND, CompKind.LEAGUE),
        Comp("740", "esp.1", "LaLiga", Group.SPAIN, CompKind.LEAGUE),
        Comp("730", "ita.1", "Serie A", Group.ITALY, CompKind.LEAGUE),
        Comp("720", "ger.1", "Bundesliga", Group.GERMANY, CompKind.LEAGUE),
        Comp("710", "fra.1", "Ligue 1", Group.FRANCE, CompKind.LEAGUE),
        Comp("3946", "tur.1", "S\u00FCper Lig", Group.TURKEY, CompKind.LEAGUE),
        Comp("21231", "ksa.1", "Saudi Pro League", Group.SAUDI, CompKind.LEAGUE),
        Comp("770", "usa.1", "MLS", Group.MLS, CompKind.LEAGUE),
        Comp("776", "uefa.europa", "Europa League", Group.EUROPA, CompKind.CONTINENTAL, 3),
        Comp("20296", "uefa.europa.conf", "Conference League", Group.EUROPA, CompKind.CONTINENTAL, 4),
        Comp("7af85xa75vozt2l4hzi6ryts7", "", "Turkish Cup", Group.TURKEY, CompKind.CUP, 4),
        Comp("76zmom26b12lbgotigwc9yijg", "", "Turkish Super Cup", Group.TURKEY, CompKind.SUPER_CUP),
        Comp("3918", "eng.fa", "FA Cup", Group.ENGLAND, CompKind.CUP, 4),
        Comp("3920", "eng.league_cup", "Carabao Cup", Group.ENGLAND, CompKind.CUP, 4),
        Comp("3951", "esp.copa_del_rey", "Copa del Rey", Group.SPAIN, CompKind.CUP, 4),
        Comp("3956", "ita.coppa_italia", "Coppa Italia", Group.ITALY, CompKind.CUP, 4),
        Comp("3954", "ger.dfb_pokal", "DFB-Pokal", Group.GERMANY, CompKind.CUP, 4),
        Comp("3952", "fra.coupe_de_france", "Coupe de France", Group.FRANCE, CompKind.CUP, 4),
        Comp("5329", "eng.charity", "Community Shield", Group.ENGLAND, CompKind.SUPER_CUP),
        Comp("8102", "esp.super_cup", "Supercopa", Group.SPAIN, CompKind.SUPER_CUP),
        Comp("8103", "ita.super_cup", "Supercoppa", Group.ITALY, CompKind.SUPER_CUP),
        Comp("8101", "ger.super_cup", "German Supercup", Group.GERMANY, CompKind.SUPER_CUP),
        Comp("8357", "fra.super_cup", "Troph\u00E9e des Champions", Group.FRANCE, CompKind.SUPER_CUP),
        Comp("790", "fifa.worldq.caf", "World Cup qualifying", Group.QUALIFIERS, CompKind.NATIONS),
        Comp("786", "fifa.worldq.uefa", "World Cup qualifying", Group.QUALIFIERS, CompKind.NATIONS),
        Comp("8315", "caf.nations_qual", "AFCON qualifying", Group.AFCON, CompKind.NATIONS),
        Comp("3947", "uefa.euroq", "Euro qualifying", Group.QUALIFIERS, CompKind.NATIONS),
        Comp("3922", "fifa.friendly", "International friendly", Group.FRIENDLIES, CompKind.FRIENDLY),
        Comp("19834", "club.friendly", "Club friendly", Group.FRIENDLIES, CompKind.FRIENDLY),
    )
    private val BY_ID = COMPS.associateBy { it.id }
    private val ORDER = COMPS.withIndex().associate { (i, c) -> c.id to i }

    fun comp(id: String): Comp? = BY_ID[id]
    fun order(c: Comp): Int = ORDER[c.id] ?: ORDER.size
}

/** A favourite team. [group] says where it plays, so its domestic cups are asked for too. */
class Fav(val id: String, val name: String, val short: String, val logo: String, val group: Group) {
    fun side() = Side(id, name, short, logo)
}

/**
 * What this person wants to see: favourite [teams], which are always included whatever the competition, and the
 * [groups] switched on. [vip] narrows it to the biggest games in the world, without favourites or niche competitions.
 */
class Taste(val teams: List<Fav>, val groups: Set<Group>, val vip: Boolean) {
    private val ids: Set<String> = if (vip) emptySet() else teams.map { it.id }.toSet()
    private val on: Set<Group> = if (vip) groups.filter { !it.niche }.toSet() else groups

    /** False when VIP would hide nothing, so there is no point in offering it. */
    val vipMatters: Boolean get() = teams.isNotEmpty() || groups.any { it.niche }

    fun favourite(m: Match): Boolean = m.home.id in ids || m.away.id in ids

    /** A match for the small widget: a favourite, a big name against another, a derby, or a late round. */
    fun best(m: Match): Boolean =
        favourite(m) || (m.comp.kind != CompKind.FRIENDLY && Football.bigTie(m.home.id, m.away.id)) || m.round >= m.comp.lateFrom

    /** National cups list dozens of minor ties and friendlies hundreds; only the ones with a known name are kept. */
    fun keep(m: Match): Boolean = when {
        favourite(m) -> true
        m.comp.group !in on -> false
        m.comp.kind == CompKind.FRIENDLY -> Football.bigTie(m.home.id, m.away.id)
        m.comp.kind == CompKind.CUP -> Football.big(m.home.id) || Football.big(m.away.id) || Football.bigTie(m.home.id, m.away.id) || m.round >= 3
        else -> true
    }

    /** Whether a competition can hold anything for this person, so the ones that cannot are never asked for. */
    fun wants(c: Comp): Boolean = c.group in groups || teams.any { it.group == c.group || (c.group == Group.CAF && it.group == Group.EGYPT) }

    /** Everything worth storing: VIP is a view on top, so switching it is instant and works offline. */
    fun unfiltered() = Taste(teams, groups, vip = false)

    companion object {
        fun load(ctx: Context): Taste {
            val sp = Prefs(ctx).sp
            val teams = runCatching {
                val a = JSONArray(sp.getString("fav_teams", "[]"))
                (0 until a.length()).map { i -> a.getJSONArray(i).let { Fav(it.getString(0), it.getString(1), it.getString(2), it.getString(3), Group.valueOf(it.getString(4))) } }
            }.getOrDefault(emptyList())
            val groups = sp.getStringSet("match_groups", null)?.mapNotNull { n -> Group.entries.firstOrNull { it.name == n } }?.toSet() ?: Group.entries.toSet()
            // On until the switch is touched or a favourite is picked: a favourite that VIP kept hidden would look lost.
            return Taste(teams, groups, sp.getBoolean("match_vip", teams.isEmpty()))
        }

        fun setVip(ctx: Context, on: Boolean) = Prefs(ctx).sp.edit().putBoolean("match_vip", on).apply()

        fun setTeams(ctx: Context, teams: List<Fav>) {
            val a = JSONArray()
            for (t in teams) a.put(JSONArray().put(t.id).put(t.name).put(t.short).put(t.logo).put(t.group.name))
            Prefs(ctx).sp.edit().putString("fav_teams", a.toString()).apply()
        }

        fun setGroups(ctx: Context, groups: Set<Group>) = Prefs(ctx).sp.edit().putStringSet("match_groups", groups.map { it.name }.toSet()).apply()
    }
}

/**
 * Fixtures and scores from two open feeds, fetched only while a Matches widget is placed or its sheet is open:
 * ESPN's public scoreboard, one request per day for every competition at once, and FIFA's match centre for the few
 * that ESPN does not carry (the Egyptian league and the Turkish cups). No key, no account, nothing about the user is sent.
 */
object MatchRepo {
    internal const val ESPN = "https://site.api.espn.com/apis/site/v2/sports/soccer"
    internal const val FIFA = "https://api.fifa.com/api/v3"
    private const val HOUR = 3_600_000L
    const val DAYS_AHEAD = 7L

    /** Beyond the week, the big cups are followed for this many days and favourite teams for this many matches. */
    private const val CUP_DAYS = 28L
    private const val TEAM_MATCHES = 6

    /** ESPN files matches under the US Eastern calendar day. */
    private val ESPN_ZONE: ZoneId = ZoneId.of("America/New_York")
    private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
    private val lock = Mutex()
    @Volatile private var cached: List<Match>? = null

    private fun dir(ctx: Context) = File(ctx.filesDir, "matches").apply { mkdirs() }
    private fun dayFile(ctx: Context, d: LocalDate) = File(dir(ctx), "${d.format(DAY)}.json")
    private fun fifaFile(ctx: Context) = File(dir(ctx), "fifa.json")
    private fun aheadFile(ctx: Context) = File(dir(ctx), "ahead.json")
    private fun espnDay(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ESPN_ZONE).toLocalDate()

    fun fetchedAt(ctx: Context): Long = Prefs(ctx).sp.getLong("matches_at", 0L)

    /** Everything stored that this person wants to see, in kick-off order. */
    fun load(ctx: Context, taste: Taste = Taste.load(ctx)): List<Match> = stored(ctx).filter { taste.keep(it) }

    private fun stored(ctx: Context): List<Match> {
        cached?.let { return it }
        val files = dir(ctx).listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        // Within the week the day's own file is the fresher one, so there the look ahead has no say.
        return files.flatMap { f -> if (f == aheadFile(ctx)) read(f).filter { !dayFile(ctx, espnDay(it.at)).exists() } else read(f) }.distinctBy { it.id }
            .distinctBy { Triple(it.home.short, it.away.short, it.at / (24 * HOUR)) }.sortedWith(compareBy({ it.at }, { Football.order(it.comp) }, { it.id }))
            .also { cached = it }
    }

    /** After a team or competition was added: what is stored was filtered without it, so every day is due again. */
    fun invalidate(ctx: Context) {
        dir(ctx).listFiles().orEmpty().forEach { it.setLastModified(0L) }
    }

    /**
     * Brings the window (yesterday to a week ahead) up to date. Days are refetched only when they can have changed:
     * today every couple of minutes while something is on and otherwise every 3 hours, later days twice a day.
     * Throws when nothing at all could be fetched.
     */
    suspend fun refresh(ctx: Context, force: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            val taste = Taste.load(ctx).unfiltered()
            val today = Instant.ofEpochMilli(now).atZone(ESPN_ZONE).toLocalDate()
            dir(ctx).listFiles().orEmpty().forEach { f ->
                val d = runCatching { LocalDate.parse(f.nameWithoutExtension, DAY) }.getOrNull()
                if (d != null && d < today.minusDays(1)) f.delete()
            }
            val due = (-1L..DAYS_AHEAD).map { today.plusDays(it) }.filter { stale(dayFile(ctx, it), it.compareTo(today), now, force) }
            val gate = Semaphore(3)
            val results = coroutineScope {
                due.map { d ->
                    async { gate.withPermit { runCatching { write(dayFile(ctx, d), espn("$ESPN/all/scoreboard?dates=${d.format(DAY)}&limit=500", taste)) } } }
                }.awaitAll()
            }
            val fifa = refreshFifa(ctx, taste, now, force)
            cached = null
            // Between two full copies of a day, only the competitions with something left to settle are asked again.
            val open = if (force) emptyList() else stored(ctx).filter { it.unsettled(now) && now - it.at < 30 * HOUR }
            val live = open.isNotEmpty() && live(ctx, open.filter { it.comp.slug.isEmpty() || espnDay(it.at) !in due }, taste, now)
            val failed = results.mapNotNull { it.exceptionOrNull() }
            failed.firstOrNull()?.let { Log.w(TAG, "ESPN: ${failed.size} of ${due.size} days failed: $it") }
            cached = null
            if (due.isNotEmpty() && failed.size == due.size && !fifa && !live) throw failed.first()
            if (due.isNotEmpty() || fifa) {
                Prefs(ctx).sp.edit().putLong("matches_at", now).apply()
                Log.i(TAG, "Matches ok: ${due.size} days, fifa=$fifa, ${load(ctx).size} shown")
            }
        }
    }

    /**
     * What lies beyond the week: the next matches of each favourite team, whatever the competition, and the European,
     * African and national cups. Asked for once a day. Returns whether anything new was stored.
     */
    suspend fun refreshAhead(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            val f = aheadFile(ctx)
            if (now - f.lastModified() in 0 until 20 * HOUR) return@withLock false
            val taste = Taste.load(ctx).unfiltered()
            val from = espnDay(now)
            val months = listOf(from.plusDays(DAYS_AHEAD + 1), from.plusDays(CUP_DAYS)).map { it.format(DateTimeFormatter.ofPattern("yyyyMM")) }.distinct()
            val cups = Football.COMPS.filter { it.slug.isNotEmpty() && (it.kind == CompKind.CONTINENTAL || it.kind == CompKind.NATIONS) && taste.wants(it) }
            val gate = Semaphore(4)
            val results = coroutineScope {
                val teams = taste.teams.filter { t -> t.id.all { it.isDigit() } }.map { t ->
                    async { gate.withPermit { runCatching { espn("$ESPN/all/teams/${t.id}/schedule?fixture=true", taste).sortedBy { it.at }.filter { it.at > now }.take(TEAM_MATCHES) } } }
                }
                val rest = cups.flatMap { c -> months.map { c to it } }.map { (c, month) ->
                    async { gate.withPermit { runCatching { espn("$ESPN/${c.slug}/scoreboard?dates=$month&limit=200", taste).filter { it.at > now && it.at < now + CUP_DAYS * 24 * HOUR } } } }
                }
                (teams + rest).awaitAll()
            }
            val failed = results.mapNotNull { it.exceptionOrNull() }
            failed.firstOrNull()?.let { Log.w(TAG, "ESPN: ${failed.size} of ${results.size} looks ahead failed: $it") }
            if (results.isNotEmpty() && failed.size == results.size) return@withLock false
            // Whatever could not be asked for this time keeps its last copy.
            val old = if (failed.isEmpty()) emptyList() else read(f).filter { it.at > now }
            write(f, (results.mapNotNull { it.getOrNull() }.flatten() + old).distinctBy { it.id })
            cached = null
            Log.i(TAG, "Matches ahead ok: ${results.size} asked, ${read(f).size} stored")
            true
        }
    }

    private fun stale(f: File, day: Int, now: Long, force: Boolean): Boolean {
        if (!f.exists()) return true
        val age = now - f.lastModified()
        if (age < 0) return true
        return when {
            // What is still open on these days is followed match by match; see [refresh].
            day < 0 -> force && age > 10 * 60_000L && read(f).any { it.unsettled(now) }
            day == 0 && force && read(f).any { it.unsettled(now) } -> age > 15_000L
            day == 0 -> age > if (force) 60_000L else 3 * HOUR
            else -> age > if (force) HOUR else 12 * HOUR
        }
    }

    /** The minute-by-minute path: only the competitions that [running] matches belong to, a few KB each. */
    suspend fun refreshLive(ctx: Context, running: List<Match>) = withContext(Dispatchers.IO) {
        lock.withLock { live(ctx, running, Taste.load(ctx).unfiltered(), System.currentTimeMillis()) }
        Unit
    }

    /** Needs [lock]. True when at least one competition answered. */
    private fun live(ctx: Context, running: List<Match>, taste: Taste, now: Long): Boolean {
        var any = false
        for ((day, matches) in running.filter { it.comp.slug.isNotEmpty() }.groupBy { Instant.ofEpochMilli(it.at).atZone(ESPN_ZONE).toLocalDate() }) {
            for (slug in matches.map { it.comp.slug }.distinct()) {
                runCatching {
                    val fresh = espn("$ESPN/$slug/scoreboard?dates=${day.format(DAY)}&limit=200", taste).associateBy { it.id }
                    val f = dayFile(ctx, day)
                    val age = f.lastModified()
                    write(f, read(f).map { fresh[it.id] ?: it })
                    f.setLastModified(age) // the other competitions in this file are as old as they were
                    any = true
                }.onFailure { Log.w(TAG, "live scores failed for $slug: $it") }
            }
        }
        running.map { it.comp }.filter { it.slug.isEmpty() }.distinct().takeIf { it.isNotEmpty() }?.let { comps ->
            val f = fifaFile(ctx)
            val age = f.lastModified()
            if (fetchFifa(ctx, taste, comps, now - 12 * HOUR, now + 12 * HOUR, now)) { any = true; f.setLastModified(age) }
        }
        cached = null
        if (any) Prefs(ctx).sp.edit().putLong("matches_at", now).apply()
        return any
    }

    // --- ESPN -----------------------------------------------------------------------------------------------------

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "nightshore-widgets")
    }

    internal fun <T> get(url: String, body: (java.io.InputStream) -> T): T {
        val c = open(url)
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode} from ${c.url.host}")
            return c.inputStream.use(body)
        } finally {
            c.disconnect()
        }
    }

    /** A busy Saturday is ~850 KB of JSON for ~40 matches of interest, so it is streamed and skipped, never held. */
    private fun espn(url: String, taste: Taste): List<Match> = get(url) { stream ->
        val out = ArrayList<Match>()
        JsonReader(stream.bufferedReader()).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "events") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) event(r)?.takeIf { taste.keep(it) }?.let { out += it }
                r.endArray()
            }
            r.endObject()
        }
        out
    }

    private fun event(r: JsonReader): Match? {
        var comp: Comp? = null
        var stage = ""
        var skip = false
        var body: JSONObject? = null
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                // "s:600~l:700~e:401878737": l is the competition.
                "uid" -> {
                    comp = Regex("~l:(\\d+)").find(r.nextString())?.let { Football.comp(it.groupValues[1]) }
                    skip = comp == null
                }
                // A team's own schedule names the competition here instead.
                "league" -> (tree(r) as? JSONObject)?.let { l -> if (comp == null) comp = Football.comp(l.optString("id")) }
                "seasonType" -> stage = (tree(r) as? JSONObject)?.optString("name").orEmpty()
                "competitions" -> if (skip) r.skipValue() else body = (tree(r) as? JSONArray)?.optJSONObject(0)
                else -> r.skipValue()
            }
        }
        r.endObject()
        return comp?.let { c -> body?.let { runCatching { match(c, it, stage) }.getOrNull() } }
    }

    /** A match out of a team's own schedule, whatever the competition. */
    internal fun scheduled(e: JSONObject): Match? = runCatching {
        val l = e.getJSONObject("league")
        val comp = Football.comp(l.getString("id")) ?: Comp.other(l.getString("id"), l.getString("slug"), l.getString("name"), l.optString("isTournament") == "true")
        match(comp, e.getJSONArray("competitions").getJSONObject(0), e.optJSONObject("seasonType")?.optString("name").orEmpty())
    }.onFailure { Log.w(TAG, "skipped a scheduled match: $it") }.getOrNull()

    private val NOISE = setOf(
        "links", "statistics", "leaders", "odds", "headlines", "highlights", "geoBroadcasts", "broadcasts",
        "records", "tickets", "format", "situation", "playByPlayAthletes", "form",
    )

    internal fun tree(r: JsonReader, noise: Set<String> = NOISE): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { o ->
            r.beginObject()
            while (r.hasNext()) { val k = r.nextName(); if (k in noise) r.skipValue() else o.put(k, tree(r, noise)) }
            r.endObject()
        }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { a ->
            r.beginArray()
            while (r.hasNext()) a.put(tree(r, noise))
            r.endArray()
        }
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> { r.nextNull(); null }
        else -> r.nextString()
    }

    /** [round] is what the match belongs to, for the feeds that don't say so in the match itself. */
    private fun match(comp: Comp, c: JSONObject, round: String = ""): Match {
        val sides = c.getJSONArray("competitors").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val h = sides.first { it.optString("homeAway") == "home" }
        val a = sides.first { it.optString("homeAway") == "away" }
        val status = c.getJSONObject("status")
        val type = status.getJSONObject("type")
        val name = type.optString("name")
        val state = when {
            listOf("POSTPONED", "CANCELED", "ABANDONED", "SUSPENDED", "FORFEIT").any { it in name } -> MatchState.OFF
            type.optString("state") == "in" -> MatchState.LIVE
            type.optString("state") == "post" -> MatchState.POST
            else -> MatchState.PRE
        }
        val clock = when (state) {
            MatchState.PRE -> ""
            MatchState.OFF -> type.optString("description")
            MatchState.POST -> if ("PEN" in name) "Pens" else type.optString("shortDetail", "FT")
            MatchState.LIVE -> if ("HALFTIME" in name) "HT" else status.optString("displayClock").ifEmpty { type.optString("shortDetail") }
        }
        // A plain figure in the scoreboard, an object in a team's schedule.
        fun score(o: JSONObject) = (o.optJSONObject("score")?.optString("displayValue") ?: o.optString("score")).toIntOrNull() ?: 0
        fun shootout(o: JSONObject) = (o.optJSONObject("score")?.optString("shootoutScore") ?: o.optString("shootoutScore")).substringBefore('.')
        val hp = shootout(h)
        val ap = shootout(a)
        val goals = ArrayList<Goal>()
        c.optJSONArray("details")?.let { d ->
            for (i in 0 until d.length()) {
                val g = d.getJSONObject(i)
                if (!g.optBoolean("scoringPlay") || g.optBoolean("shootout")) continue
                val who = g.optJSONArray("athletesInvolved")?.optJSONObject(0)?.optString("shortName").orEmpty()
                val extra = if (g.optBoolean("ownGoal")) " (og)" else if (g.optBoolean("penaltyKick")) " (pen)" else ""
                val minute = MatchDetails.minute(g.optJSONObject("clock")?.optString("displayValue").orEmpty())
                goals += Goal(g.optJSONObject("team")?.optString("id") == h.optString("id"), who, minute, extra)
            }
        }
        // "FIFA World Cup, Quarterfinals", "CAF Champions League, 2026-27 CAF Champions League - Group B", or just the name.
        val note = c.optString("altGameNote")
        val head = note.substringBefore(", ")
        val stage = note.substringAfter(", ", "").substringAfterLast(" - ").takeIf { it != head }.orEmpty()
            .ifEmpty { if (comp.kind == CompKind.LEAGUE || comp.kind == CompKind.FRIENDLY) "" else round }
        return Match(
            id = c.getString("id"), comp = comp, stage = stage, at = instant(c.getString("date")), timeKnown = c.optBoolean("timeValid", true),
            home = side(h), away = side(a), homeScore = score(h), awayScore = score(a),
            state = state, clock = clock, pens = if (hp.isNotEmpty() && ap.isNotEmpty()) "$hp-$ap" else "",
            venue = c.optJSONObject("venue")?.optString("fullName").orEmpty(), goals = goals,
        )
    }

    private fun side(c: JSONObject): Side {
        val t = c.getJSONObject("team")
        val name = t.optString("displayName")
        return Side(t.optString("id").ifEmpty { c.optString("id") }, name, SHORT[name] ?: t.optString("shortDisplayName").ifEmpty { name },
            t.optString("logo").ifEmpty { t.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty() },
            tint = TeamColors.pick(t.optString("color"), t.optString("alternateColor")))
    }

    /** ESPN writes "2026-12-26T12:30Z", without seconds. */
    private fun instant(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    // --- FIFA -----------------------------------------------------------------------------------------------------

    /** The same club must have one id in both feeds, or a favourite would only be recognised in one of them. */
    internal val FIFA_IDS = mapOf(
        "343" to Football.ZAMALEK, "1897032" to "10207", "2000018979" to Football.PYRAMIDS, "400097917" to "132883", // ... Al Ahly, Pyramids, ZED
        "1882934" to "997", "31018" to "432", "33163" to "436", "44163" to "1895", // Trabzonspor, Galatasaray, Fenerbah\u00E7e, Be\u015Fikta\u015F
    )

    /** Plainer names than the feeds', and FIFA's outdated ones for two Egyptian clubs. */
    internal val SHORT = mapOf(
        "Internazionale" to "Inter", "Tala'ea El Gaish" to "El Gaish", "Ceramica Cleopatra FC" to "Ceramica", "FC Masr" to "ZED",
        "Future SC" to "Modern Sport", "Al Ahly FC" to "Al Ahly", "Arab Contractors" to "Al Mokawloon",
        "Abu Qair Semad" to "Abou Qir", "Ghazl Al-Mehalla" to "El Mahalla", "Asyut Petrol" to "Asyut", "El Gouna FC" to "El Gouna",
    )

    internal fun teams(slug: String, g: Group): List<Fav> =
        get("$ESPN/$slug/teams?limit=200") { s -> TeamDirectory.parse(JSONObject(s.bufferedReader().readText()), g) { SHORT[it] } }

    /** FIFA has no team list for a league, but a month of fixtures names every club in it. */
    internal fun egyptianTeams(): List<Fav> {
        val day = Instant.now().epochSecond / 86_400 * 86_400
        return get("$FIFA/calendar/matches?idCompetition=${Football.EGYPT_LEAGUE}&from=${Instant.ofEpochSecond(day - 30 * 86_400)}&to=${Instant.ofEpochSecond(day + 30 * 86_400)}&language=en&count=200") { s ->
            val a = JSONObject(s.bufferedReader().readText()).getJSONArray("Results")
            val league = Football.comp(Football.EGYPT_LEAGUE)!!
            (0 until a.length()).mapNotNull { fifa(league, a.getJSONObject(it)) }.flatMap { listOf(it.home, it.away) }.distinctBy { it.id }
                .map { Fav(it.id, it.name, it.short, it.logo, Group.EGYPT) }
        }
    }

    private fun refreshFifa(ctx: Context, taste: Taste, now: Long, force: Boolean): Boolean {
        val comps = Football.COMPS.filter { it.slug.isEmpty() && taste.wants(it) }
        if (comps.isEmpty()) return false
        val f = fifaFile(ctx)
        val age = now - f.lastModified()
        val on = read(f).any { it.unsettled(now) }
        val limit = when {
            !f.exists() || age < 0 -> 0L
            on && force -> 15_000L
            else -> if (force) 60_000L else 6 * HOUR
        }
        if (age in 0 until limit) return false
        return fetchFifa(ctx, taste, comps, now - 36 * HOUR, now + CUP_DAYS * 24 * HOUR, now)
    }

    /** Refetches [comps] between two moments and merges them into the stored matches. A failed one keeps its old copy. */
    private fun fetchFifa(ctx: Context, taste: Taste, comps: List<Comp>, begin: Long, end: Long, now: Long): Boolean {
        val f = fifaFile(ctx)
        // Whole UTC days: the feed answers a bare "null" to anything finer than an hour.
        val from = begin - begin.mod(24 * HOUR)
        val to = end - end.mod(24 * HOUR) + 24 * HOUR
        val fresh = HashMap<String, List<Match>>()
        for (c in comps) runCatching {
            get("$FIFA/calendar/matches?idCompetition=${c.id}&from=${Instant.ofEpochSecond(from / 1000)}&to=${Instant.ofEpochSecond(to / 1000)}&language=en&count=200") { s ->
                val a = JSONObject(s.bufferedReader().readText()).getJSONArray("Results")
                fresh[c.id] = (0 until a.length()).mapNotNull { fifa(c, a.getJSONObject(it)) }.filter { taste.keep(it) }
            }
        }.onFailure { Log.w(TAG, "FIFA fetch failed for ${c.name}: $it") }
        if (fresh.isEmpty()) return false
        // Inside the refetched span the new answer is the whole truth, so a rearranged match leaves its old slot.
        val (replaced, old) = read(f).filter { it.at > now - 48 * HOUR }.partition { it.comp.id in fresh && it.at in from until to }
        write(f, (old + withScorers(fresh.values.flatten(), replaced, now)).distinctBy { it.id })
        return true
    }

    /** The fixture list has no scorers. They are looked up when the score has changed, for the latest matches only. */
    private fun withScorers(matches: List<Match>, before: List<Match>, now: Long): List<Match> {
        val known = before.associateBy { it.id }
        val missing = matches.filter { it.homeScore + it.awayScore > 0 && now - it.at < 30 * HOUR && (it.state == MatchState.LIVE || it.state == MatchState.POST) }
            .filter { m -> known[m.id]?.let { it.goals.count { g -> g.home } == m.homeScore && it.goals.count { g -> !g.home } == m.awayScore } != true }
            .sortedByDescending { it.at }.take(6).map { it.id }.toSet()
        return matches.map { m ->
            val old = known[m.id]?.goals.orEmpty()
            val goals = if (m.id !in missing) old else runCatching { MatchDetails.fifaGoals(m.id) }.onFailure { Log.w(TAG, "scorers failed: $it") }.getOrDefault(old)
            if (goals.isEmpty()) m else m.withGoals(goals)
        }
    }

    internal fun fifa(comp: Comp, m: JSONObject): Match? = runCatching {
        fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)
        fun JSONObject.label(k: String) = optJSONArray(k)?.optJSONObject(0)?.str("Description").orEmpty()
        fun side(k: String): Side? = m.optJSONObject(k)?.let { t ->
            val id = t.str("IdTeam")
            val name = t.label("TeamName").ifEmpty { return null }
            Side(FIFA_IDS[id] ?: "f$id", name, SHORT[name] ?: name, t.str("PictureUrl").replace("{format}-{size}", "sq-4"))
        }
        val home = side("Home") ?: return null // an undecided cup tie
        val away = side("Away") ?: return null
        val minute = m.str("MatchTime")
        val state = when (m.optInt("MatchStatus", 1)) {
            0 -> MatchState.POST
            3 -> MatchState.LIVE
            4, 7, 8 -> MatchState.OFF
            else -> MatchState.PRE
        }
        val hp = m.str("HomeTeamPenaltyScore").toIntOrNull() ?: 0
        val ap = m.str("AwayTeamPenaltyScore").toIntOrNull() ?: 0
        val date = m.getString("Date")
        val day = m.str("MatchDay").toIntOrNull()
        Match(
            id = "f" + m.getString("IdMatch"), comp = comp,
            stage = if (comp.kind == CompKind.LEAGUE) day?.let { "Round $it" }.orEmpty() else m.label("StageName"),
            at = Instant.parse(date).toEpochMilli(), timeKnown = !date.endsWith("T00:00:00Z"), home = home, away = away,
            homeScore = m.optInt("HomeTeamScore", 0), awayScore = m.optInt("AwayTeamScore", 0), state = state,
            clock = when (state) {
                MatchState.PRE -> ""
                MatchState.OFF -> "Postponed"
                MatchState.POST -> if (hp + ap > 0) "Pens" else "FT"
                MatchState.LIVE -> if (m.optInt("Period") == 4) "HT" else minute.ifEmpty { "Live" }
            },
            pens = if (hp + ap > 0) "$hp-$ap" else "", venue = m.optJSONObject("Stadium")?.label("Name").orEmpty(), goals = emptyList(),
        )
    }.onFailure { Log.w(TAG, "skipped a FIFA match: $it") }.getOrNull()

    // --- Storage --------------------------------------------------------------------------------------------------

    internal fun encode(list: List<Match>): JSONArray {
        val arr = JSONArray()
        fun Side.json() = JSONArray().put(id).put(name).put(short).put(logo).put(tint)
        for (m in list) arr.put(
            JSONObject().put("i", m.id).put("c", m.comp.id).put("g", m.stage).put("t", m.at).put("k", m.timeKnown)
                .put("h", m.home.json()).put("a", m.away.json()).put("hs", m.homeScore).put("as", m.awayScore)
                .put("s", m.state.name).put("m", m.clock).put("p", m.pens).put("v", m.venue)
                .put("e", JSONArray().also { g -> m.goals.forEach { g.put(JSONArray().put(it.home).put(it.who).put(it.minute).put(it.note)) } }),
        )
        return arr
    }

    private fun write(f: File, list: List<Match>) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(encode(list).toString())
        if (!tmp.renameTo(f)) error("could not store ${f.name}")
    }

    private fun read(f: File): List<Match> =
        runCatching { if (f.exists()) decode(JSONArray(f.readText())) else emptyList() }.onFailure { Log.w(TAG, "unreadable ${f.name}: $it") }.getOrDefault(emptyList())

    internal fun decode(arr: JSONArray, others: Map<String, Comp> = emptyMap()): List<Match> {
        fun JSONArray.side() = Side(getString(0), getString(1), getString(2), getString(3), optInt(4))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val comp = o.getString("c").let { Football.comp(it) ?: others[it] } ?: return@mapNotNull null
            val e = o.getJSONArray("e")
            Match(
                o.getString("i"), comp, o.getString("g"), o.getLong("t"), o.getBoolean("k"), o.getJSONArray("h").side(), o.getJSONArray("a").side(),
                o.getInt("hs"), o.getInt("as"), MatchState.valueOf(o.getString("s")), o.getString("m"), o.getString("p"), o.getString("v"),
                (0 until e.length()).map { k -> e.getJSONArray(k).let { Goal(it.getBoolean(0), it.getString(1), it.optString(2), it.optString(3)) } },
            )
        }
    }
}

/** Which matches a widget shows: today's and only today's, in kick-off order. */
object MatchPick {
    /** Rows from here up are "expanded": the rest of today joins the big games. */
    const val COMPACT = 3

    private fun bigNames(m: Match) = -listOf(m.home, m.away).count { Football.big(it.id) }

    /** What matters most gets one of the [capacity] rows; the rows themselves follow the clock. */
    fun pick(all: List<Match>, taste: Taste, now: Long, zone: ZoneId, capacity: Int): List<Match> {
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val today = day(now)
        // A match that started late last night stays until it is over.
        val current = all.filter { it.running(now) || (it.state != MatchState.OFF && day(it.at) == today) }
        fun urgency(m: Match) = if (m.running(now)) 0 else if (!m.over(now)) 1 else 2
        val (best, rest) = current.partition { taste.best(it) }
        val first = best.sortedWith(compareBy<Match>({ urgency(it) }, { !taste.favourite(it) }, { Football.order(it.comp) }, { it.at }))
        val then = rest.sortedWith(compareBy<Match>({ urgency(it) }, { bigNames(it) }, { Football.order(it.comp) }, { it.at }))
        val wanted = when {
            capacity > COMPACT -> first + then
            // A small widget keeps to the big games and big clubs, and shows others only if there would be nothing else.
            else -> (first + then.filter { bigNames(it) < 0 }).ifEmpty { then }
        }
        return wanted.take(capacity).sortedWith(compareBy({ it.at }, { Football.order(it.comp) }))
    }

    /** What to look forward to on a day without matches. */
    fun next(all: List<Match>, taste: Taste, now: Long): Match? {
        val coming = all.filter { it.state == MatchState.PRE && it.at > now }
        return (coming.filter { taste.favourite(it) }.ifEmpty { coming.filter { bigNames(it) < 0 } }.ifEmpty { coming }).minByOrNull { it.at }
    }
}

/** Team badges, downloaded once at ~96 px and kept on disk. A team without one is drawn as a lettered disc. */
object Badges {
    private val memory = LruCache<String, Bitmap>(120)
    private const val SOCCER = "/i/teamlogos/soccer/500/"
    private const val FIFA = "https://api.fifa.com/api/v3/picture/"

    /** ESPN has no badge for these two, which also meet in its CAF fixtures; FIFA does. */
    private val FROM_FIFA = mapOf(Football.ZAMALEK to "343", Football.PYRAMIDS to "2000018979")

    private fun file(ctx: Context, id: String) = File(File(ctx.filesDir, "badges").apply { mkdirs() }, "$id.png")

    fun get(ctx: Context, side: Side): Bitmap? {
        memory.get(side.id)?.let { return it }
        val f = file(ctx, side.id)
        if (f.length() == 0L) return null
        return BitmapFactory.decodeFile(f.path)?.also { memory.put(side.id, it) }
    }

    /** Where to look, in order; empty when neither feed has a picture. */
    private fun urls(side: Side): List<String> = when {
        side.id in FROM_FIFA -> listOf("${FIFA}teams-sq-4/${FROM_FIFA[side.id]}")
        side.logo.startsWith(FIFA) -> listOf(side.logo)
        side.logo.startsWith("https://a.espncdn.com/i/teamlogos/") -> {
            val path = side.logo.removePrefix("https://a.espncdn.com")
            // The "dark" set recolours crests that would vanish on a dark card, such as Juventus, but not every club has one.
            listOf(path.replace(SOCCER, "/i/teamlogos/soccer/500-dark/"), path).distinct().map { "https://a.espncdn.com/combiner/i?w=96&h=96&img=$it" }
        }
        else -> emptyList()
    }

    /** Fetches whichever of [sides] are missing. A miss is remembered for a week so it is not asked for again. */
    suspend fun ensure(ctx: Context, sides: Collection<Side>): Boolean = withContext(Dispatchers.IO) {
        val wanted = sides.distinctBy { it.id }.filter { s ->
            val f = file(ctx, s.id)
            f.length() == 0L && urls(s).isNotEmpty() && (!f.exists() || System.currentTimeMillis() - f.lastModified() > 7 * 86_400_000L)
        }
        if (wanted.isEmpty()) return@withContext false
        val gate = Semaphore(4)
        coroutineScope { wanted.map { s -> async { gate.withPermit { download(ctx, s) } } }.awaitAll() }.any { it }
    }

    private fun download(ctx: Context, side: Side): Boolean {
        val f = file(ctx, side.id)
        for (url in urls(side)) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", "nightshore-widgets")
                if (c.responseCode != 200) continue
                val bytes = c.inputStream.use { it.readBytes() }
                if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) continue
                val tmp = File("${f.path}.${System.nanoTime()}")
                tmp.writeBytes(bytes)
                return tmp.renameTo(f)
            } catch (e: Exception) {
                Log.w(TAG, "badge fetch failed: $e")
                return false // offline or a timeout: ask again next time
            } finally {
                c.disconnect()
            }
        }
        f.writeBytes(ByteArray(0))
        return false
    }
}

/** A colour for each team that reads on a dark card: the feed's when it has one, otherwise the main colour of the badge. */
object TeamColors {
    private const val NEUTRAL = 0xFFC3CCDA.toInt()
    private val fromBadge = LruCache<String, Int>(120)

    /** The kit colour, or the second one when the first is black; 0 when the feed has neither. */
    fun pick(first: String, second: String): Int {
        val colors = listOf(first, second).mapNotNull { h -> h.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xFF000000.toInt()) }
        if (colors.isEmpty()) return 0
        return colors.firstOrNull { brightest(it) > 0x46 } ?: NEUTRAL
    }

    /** The colours of both teams, told apart: when they are too alike, the away team is shown in white. */
    fun pair(ctx: Context, home: Side, away: Side): Pair<Int, Int> {
        val h = of(ctx, home)
        val a = of(ctx, away)
        fun apart(x: Int, y: Int) = listOf(16, 8, 0).sumOf { s -> kotlin.math.abs((x shr s and 255) - (y shr s and 255)) } > 130
        return h to listOf(a, 0xFFF1F4F9.toInt(), 0xFF8FA3BF.toInt()).first { apart(h, it) || it == 0xFF8FA3BF.toInt() }
    }

    fun of(ctx: Context, side: Side): Int {
        if (side.tint != 0) return readable(side.tint)
        fromBadge.get(side.id)?.let { return it }
        val badge = Badges.get(ctx, side) ?: return NEUTRAL
        return readable(dominant(badge)).also { fromBadge.put(side.id, it) }
    }

    private fun brightest(c: Int) = max(c shr 16 and 255, max(c shr 8 and 255, c and 255))

    /** Navy and claret are lifted until they show against the card; the hue stays. */
    private fun readable(c: Int): Int {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(c, hsl)
        hsl[2] = hsl[2].coerceIn(0.50f, 0.90f)
        hsl[1] = min(hsl[1], 0.74f)
        return androidx.core.graphics.ColorUtils.HSLToColor(hsl)
    }

    /** The hue that covers most of the badge, weighted by how vivid it is. A badge with no real colour is neutral. */
    private fun dominant(badge: Bitmap): Int {
        val n = 28
        val small = Bitmap.createScaledBitmap(badge, n, n, true)
        val px = IntArray(n * n)
        small.getPixels(px, 0, n, 0, 0, n, n)
        val weight = FloatArray(18)
        val rgb = Array(18) { FloatArray(3) }
        var solid = 0
        val hsv = FloatArray(3)
        for (c in px) {
            if (c ushr 24 < 200) continue
            solid++
            android.graphics.Color.colorToHSV(c, hsv)
            if (hsv[1] < 0.35f || hsv[2] < 0.25f) continue
            val bin = (hsv[0] / 20f).toInt().coerceIn(0, 17)
            val v = hsv[1] * hsv[2]
            weight[bin] += v
            rgb[bin][0] += (c shr 16 and 255) * v; rgb[bin][1] += (c shr 8 and 255) * v; rgb[bin][2] += (c and 255) * v
        }
        val best = weight.indices.maxByOrNull { weight[it] } ?: return NEUTRAL
        if (solid == 0 || weight[best] < solid * 0.05f) return NEUTRAL
        return android.graphics.Color.rgb((rgb[best][0] / weight[best]).toInt(), (rgb[best][1] / weight[best]).toInt(), (rgb[best][2] / weight[best]).toInt())
    }
}

/** Made-up fixtures for the in-app preview before anything is loaded, and for screenshots. No real badges. */
object MatchDemo {
    private val KITS = listOf(0xFFE4002B, 0xFF3D7DE0, 0xFFF2B632, 0xFF2FA36B, 0xFF99C5EA, 0xFFD95F30, 0xFFF4F6FA, 0xFF8B5CD6, 0xFF35B6B4, 0xFFC23B6B).map { it.toInt() }
    private var next = 0
    private fun side(n: String) = Side("demo-$n", n, n, "", KITS[next++ % KITS.size])

    fun matches(now: Long): List<Match> {
        next = 0
        val h = 3_600_000L
        // All of them today, whatever the time is.
        val zone = ZoneId.systemDefault()
        val begin = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        fun m(i: Int, comp: String, stage: String, hours: Int, a: String, b: String, s: MatchState, x: Int = 0, y: Int = 0, clock: String = "", goals: List<Goal> = emptyList()) =
            Match("demo$i", Football.comp(comp)!!, stage, (now + hours * h).coerceIn(begin, begin + 24 * h - 60_000L), true, side(a), side(b), x, y, s, clock, "", "National Stadium", goals)
        return listOf(
            m(1, "775", "Final", -1, "Northside", "Riverton", MatchState.LIVE, 2, 1, "67'",
                listOf(Goal(true, "L. Hart", "18'"), Goal(false, "T. Quill", "41'"), Goal(true, "L. Hart", "59'", " (pen)"))),
            m(2, "776", "Semifinals", -4, "Harbour", "Old Town", MatchState.POST, 3, 1, "FT",
                listOf(Goal(true, "P. Wade", "12'"), Goal(true, "K. Lowe", "38'"), Goal(false, "B. Finn", "50'"), Goal(true, "P. Wade", "77'"))),
            m(3, "606", "Quarterfinals", 1, "Eastland", "Westmark", MatchState.PRE),
            m(4, "775", "Quarterfinals", 2, "Lakeside", "Union City", MatchState.PRE),
            m(5, "606", "Semifinals", 3, "Norvania", "Sudland", MatchState.PRE),
        )
    }

    /** A season for one of the teams above: third of a league of eight, and still in a cup. */
    fun team(id: String, now: Long): TeamSheet {
        next = 0
        val names = listOf("Northside", "Riverton", "Harbour", "Old Town", "Eastland", "Westmark", "Lakeside", "Union City")
        val me = names.firstOrNull { "demo-$it" == id } ?: id.removePrefix("demo-")
        val others = names.filter { it != me }
        val sides = (listOf(me) + others).associateWith { side(it) }
        val day = 86_400_000L
        val base = now - now.mod(day) + 19 * 3_600_000L
        fun m(i: Int, comp: String, stage: String, days: Long, home: String, away: String, x: Int = -1, y: Int = 0) = Match(
            "demo-$me-$i", Football.comp(comp)!!, stage, base + days * day, true, sides.getValue(home), sides.getValue(away), x.coerceAtLeast(0), y,
            if (x < 0) MatchState.PRE else MatchState.POST, if (x < 0) "" else "FT", "", "National Stadium", emptyList(),
        )
        val matches = listOf(
            m(1, "700", "", -3, me, others[2], 2, 0), m(2, "775", "League Phase", -7, others[1], me, 1, 1), m(3, "700", "", -11, others[4], me, 0, 3), m(4, "3920", "Quarterfinals", -15, me, others[5], 2, 1),
            m(5, "700", "", -19, me, others[0], 1, 2), m(6, "3918", "Third Round", -30, others[3], me, 2, 1), m(7, "700", "", 2, others[3], me), m(8, "3920", "Semifinals", 6, me, others[1]), m(9, "775", "League Phase", 13, me, others[6]),
        )
        fun table(name: String, place: Int, played: Int, zones: List<Pair<String, Int>>): Table {
            val order = others.toMutableList().apply { add(place - 1, me) }
            return Table(name, order.mapIndexed { i, n ->
                val won = played - 3 - i * played / 9
                val lost = 1 + i * played / 11
                TableRow(sides.getValue(n), i + 1, played, won, played - won - lost, lost, 3 * (4 - i) - i, won * 3 + played - won - lost, zones.getOrNull(i)?.first.orEmpty(), zones.getOrNull(i)?.second ?: 0)
            })
        }
        val none = "" to 0
        val top = "Champions League" to 0xFF81D6AC.toInt()
        val through = "Qualifies for round of 16" to 0xFF81D6AC.toInt()
        return TeamRepo.build(
            matches, mapOf("700" to table("", 3, 17, listOf(top, top, top, top, none, none, none, "Relegation" to 0xFFFF7F84.toInt())), "775" to table("League Phase", 2, 6, listOf(through, through, through))),
            mapOf("demo-$me-8" to "1st Leg"), "demo-$me", now,
        )
    }

    fun stories(now: Long): List<Story> {
        next = 0
        fun s(minutes: Int, team: String, title: String) = Story(title, "", "", now - minutes * 60_000L, true, listOf(side(team)), emptyList())
        return listOf(
            s(35, "Northside", "Hart signs a new contract at Northside until 2030"), s(130, "Lakeside", "Lakeside captain back in training a month early, in time for the quarter-final"),
            s(290, "Harbour", "Harbour reach their first European final in 41 years"),
        )
    }

    /** The first match in full. */
    fun detail(): MatchDetail {
        fun p(n: Int, name: String, goals: Int = 0, card: EventKind? = null, on: String = "", off: String = "") = Player("$n", name, goals, 0, card, on, off)
        val home = Lineup("4-2-3-1", "A. Rowe", listOf(
            listOf(p(1, "J. Vale")), listOf(p(3, "D. Marsh"), p(5, "K. Stone"), p(4, "O. Reed", card = EventKind.YELLOW), p(2, "F. Lane")),
            listOf(p(8, "R. Holt"), p(6, "M. Frost")), listOf(p(11, "S. Beck", off = "62'"), p(10, "N. Ashe"), p(7, "E. Cole")), listOf(p(9, "L. Hart", goals = 2)),
        ), listOf(p(17, "C. Penn", on = "62'"), p(12, "B. Moss"), p(14, "H. Dale"), p(19, "W. Finch"), p(21, "I. Croft")))
        val away = Lineup("4-3-3", "P. Lund", listOf(
            listOf(p(1, "G. Wolfe")), listOf(p(3, "V. Snow"), p(6, "Z. Kerr"), p(5, "Y. Brook"), p(2, "U. Nash", card = EventKind.YELLOW)),
            listOf(p(8, "Q. Shaw"), p(4, "X. Bright"), p(10, "A. Thorne", off = "55'")), listOf(p(11, "J. Pike"), p(9, "T. Quill", goals = 1), p(7, "D. Swift")),
        ), listOf(p(20, "R. Lake", on = "55'"), p(13, "M. Hale"), p(15, "S. Ford"), p(18, "E. Wren"), p(22, "K. Birch")))
        return MatchDetail(
            listOf(
                MatchEvent(EventKind.GOAL, true, 1, "18'", "L. Hart", "N. Ashe"), MatchEvent(EventKind.YELLOW, false, 1, "27'", "U. Nash"),
                MatchEvent(EventKind.GOAL, false, 1, "41'", "T. Quill", "J. Pike"), MatchEvent(EventKind.YELLOW, true, 2, "52'", "O. Reed"),
                MatchEvent(EventKind.SUB, false, 2, "55'", "R. Lake", "A. Thorne"), MatchEvent(EventKind.PENALTY, true, 2, "59'", "L. Hart"),
                MatchEvent(EventKind.SUB, true, 2, "62'", "C. Penn", "S. Beck"),
            ),
            home, away,
            listOf(
                Stat("Possession", 54f, 46f, percent = true), Stat("Shots", 13f, 9f), Stat("Shots on target", 6f, 3f), Stat("Corners", 5f, 4f), Stat("Passes", 412f, 351f),
                Stat("Pass accuracy", 87f, 82f, percent = true), Stat("Saves", 2f, 4f), Stat("Fouls", 7f, 10f), Stat("Offsides", 1f, 3f), Stat("Yellow cards", 1f, 1f),
            ),
            referee = "C. Whitlock",
        )
    }
}
