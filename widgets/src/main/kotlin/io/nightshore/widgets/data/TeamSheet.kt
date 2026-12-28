package io.nightshore.widgets.data

import android.content.Context
import android.util.JsonReader
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant

/** One team's line in a table. [zone] is what the place leads to, such as "Champions League", and [ink] the feed's colour for it, or 0. */
class TableRow(
    val side: Side, val rank: Int, val played: Int, val won: Int, val drawn: Int, val lost: Int, val diff: Int, val points: Int,
    val zone: String, val ink: Int,
)

/** A league table, or the one group of it that a team is in: then [name] is "Group B" or "League Phase". */
class Table(val name: String, val rows: List<TableRow>) {
    fun row(id: String): TableRow? = rows.firstOrNull { it.side.id == id }
}

/** One competition a team has played in or will. [note] is how the last tie ended, in the feed's words, or which leg comes next. */
class Campaign(val comp: Comp, val table: Table?, val last: Match?, val next: Match?, val note: String) {
    /** Something is still to come, or was on until recently: a cup that is waiting for its draw. */
    fun open(now: Long): Boolean = next != null || (table != null && last != null && now - last.at < TeamRepo.RECENT)
}

/** Everything about one team's season. [results] come latest first and [fixtures] soonest first; both include friendlies. */
class TeamSheet(val campaigns: List<Campaign>, val results: List<Match>, val fixtures: List<Match>) {
    /** The table that says most about the team: its league's, or else the first there is. */
    val main: Campaign? = campaigns.firstOrNull { it.table != null && it.comp.kind == CompKind.LEAGUE } ?: campaigns.firstOrNull { it.table != null }
}

/** Asked for one team at a time, when its page is opened, from the same feeds as the matches. */
object TeamRepo {
    private const val DAY = 86_400_000L

    /** Without a coming match, a competition counts as current for this long. */
    const val RECENT = 75 * DAY

    /** National teams' schedules go back a year or more; a season does not. */
    private const val SEASON = 240 * DAY
    private const val TABLES = "https://site.api.espn.com/apis/v2/sports/soccer"

    private val memory = LruCache<String, TeamSheet>(16)
    private val seen = LruCache<String, Match>(600)

    /** A match that was shown on a team's page, so that it can be opened from there. */
    fun match(id: String): Match? = seen.get(id)

    private fun dir(ctx: Context) = File(ctx.cacheDir, "teams").apply { mkdirs() }
    private fun file(ctx: Context, id: String) = File(dir(ctx), "$id.json")

    fun stored(ctx: Context, id: String): TeamSheet? {
        if (id.startsWith("demo")) return MatchDemo.team(id, System.currentTimeMillis()).also(::remember)
        memory.get(id)?.let { return it }
        return runCatching { read(id, JSONObject(file(ctx, id).readText())) }
            .onFailure { if (it !is FileNotFoundException) Log.w(TAG, "unreadable team: $it") }.getOrNull()?.also { memory.put(id, it) }
    }

    fun due(ctx: Context, id: String, now: Long): Boolean {
        if (id.startsWith("demo")) return false
        val age = now - file(ctx, id).lastModified()
        // A result moves the tables, so during and just after a match they are asked for more often.
        val moving = memory.get(id)?.let { s -> (s.results + s.fixtures).any { now - it.at in 0 until 4 * 3_600_000L } } == true
        return age < 0 || age > if (moving) 2 * 60_000L else 30 * 60_000L
    }

    private fun remember(s: TeamSheet) = (s.results + s.fixtures).forEach { seen.put(it.id, it) }

    /** Throws when neither feed answered. A table that could not be had is left out. */
    suspend fun fetch(ctx: Context, team: Side): TeamSheet = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val espn = team.id.isNotEmpty() && team.id.all { it.isDigit() }
        val fifaId = if (team.id.startsWith("f")) team.id.drop(1) else MatchRepo.FIFA_IDS.entries.firstOrNull { it.value == team.id }?.key
        val doc = coroutineScope {
            val schedules = if (!espn) emptyList() else listOf("", "fixture=true").map { q -> async { runCatching { schedule(team.id, q) } } }
            val fifa = fifaId?.let { async { runCatching { fifaMatches(it, now) } } }
            val answers = schedules.awaitAll()
            val other = fifa?.await()
            val failures = (answers + listOfNotNull(other)).mapNotNull { it.exceptionOrNull() }
            failures.firstOrNull()?.let { Log.w(TAG, "team schedule failed: $it") }
            if (failures.size == answers.size + (if (other == null) 0 else 1)) throw failures.firstOrNull() ?: IllegalStateException("no feed has this team")

            val events = answers.flatMap { it.getOrDefault(emptyList()) }
            val notes = JSONObject()
            for (e in events) note(e).takeIf { it.isNotEmpty() }?.let { notes.put(e.optString("id"), it) }
            // ESPN has the continental cups of the clubs that both feeds know, so of those FIFA's copy is only a repeat.
            val fromFifa = other?.getOrNull().orEmpty().filter { !espn || Football.comp(it.optString("IdCompetition")) != null }
                .groupBy { it.optString("IdCompetition") }.values.flatMap { m -> m.maxByOrNull { it.optString("Date") }!!.optString("IdSeason").let { s -> m.filter { it.optString("IdSeason") == s } } }
            val matches = (events.mapNotNull { MatchRepo.scheduled(it) } + fromFifa.mapNotNull { MatchRepo.fifa(fifaComp(it), it) }).distinctBy { it.id }

            val current = matches.groupBy { it.comp.id }.values.filter { m -> m.any { it.at > now - RECENT } }.map { it.first().comp }
            val tables = current.filter { it.kind != CompKind.FRIENDLY && it.kind != CompKind.SUPER_CUP && (it.kind != CompKind.CUP || Football.comp(it.id) == null || it.slug.isEmpty()) }.map { c ->
                async {
                    c.id to runCatching {
                        if (c.slug.isNotEmpty()) espnTable(c, team.id)
                        else fifaTable(fromFifa.filter { it.optString("IdCompetition") == c.id }, team.id, now)
                    }.onFailure { Log.w(TAG, "table failed for ${c.name}: $it") }.getOrNull()
                }
            }.awaitAll()
            JSONObject().put("m", MatchRepo.encode(matches)).put("n", notes)
                .put("c", JSONArray().also { a -> matches.map { it.comp }.distinctBy { it.id }.forEach { a.put(JSONArray().put(it.id).put(it.slug).put(it.name).put(it.kind.name)) } })
                .put("t", JSONObject().also { o -> tables.forEach { (id, t) -> if (t != null) o.put(id, encode(t)) } })
        }
        val sheet = read(team.id, doc)
        val f = file(ctx, team.id)
        val tmp = File("${f.path}.${System.nanoTime()}")
        tmp.writeText(doc.toString())
        tmp.renameTo(f)
        dir(ctx).listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(40).forEach { it.delete() }
        memory.put(team.id, sheet)
        Log.i(TAG, "Team ok: ${sheet.campaigns.size} competitions, ${sheet.campaigns.count { it.table != null }} tables, ${sheet.results.size} results, ${sheet.fixtures.size} to come")
        sheet
    }

    private fun read(id: String, d: JSONObject): TeamSheet {
        val comps = d.getJSONArray("c").let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
            .associate { it.getString(0) to Comp(it.getString(0), it.getString(1), it.getString(2), Group.FRIENDLIES, CompKind.valueOf(it.getString(3))) }
        val t = d.getJSONObject("t")
        val n = d.getJSONObject("n")
        return build(MatchRepo.decode(d.getJSONArray("m"), comps), t.keys().asSequence().associateWith { decode(t.getJSONArray(it)) },
            n.keys().asSequence().associateWith { n.getString(it) }, id, System.currentTimeMillis()).also(::remember)
    }

    internal fun build(matches: List<Match>, tables: Map<String, Table>, notes: Map<String, String>, id: String, now: Long): TeamSheet {
        val results = matches.filter { (it.state == MatchState.POST || it.state == MatchState.LIVE) && it.at > now - SEASON }.sortedByDescending { it.at }
        val fixtures = matches.filter { it.state == MatchState.PRE && it.at > now - Match.MAX_LENGTH }.sortedBy { it.at }
        val campaigns = (results + fixtures).filter { it.comp.kind != CompKind.FRIENDLY }.groupBy { it.comp.id }.map { (c, m) ->
            val last = m.firstOrNull { it.state != MatchState.PRE }
            val next = m.firstOrNull { it.state == MatchState.PRE }
            Campaign(m.first().comp, tables[c]?.takeIf { it.row(id) != null }, last, next, (next ?: last)?.let { notes[it.id] }.orEmpty())
        }
        val rank = listOf(CompKind.LEAGUE, CompKind.CONTINENTAL, CompKind.NATIONS, CompKind.CUP, CompKind.SUPER_CUP)
        return TeamSheet(
            campaigns.sortedWith(compareBy({ !it.open(now) }, { it.table == null }, { if (it.open(now)) rank.indexOf(it.comp.kind) else 0 }, { if (it.open(now)) 0L else -(it.last?.at ?: 0L) }, { Football.order(it.comp) })),
            results, fixtures,
        )
    }

    // --- ESPN -----------------------------------------------------------------------------------------------------

    private val SCHEDULE_NOISE = setOf("links", "broadcasts", "tickets", "records", "leaders", "address", "form", "source")

    private fun schedule(id: String, query: String): List<JSONObject> {
        fun ask(q: String) = MatchRepo.get("${MatchRepo.ESPN}/all/teams/$id/schedule" + (if (q.isEmpty()) "" else "?$q")) { s -> JsonReader(s.bufferedReader()).use { MatchRepo.tree(it, SCHEDULE_NOISE) } as JSONObject }
        val d = ask(query)
        val events = d.optJSONArray("events").objects()
        if (events.isNotEmpty() || query.isNotEmpty()) return events
        // Now and then the current season comes back empty unless it is named.
        val year = d.optJSONObject("season")?.optString("year").orEmpty()
        return if (year.isEmpty()) events else ask("season=$year").optJSONArray("events").objects()
    }

    /** "1st Leg", or "2nd Leg - Zamalek win 2-0 on aggregate". */
    private fun note(e: JSONObject): String = e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("notes").objects().firstOrNull { it.optString("type") == "event" }?.optString("headline").orEmpty()

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** Null for a cup without groups, or when the team is in none of them. */
    private fun espnTable(c: Comp, team: String): Table? {
        val d = MatchRepo.get("$TABLES/${c.slug}/standings") { s -> JsonReader(s.bufferedReader()).use { MatchRepo.tree(it, setOf("links", "seasons")) } as JSONObject }
        val groups = d.optJSONArray("children").objects()
        fun entries(g: JSONObject) = g.optJSONObject("standings")?.optJSONArray("entries").objects()
        val mine = groups.firstOrNull { g -> entries(g).any { it.optJSONObject("team")?.optString("id") == team } } ?: return null
        val name = mine.optString("name").substringAfterLast(" - ")
        val rows = entries(mine).map { e ->
            val t = e.getJSONObject("team")
            val stats = e.optJSONArray("stats").objects().associate { it.optString("name") to it.optString("value") }
            fun n(k: String) = stats[k]?.toFloatOrNull()?.toInt() ?: 0
            val note = e.optJSONObject("note")
            val full = t.optString("displayName")
            TableRow(
                Side(t.getString("id"), full, MatchRepo.SHORT[full] ?: t.optString("shortDisplayName").ifEmpty { full }, t.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()),
                n("rank"), n("gamesPlayed"), n("wins"), n("ties"), n("losses"), n("pointDifferential"), n("points"),
                note?.optString("description").orEmpty(), note?.optString("color").orEmpty().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xFF000000.toInt()) ?: 0,
            )
        }
        // The groups come in no particular order.
        return Table(if (groups.size > 1 || "Phase" in name) name else "", rows.sortedBy { it.rank })
    }

    // --- FIFA -----------------------------------------------------------------------------------------------------

    private fun fifaMatches(id: String, now: Long): List<JSONObject> {
        val day = now - now.mod(DAY)
        return MatchRepo.get("${MatchRepo.FIFA}/calendar/matches?idTeam=$id&from=${Instant.ofEpochMilli(day - SEASON)}&to=${Instant.ofEpochMilli(day + SEASON)}&language=en&count=200") { s ->
            // A team it has nothing for gets a bare "null".
            s.bufferedReader().readText().takeIf { it.startsWith("{") }?.let { JSONObject(it) }?.optJSONArray("Results").objects()
        }
    }

    private fun fifaComp(m: JSONObject): Comp = m.getString("IdCompetition").let { id ->
        Football.comp(id) ?: Comp.other(id, "", m.optJSONArray("CompetitionName")?.optJSONObject(0)?.optString("Description").orEmpty(), tournament = false)
    }

    /** What the FIFA feed says a place leads to, in the colours that ESPN has for the same. */
    private val ZONES = listOf("champion" to 0xFF81D6AC.toInt(), "relegat" to 0xFFFF7F84.toInt())

    private fun fifaTable(matches: List<JSONObject>, team: String, now: Long): Table? {
        // The stage being played: the next match's says so before a new one has begun, but its table would still be empty.
        val m = matches.filter { Instant.parse(it.getString("Date")).toEpochMilli() < now }.maxByOrNull { it.getString("Date") } ?: return null
        val group = if (m.isNull("IdGroup")) "" else m.optString("IdGroup")
        val rows = MatchRepo.get("${MatchRepo.FIFA}/calendar/${m.getString("IdCompetition")}/${m.getString("IdSeason")}/${m.getString("IdStage")}/standing?language=en&count=200") { s ->
            s.bufferedReader().readText().takeIf { it.startsWith("{") }?.let { JSONObject(it) }?.optJSONArray("Results").objects()
        }.filter { group.isEmpty() || it.optString("IdGroup") == group }.map { r ->
            val t = r.getJSONObject("Team")
            val name = t.optJSONArray("Name")?.optJSONObject(0)?.optString("Description").orEmpty()
            val zone = if (r.isNull("QualificationStatus")) "" else r.optString("QualificationStatus")
            val id = r.getString("IdTeam")
            TableRow(
                Side(MatchRepo.FIFA_IDS[id] ?: "f$id", name, MatchRepo.SHORT[name] ?: name, t.optString("PictureUrl").replace("{format}-{size}", "sq-4")),
                r.optInt("Position"), r.optInt("Played"), r.optInt("Won"), r.optInt("Drawn"), r.optInt("Lost"), r.optInt("GoalsDiference"), r.optInt("Points"),
                zone, ZONES.firstOrNull { it.first in zone.lowercase() }?.second ?: 0,
            )
        }
        if (rows.none { it.side.id == team }) return null
        return Table(m.optJSONArray("GroupName")?.optJSONObject(0)?.optString("Description").orEmpty(), rows.sortedBy { it.rank })
    }

    // --- Storage --------------------------------------------------------------------------------------------------

    private fun encode(t: Table) = JSONArray().put(t.name).also { a ->
        for (r in t.rows) a.put(JSONArray().put(r.side.id).put(r.side.name).put(r.side.short).put(r.side.logo).put(r.rank).put(r.played).put(r.won).put(r.drawn).put(r.lost).put(r.diff).put(r.points).put(r.zone).put(r.ink))
    }

    private fun decode(a: JSONArray) = Table(a.getString(0), (1 until a.length()).map { i ->
        a.getJSONArray(i).let { r ->
            TableRow(Side(r.getString(0), r.getString(1), r.getString(2), r.getString(3)), r.getInt(4), r.getInt(5), r.getInt(6), r.getInt(7), r.getInt(8), r.getInt(9), r.getInt(10), r.getString(11), r.getInt(12))
        }
    })
}
