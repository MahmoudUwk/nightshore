package io.nightshore.widgets.data

import android.content.Context
import android.util.JsonReader
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime

enum class EventKind(val goal: Boolean = false, val card: Boolean = false) {
    GOAL(goal = true), PENALTY(goal = true), OWN_GOAL(goal = true), MISSED, YELLOW(card = true), SECOND_YELLOW(card = true), RED(card = true), SUB
}

/**
 * Something that happened. [home] says which team it counts for, so an own goal belongs to the side it was a gift to.
 * [other] is who set up a goal, or who went off for [who]. [half] is 1 or 2, then 3 and 4 in extra time.
 */
class MatchEvent(val kind: EventKind, val home: Boolean, val half: Int, val minute: String, val who: String, val other: String = "")

/** [on] and [off] are the minutes of a substitution, or empty. */
class Player(val number: String, val name: String, val goals: Int, val ownGoals: Int, val card: EventKind?, val on: String, val off: String)

/** [rows] go from the goalkeeper forward, each from the team's own left to its right. */
class Lineup(val formation: String, val coach: String, val rows: List<List<Player>>, val bench: List<Player>)

class Stat(val label: String, val home: Float, val away: Float, val percent: Boolean = false)

/** One of a team's last matches; [result] is W, D or L and [score] has its own goals first. */
class FormGame(val result: Char, val opponent: String, val score: String, val away: Boolean, val at: Long)

class Meeting(val at: Long, val home: String, val away: String, val score: String)

class Kick(val who: String, val scored: Boolean)

/** Everything about one match beyond its score. Whatever a feed does not have is empty. */
class MatchDetail(
    val events: List<MatchEvent>, val home: Lineup?, val away: Lineup?, val stats: List<Stat>,
    val homeKicks: List<Kick> = emptyList(), val awayKicks: List<Kick> = emptyList(),
    val homeForm: List<FormGame> = emptyList(), val awayForm: List<FormGame> = emptyList(),
    val meetings: List<Meeting> = emptyList(), val referee: String = "",
)

/** Asked for one match at a time, when it is opened, from the same feed its score came from. */
object MatchDetails {
    private val memory = LruCache<String, MatchDetail>(12)

    private fun dir(ctx: Context) = File(ctx.cacheDir, "matches").apply { mkdirs() }
    private fun file(ctx: Context, m: Match) = File(dir(ctx), "${m.id}.json")
    private fun fromFifa(m: Match) = m.comp.slug.isEmpty()

    /** The last copy, if there is one. */
    fun stored(ctx: Context, m: Match): MatchDetail? {
        if (m.id.startsWith("demo")) return MatchDemo.detail()
        memory.get(m.id)?.let { return it }
        val f = file(ctx, m)
        return if (!f.exists()) null else runCatching { parse(m, JSONObject(f.readText())) }.getOrNull()?.also { memory.put(m.id, it) }
    }

    /** Whether the stored copy can be out of date by now. */
    fun due(ctx: Context, m: Match, now: Long): Boolean {
        if (m.id.startsWith("demo")) return false
        val at = file(ctx, m).lastModified()
        val age = now - at
        return when {
            at == 0L || age < 0 -> true
            m.running(now) -> age > 45_000L
            m.state == MatchState.PRE -> age > if (m.at - now < 2 * 3_600_000L) 3 * 60_000L else 3_600_000L
            // Late corrections are made within the hour; after that a result stays as it is.
            else -> at < m.at + 4 * 3_600_000L && age > 5 * 60_000L
        }
    }

    suspend fun fetch(ctx: Context, m: Match): MatchDetail = withContext(Dispatchers.IO) {
        val json = MatchRepo.get(if (fromFifa(m)) "${MatchRepo.FIFA}/live/football/${m.id.drop(1)}?language=en" else "${MatchRepo.ESPN}/${m.comp.slug}/summary?event=${m.id}") { s ->
            if (fromFifa(m)) JSONObject(s.bufferedReader().readText()) else JsonReader(s.bufferedReader()).use { trimmed(it) }
        }
        val detail = parse(m, json)
        val f = file(ctx, m)
        val tmp = File("${f.path}.${System.nanoTime()}")
        tmp.writeText(json.toString())
        tmp.renameTo(f)
        dir(ctx).listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(40).forEach { it.delete() }
        memory.put(m.id, detail)
        detail
    }

    private fun parse(m: Match, json: JSONObject) = if (fromFifa(m)) fifa(json) else espn(json)

    // --- ESPN -----------------------------------------------------------------------------------------------------

    private val PARTS = setOf("boxscore", "rosters", "keyEvents", "shootout", "lastFiveGames", "seasonseries", "gameInfo")
    private val NOISE = setOf(
        "links", "logos", "logo", "jerseyImages", "headshot", "media", "players", "plays", "stats", "source", "uniform", "form", "venue",
        "subbedInFor", "subbedOutFor", "wallclock", "statusType", "groups",
    )

    /** A summary is ~450 KB, mostly commentary, odds, news and links. What is used is about a tenth of it. */
    private fun trimmed(r: JsonReader) = JSONObject().also { o ->
        r.beginObject()
        while (r.hasNext()) { val k = r.nextName(); if (k in PARTS) o.put(k, MatchRepo.tree(r, NOISE)) else r.skipValue() }
        r.endObject()
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)

    /** "90'+3'" as "90+3'". */
    fun minute(s: String) = if (s.isEmpty()) "" else s.replace("'", "") + "'"

    private val PLACES = mapOf(
        "G" to 0, "LB" to 1, "RB" to 1, "CD" to 1, "LWB" to 1, "RWB" to 1, "SW" to 2, "DM" to 2, "CM" to 3, "LM" to 3, "RM" to 3,
        "AM" to 4, "LF" to 5, "RF" to 5, "CF" to 5, "LCF" to 5, "RCF" to 5, "F" to 6,
    )

    /** From -2 for the left touchline to 2 for the right, out of "LM" or "CD-R". */
    private fun side(place: String): Int = when {
        place.length > 1 && place[0] == 'L' -> -2
        place.length > 1 && place[0] == 'R' && place != "RCF" -> 2
        place.endsWith("-L") -> -1
        place.endsWith("-R") -> 1
        else -> 0
    }

    /** Splits eleven players, given from back to front, into the lines that a formation such as "4-2-3-1" names. */
    private fun <T> lines(eleven: List<T>, formation: String, depth: (T) -> Int): List<List<T>> {
        val order = eleven.sortedBy(depth)
        val sizes = formation.split('-').mapNotNull { it.toIntOrNull() }
        if (sizes.sum() != order.size - 1) return order.groupBy(depth).values.toList()
        var at = 0
        return (listOf(1) + sizes).map { n -> order.subList(at, at + n).also { at += n } }
    }

    private fun espn(d: JSONObject): MatchDetail {
        val rosters = d.optJSONArray("rosters").objects()
        val teams = d.optJSONObject("boxscore")?.optJSONArray("teams").objects()
        val homeId = (rosters + teams).firstOrNull { it.str("homeAway") == "home" }?.optJSONObject("team")?.str("id").orEmpty()
        val short = HashMap<String, String>()
        for (r in rosters) for (p in r.optJSONArray("roster").objects()) p.optJSONObject("athlete")?.let { a -> short[a.str("id")] = a.str("shortName").ifEmpty { a.str("displayName") } }

        val who = ArrayList<List<String>>() // the player ids of each event
        val events = d.optJSONArray("keyEvents").objects().mapNotNull { e ->
            val type = e.optJSONObject("type")?.str("type").orEmpty()
            val half = e.optJSONObject("period")?.optInt("number") ?: 0
            val kind = when {
                e.optBoolean("shootout") || half > 4 -> null
                type == "own-goal" -> EventKind.OWN_GOAL
                type == "penalty---scored" -> EventKind.PENALTY
                type.startsWith("penalty") -> EventKind.MISSED
                type.startsWith("goal") -> EventKind.GOAL
                type == "substitution" -> EventKind.SUB
                "red" in type -> EventKind.RED
                "yellow" in type -> EventKind.YELLOW
                else -> null
            } ?: return@mapNotNull null
            val people = e.optJSONArray("participants").objects().mapNotNull { it.optJSONObject("athlete") }
            if (people.isEmpty()) return@mapNotNull null
            who += people.map { it.str("id") }
            fun name(i: Int) = people.getOrNull(i)?.let { short[it.str("id")] ?: it.str("displayName") }.orEmpty()
            MatchEvent(kind, e.optJSONObject("team")?.str("id") == homeId, half, minute(e.optJSONObject("clock")?.str("displayValue").orEmpty()), name(0), name(1))
        }

        fun lineup(home: Boolean): Lineup? {
            val r = rosters.firstOrNull { it.str("homeAway") == (if (home) "home" else "away") } ?: return null
            val all = r.optJSONArray("roster").objects()
            if (all.isEmpty()) return null
            fun place(p: JSONObject) = p.optJSONObject("position")?.str("abbreviation").orEmpty()
            fun player(p: JSONObject): Player {
                val a = p.optJSONObject("athlete") ?: JSONObject()
                val mine = events.indices.filter { who[it].firstOrNull() == a.str("id") }.map { events[it] }
                return player(p.str("jersey"), a.str("shortName").ifEmpty { a.str("displayName") }, mine, events.indices.firstOrNull { events[it].kind == EventKind.SUB && who[it].getOrNull(1) == a.str("id") }?.let { events[it].minute })
            }
            val formation = r.str("formation")
            val rows = lines(all.filter { it.optBoolean("starter") }, formation) { PLACES[place(it).substringBefore('-')] ?: 3 }.map { l -> l.sortedBy { side(place(it)) }.map(::player) }
            return Lineup(formation, "", rows, all.filter { !it.optBoolean("starter") }.map(::player).sortedBy { it.on.isEmpty() })
        }

        fun stats(home: Boolean): Map<String, Float> = teams.firstOrNull { it.str("homeAway") == (if (home) "home" else "away") }?.optJSONArray("statistics").objects()
            .mapNotNull { s -> s.str("displayValue").toFloatOrNull()?.let { s.str("name") to it } }.toMap()
        val h = stats(true)
        val a = stats(false)
        fun stat(label: String, name: String, percent: Boolean = false) = if (name in h && name in a) Stat(label, h.getValue(name), a.getValue(name), percent) else null
        fun accuracy(s: Map<String, Float>): Float? {
            val good = s["accuratePasses"] ?: return null
            return s["totalPasses"]?.takeIf { it > 0 }?.let { good / it * 100 }
        }
        val stats = listOfNotNull(
            stat("Possession", "possessionPct", percent = true), stat("Shots", "totalShots"), stat("Shots on target", "shotsOnTarget"),
            stat("Corners", "wonCorners"), stat("Passes", "totalPasses"),
            accuracy(h)?.let { x -> accuracy(a)?.let { Stat("Pass accuracy", x, it, percent = true) } },
            stat("Tackles", "totalTackles"), stat("Saves", "saves"), stat("Fouls", "foulsCommitted"), stat("Offsides", "offsides"),
            stat("Yellow cards", "yellowCards"), stat("Red cards", "redCards"),
        )

        fun form(home: Boolean): List<FormGame> = d.optJSONArray("lastFiveGames").objects().firstOrNull { (it.optJSONObject("team")?.str("id") == homeId) == home }
            ?.optJSONArray("events").objects().mapNotNull { e ->
                val away = e.str("atVs") == "@"
                val hs = e.str("homeTeamScore")
                val gs = e.str("awayTeamScore")
                FormGame(
                    e.str("gameResult").firstOrNull() ?: return@mapNotNull null, e.optJSONObject("opponent")?.str("displayName").orEmpty(),
                    if (away) "$gs \u2013 $hs" else "$hs \u2013 $gs", away, instant(e.str("gameDate")) ?: return@mapNotNull null,
                )
            }.sortedByDescending { it.at }

        val meetings = d.optJSONArray("seasonseries").objects().flatMap { it.optJSONArray("events").objects() }.mapNotNull { e ->
            if (e.str("status") != "post") return@mapNotNull null
            val sides = e.optJSONArray("competitors").objects().associateBy { it.str("homeAway") }
            val x = sides["home"] ?: return@mapNotNull null
            val y = sides["away"] ?: return@mapNotNull null
            fun name(o: JSONObject) = o.optJSONObject("team")?.str("displayName").orEmpty()
            Meeting(instant(e.str("date")) ?: return@mapNotNull null, name(x), name(y), "${x.str("score")} \u2013 ${y.str("score")}")
        }.distinctBy { it.at }.sortedByDescending { it.at }.take(5)

        fun kicks(home: Boolean) = d.optJSONArray("shootout").objects().firstOrNull { (it.str("id") == homeId) == home }?.optJSONArray("shots").objects()
            .map { s -> Kick(short[s.str("playerId")] ?: s.str("player"), s.optBoolean("didScore")) }

        return MatchDetail(
            inOrder(events), lineup(true), lineup(false), stats, kicks(true), kicks(false), form(true), form(false), meetings,
            d.optJSONObject("gameInfo")?.optJSONArray("officials").objects().firstOrNull()?.str("displayName").orEmpty(),
        )
    }

    /** What [mine], a player's own events, say about them. An event names whoever came on first and whoever went off second. */
    private fun player(number: String, name: String, mine: List<MatchEvent>, off: String?) = Player(
        number, name, mine.count { it.kind == EventKind.GOAL || it.kind == EventKind.PENALTY }, mine.count { it.kind == EventKind.OWN_GOAL },
        mine.map { it.kind }.filter { it.card }.maxOrNull(), mine.firstOrNull { it.kind == EventKind.SUB }?.minute.orEmpty(), off.orEmpty(),
    )

    private fun inOrder(events: List<MatchEvent>) = events.sortedWith(compareBy({ it.half }, { it.minute.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }, { it.minute.substringAfter('+', "0").dropLast(1).toIntOrNull() ?: 0 }))

    /** ESPN leaves the seconds out in some places and not in others. */
    private fun instant(s: String): Long? = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    // --- FIFA -----------------------------------------------------------------------------------------------------

    /** Goalkeeper, defender, holding midfielder, midfielder, forward. */
    private val FIFA_PLACES = mapOf(0 to 0, 1 to 1, 6 to 2, 2 to 3, 3 to 5)
    private val FIFA_HALVES = mapOf(3 to 1, 5 to 2, 7 to 3, 9 to 4)

    /** The feed mixes "Mohamed Farag", "MOHAMED HANY" and "A.TAWFIK"; all of them become ordinary names. */
    internal fun tidy(name: String): String = name.replace(Regex("\\.(?=\\S)"), ". ").trim().split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
        if (word.count { it.isLetter() } < 2 || word.any { it.isLowerCase() }) word
        else word.split('-').joinToString("-") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }
    }

    private fun fifa(d: JSONObject): MatchDetail {
        fun JSONObject.label(k: String) = optJSONArray(k)?.optJSONObject(0)?.str("Description").orEmpty()
        val teams = listOf(true to d.optJSONObject("HomeTeam"), false to d.optJSONObject("AwayTeam")).mapNotNull { (home, t) -> t?.let { home to it } }
        val names = HashMap<String, String>()
        for ((_, t) in teams) for (p in t.optJSONArray("Players").objects()) names[p.str("IdPlayer")] = tidy(p.label("ShortName").ifEmpty { p.label("PlayerName") })

        val events = ArrayList<MatchEvent>()
        val who = ArrayList<List<String>>()
        fun add(e: JSONObject, kind: EventKind, home: Boolean, first: String, second: String = "", firstName: String = "", secondName: String = "") {
            val half = FIFA_HALVES[e.optInt("Period")] ?: return // a penalty shoot-out is not a run of goals
            events += MatchEvent(kind, home, half, minute(e.str("Minute")), names[first] ?: tidy(firstName), names[second] ?: tidy(secondName))
            who += listOf(first, second)
        }
        for ((home, t) in teams) {
            for (g in t.optJSONArray("Goals").objects())
                add(g, when (g.optInt("Type")) { 1 -> EventKind.PENALTY; 3 -> EventKind.OWN_GOAL; else -> EventKind.GOAL }, home, g.str("IdPlayer"), g.str("IdAssistPlayer"))
            for (b in t.optJSONArray("Bookings").objects()) if (b.str("IdPlayer").isNotEmpty())
                add(b, when (b.optInt("Card")) { 1 -> EventKind.YELLOW; 3 -> EventKind.SECOND_YELLOW; else -> EventKind.RED }, home, b.str("IdPlayer"))
            for (s in t.optJSONArray("Substitutions").objects())
                add(s, EventKind.SUB, home, s.str("IdPlayerOn"), s.str("IdPlayerOff"), s.label("PlayerOnName"), s.label("PlayerOffName"))
        }

        fun lineup(home: Boolean): Lineup? {
            val t = teams.firstOrNull { it.first == home }?.second ?: return null
            val all = t.optJSONArray("Players").objects()
            if (all.isEmpty()) return null
            fun player(p: JSONObject): Player {
                val id = p.str("IdPlayer")
                return player(p.str("ShirtNumber"), names[id].orEmpty(), events.indices.filter { who[it][0] == id }.map { events[it] },
                    events.indices.firstOrNull { events[it].kind == EventKind.SUB && who[it][1] == id }?.let { events[it].minute })
            }
            val (eleven, bench) = all.partition { it.optInt("Status") == 1 }
            val formation = t.str("Tactics")
            val coach = t.optJSONArray("Coaches").objects().firstOrNull { it.optInt("Role") == 0 }?.label("Name").orEmpty()
            return Lineup(formation, tidy(coach), lines(eleven, formation) { FIFA_PLACES[it.optInt("Position")] ?: 3 }.map { l -> l.map(::player) }, bench.map(::player).sortedBy { it.on.isEmpty() })
        }

        val started = events.isNotEmpty() || d.optInt("MatchStatus", 1) in listOf(0, 3)
        val possession = d.optJSONObject("BallPossession")?.let { p ->
            val h = p.optDouble("OverallHome").toFloat()
            val a = p.optDouble("OverallAway").toFloat()
            if (h + a > 0) Stat("Possession", h, a, percent = true) else null
        }
        fun count(label: String, vararg kinds: EventKind) = Stat(label, events.count { it.home && it.kind in kinds }.toFloat(), events.count { !it.home && it.kind in kinds }.toFloat())
        return MatchDetail(
            inOrder(events), lineup(true), lineup(false),
            if (!started) emptyList() else listOfNotNull(possession, count("Yellow cards", EventKind.YELLOW), count("Red cards", EventKind.SECOND_YELLOW, EventKind.RED), count("Substitutions", EventKind.SUB)),
            referee = tidy(d.optJSONArray("Officials").objects().firstOrNull()?.let { it.label("NameShort").ifEmpty { it.label("Name") } }.orEmpty()),
        )
    }

    /** The scorers of a FIFA match, which its fixture list leaves out. */
    internal fun fifaGoals(id: String): List<Goal> =
        fifa(MatchRepo.get("${MatchRepo.FIFA}/live/football/${id.drop(1)}?language=en") { s -> JSONObject(s.bufferedReader().readText()) }).events.filter { it.kind.goal }.map { it.asGoal() }

    private fun MatchEvent.asGoal() = Goal(home, who, minute, when (kind) { EventKind.PENALTY -> " (pen)"; EventKind.OWN_GOAL -> " (og)"; else -> "" })
}
