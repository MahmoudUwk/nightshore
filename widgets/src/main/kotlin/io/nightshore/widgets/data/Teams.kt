package io.nightshore.widgets.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/** Every team that can be made a favourite, from the same feeds the matches come from. Fetched when the picker opens. */
object TeamDirectory {
    private const val WEEK = 7 * 86_400_000L

    /** Where each list comes from. A team in several keeps its first place, so a club sits under its own league. */
    private val SOURCES = listOf(
        "eng.1" to Group.ENGLAND, "esp.1" to Group.SPAIN, "ita.1" to Group.ITALY, "ger.1" to Group.GERMANY, "fra.1" to Group.FRANCE,
        "" to Group.EGYPT, "tur.1" to Group.TURKEY, "ksa.1" to Group.SAUDI, "usa.1" to Group.MLS,
        "fifa.world" to Group.WORLD, "uefa.nations" to Group.WORLD, "caf.nations" to Group.WORLD, "conmebol.america" to Group.WORLD,
        "uefa.champions" to Group.CHAMPIONS, "uefa.europa" to Group.EUROPA, "caf.champions" to Group.CAF, "caf.confed" to Group.CAF,
    )

    private val POPULAR = listOf(
        "86", "83", "364", "382", "360", "359", "363", "132", "160", "110", "103", "111",  // European giants
        Football.ZAMALEK, "10207", "2620", "2869", "202", "205", "482", "478", "448",      // Zamalek, Al Ahly, Egypt, Morocco, Argentina, ...
    )

    fun label(g: Group): String = when (g) {
        Group.WORLD -> "National team"
        Group.CHAMPIONS, Group.EUROPA -> "European club"
        Group.CAF -> "African club"
        Group.ENGLAND -> "Premier League"
        Group.SPAIN -> "LaLiga"
        Group.ITALY -> "Serie A"
        Group.GERMANY -> "Bundesliga"
        Group.FRANCE -> "Ligue 1"
        Group.TURKEY -> "S\u00FCper Lig"
        else -> g.label
    }

    /** Popular teams first, then the rest by name. Falls back to an older copy when offline; empty when there is none. */
    suspend fun load(ctx: Context): List<Fav> = withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, "teams.json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() in 0 until WEEK) read(f).takeIf { it.isNotEmpty() }?.let { return@withContext it }
        val lists = coroutineScope {
            SOURCES.map { (slug, g) ->
                async { runCatching { if (slug.isEmpty()) MatchRepo.egyptianTeams() else MatchRepo.teams(slug, g) }.onFailure { Log.w(TAG, "teams failed for ${g.name}: $it") }.getOrNull() }
            }.awaitAll()
        }
        if (lists.any { it == null }) read(f).takeIf { it.isNotEmpty() }?.let { return@withContext it }
        val all = lists.filterNotNull().flatten().distinctBy { it.id }
        val rank = POPULAR.withIndex().associate { (i, id) -> id to i }
        val sorted = all.sortedWith(compareBy<Fav>({ rank[it.id] ?: POPULAR.size }, { plain(it.name) }))
        // Only a complete list is kept for the week; a partial one is good for now and asked for again next time.
        if (lists.none { it == null }) runCatching {
            val a = JSONArray()
            for (t in sorted) a.put(JSONArray().put(t.id).put(t.name).put(t.short).put(t.logo).put(t.group.name))
            f.writeText(a.toString())
        }
        sorted
    }

    private fun read(f: File): List<Fav> = runCatching {
        val a = JSONArray(f.readText())
        (0 until a.length()).map { i -> a.getJSONArray(i).let { Fav(it.getString(0), it.getString(1), it.getString(2), it.getString(3), Group.valueOf(it.getString(4))) } }
    }.getOrDefault(emptyList())

    /** Lower case without accents, so "besiktas" finds Beşiktaş and "atletico" finds Atlético. */
    fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(java.util.Locale.ROOT).replace('\u0131', 'i')

    fun search(all: List<Fav>, query: String): List<Fav> {
        val q = plain(query.trim())
        if (q.isEmpty()) return all
        return all.filter { q in plain(it.name) || q in plain(it.short) || q in plain(label(it.group)) }
            .sortedBy { t -> if (plain(t.name).startsWith(q) || plain(t.short).startsWith(q)) 0 else 1 }
    }

    internal fun parse(body: JSONObject, g: Group, short: (String) -> String?): List<Fav> {
        val a = body.getJSONArray("sports").getJSONObject(0).getJSONArray("leagues").getJSONObject(0).getJSONArray("teams")
        return (0 until a.length()).map { i ->
            val t = a.getJSONObject(i).getJSONObject("team")
            val name = t.getString("displayName")
            Fav(t.getString("id"), name, short(name) ?: t.optString("shortDisplayName").ifEmpty { name }, t.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty(), g)
        }
    }
}
