package io.nightshore.widgets.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.Campaign
import io.nightshore.widgets.data.CompKind
import io.nightshore.widgets.data.FootballNews
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Side
import io.nightshore.widgets.data.Story
import io.nightshore.widgets.data.Table
import io.nightshore.widgets.data.TableRow
import io.nightshore.widgets.data.TeamColors
import io.nightshore.widgets.data.TeamRepo
import io.nightshore.widgets.data.TeamSheet
import io.nightshore.widgets.data.TimeFmt
import kotlinx.coroutines.delay

private enum class TeamTab(val label: String) { COMPS("Competitions"), MATCHES("Matches"), NEWS("News") }

/** A story older than this says nothing about a team today. */
private const val STALE_NEWS = 30 * 86_400_000L

/** One team: where it stands in each of its competitions, its matches, and what is written about it. */
@Composable
internal fun TeamPage(team: Side, now: Long, fmt: TimeFmt, back: String, onBack: () -> Unit, onTeam: (Side) -> Unit, onMatch: (Match) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var sheet by remember(team.id) { mutableStateOf(TeamRepo.stored(ctx, team.id)) }
    var stories by remember(team.id) { mutableStateOf(FootballNews.load(ctx, team.id)) }
    var loading by remember(team.id) { mutableStateOf(false) }
    var failed by remember(team.id) { mutableStateOf(false) }
    var badgeRev by remember(team.id) { mutableIntStateOf(0) }
    LaunchedEffect(team.id) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                if (TeamRepo.due(ctx, team.id, System.currentTimeMillis())) {
                    loading = true
                    val got = runCatching { TeamRepo.fetch(ctx, team) }
                    got.onSuccess { sheet = it }
                    failed = got.isFailure
                    loading = false
                }
                delay(if (failed) 20_000L else 60_000L)
            }
        }
    }
    LaunchedEffect(team.id) {
        if (FootballNews.has(team.id) && runCatching { FootballNews.refresh(ctx, team.id, 3_600_000L) }.isSuccess) stories = FootballNews.load(ctx, team.id)
    }
    LaunchedEffect(sheet) {
        val s = sheet
        val sides = listOf(team) + s?.campaigns.orEmpty().flatMap { it.table?.rows.orEmpty().map { r -> r.side } } + (s?.results.orEmpty() + s?.fixtures.orEmpty()).flatMap { listOf(it.home, it.away) }
        if (Badges.ensure(ctx, sides)) badgeRev++
    }

    val recent = remember(stories) { stories.filter { now - it.at < STALE_NEWS } }
    val tabs = TeamTab.entries.filter { it != TeamTab.NEWS || recent.isNotEmpty() }
    var chosen by rememberSaveable(team.id) { mutableStateOf(TeamTab.COMPS) }
    val tab = chosen.takeIf { it in tabs } ?: tabs.first()

    Column(Modifier.fillMaxSize()) {
        PageBar(back, onBack, loading, failed)
        TeamHeader(team, sheet, badgeRev)
        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { Segmented(tabs.map { it.label }, tabs.indexOf(tab)) { chosen = tabs[it] } }
        val scroll = TeamTab.entries.associateWith { rememberScrollState() }.getValue(tab)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
            val s = sheet
            when {
                tab == TeamTab.NEWS -> {
                    recent.forEach { StoryRow(it, now, badgeRev, crest = false, onTeam) }
                    Source()
                }
                s == null -> Note(if (failed) "Couldn\u2019t load this team. It will try again by itself." else "Loading\u2026")
                tab == TeamTab.COMPS -> Campaigns(team, s, now, fmt, badgeRev, onTeam, onMatch)
                else -> Fixtures(team, s, now, fmt, badgeRev, onMatch)
            }
        }
    }
}

/** The way back, and what the page is doing. */
@Composable
internal fun PageBar(back: String, onBack: () -> Unit, loading: Boolean, failed: Boolean) = Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 22.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(
        "\u2039  $back", color = Ui.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 12.dp, vertical = 10.dp),
    )
    Spacer(Modifier.weight(1f))
    Text(
        when { loading -> "Updating\u2026"; failed -> "Couldn\u2019t update"; else -> "" },
        color = if (failed && !loading) Ui.cream else Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter,
    )
}

/** 1st, 2nd, 3rd, 4th, 11th, 21st. */
private fun suffix(n: Int) = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

@Composable
private fun TeamHeader(team: Side, s: TeamSheet?, badgeRev: Int) {
    val ctx = LocalContext.current
    val ink = remember(team.id, badgeRev) { Color(TeamColors.of(ctx, team)) }
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val at = Offset(56.dp.toPx(), size.height / 2)
            drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = 0.22f), Color.Transparent), at, size.width * 0.42f), size.width * 0.42f, at)
        }.padding(start = 24.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crest(team, 64, badgeRev)
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            BasicText(
                team.name, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 27.sp, stepSize = 1.sp),
                style = TextStyle(color = Ui.text, fontWeight = FontWeight.Light, fontFamily = Ui.outfit),
            )
            s?.main?.let { c -> c.table?.row(team.id)?.let { r ->
                Text("${r.rank}${suffix(r.rank)} in ${place(c)}", color = Ui.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.padding(top = 2.dp))
            } }
            val form = s?.results.orEmpty().filter { it.comp.kind != CompKind.FRIENDLY && it.state == MatchState.POST }.take(5).reversed()
            if (form.isNotEmpty()) Row(
                Modifier.padding(top = 8.dp).clearAndSetSemantics { contentDescription = "Last ${form.size} results, latest last: " + form.joinToString(", ") { when (resultOf(it, team.id)) { 'W' -> "won"; 'L' -> "lost"; else -> "drawn" } } },
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) { form.forEach { ResultMark(resultOf(it, team.id), 21) } }
        }
    }
}

/** "Premier League", or "Group B, CAF Champions League" where the table is only one of several. */
private fun place(c: Campaign) = listOf(c.table?.name.orEmpty(), c.comp.name).filter { it.isNotEmpty() }.joinToString(", ")

/** W, D or L as the match ended for this team, with a shoot-out deciding a level one. */
private fun resultOf(m: Match, id: String): Char {
    val home = m.home.id == id
    val pens = m.pens.split('-').mapNotNull { it.toIntOrNull() }
    val margin = (m.homeScore - m.awayScore).takeIf { it != 0 || pens.size != 2 } ?: (pens[0] - pens[1])
    return if (margin == 0) 'D' else if ((margin > 0) == home) 'W' else 'L'
}

// ---- Competitions ----

@Composable
private fun Campaigns(team: Side, s: TeamSheet, now: Long, fmt: TimeFmt, badgeRev: Int, onTeam: (Side) -> Unit, onMatch: (Match) -> Unit) {
    val (open, over) = s.campaigns.partition { it.open(now) }
    if (s.campaigns.isEmpty()) Note("No competitions were found for this team this season.")
    open.forEachIndexed { i, c ->
        if (i > 0) Spacer(Modifier.height(12.dp))
        CampaignCard(team, c, now, fmt, badgeRev, onTeam, onMatch)
    }
    if (over.isNotEmpty()) {
        Heading("Finished")
        Panel {
            over.forEach { c ->
                val m = c.last ?: return@forEach
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Open match") { onMatch(m) }.padding(vertical = 8.dp)) {
                    Text(c.comp.name, color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                    Text(
                        listOf(m.stage, "${said(m, team.id)}, ${fmt.dayOrDate(m.at, now)}").filter { it.isNotEmpty() }.joinToString(" \u00B7 "),
                        color = Ui.text2, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter, modifier = Modifier.padding(top = 1.dp),
                    )
                    if (c.note.contains("aggregate")) Text(c.note.substringAfter(" - "), color = Ui.text2, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter)
                }
            }
        }
    }
}

/** "Lost 1 – 2 to Harbour", with the team's own goals first. */
private fun said(m: Match, id: String): String {
    val home = m.home.id == id
    val other = if (home) m.away else m.home
    val score = if (home) "${m.homeScore} \u2013 ${m.awayScore}" else "${m.awayScore} \u2013 ${m.homeScore}"
    val pens = if (m.pens.isEmpty()) "" else " on penalties"
    return when (resultOf(m, id)) { 'W' -> "Beat ${other.short} $score$pens"; 'L' -> "Lost $score to ${other.short}$pens"; else -> "Drew $score with ${other.short}" }
}

@Composable
private fun CampaignCard(team: Side, c: Campaign, now: Long, fmt: TimeFmt, badgeRev: Int, onTeam: (Side) -> Unit, onMatch: (Match) -> Unit) = Panel {
    val row = c.table?.row(team.id)
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.comp.name, color = Ui.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
            val under = if (row != null) listOf(c.table.name, "${row.points} ${if (row.points == 1) "point" else "points"} from ${row.played}").filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
            else listOf((c.next ?: c.last)?.stage.orEmpty(), c.note.takeIf { it.length < 9 }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
            if (under.isNotEmpty()) Text(under, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, modifier = Modifier.padding(top = 1.dp))
            if (row != null && row.zone.isNotEmpty()) Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(zoneInk(row)))
                Text(row.zone, color = zoneInk(row), fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
        }
        if (row != null) Row(Modifier.padding(start = 12.dp)) {
            Text("${row.rank}", color = Ui.text, fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Light, fontFamily = Ui.outfit)
            Column(Modifier.padding(start = 2.dp, top = 6.dp)) {
                Text(suffix(row.rank), color = Ui.text, fontSize = 13.sp, lineHeight = 15.sp, fontFamily = Ui.inter)
                Text("of ${c.table.rows.size}", color = Ui.text2, fontSize = 12.sp, lineHeight = 15.sp, style = Ui.tnum)
            }
        }
    }
    if (c.table != null && row != null) Standings(c, c.table, row, badgeRev, onTeam)
    Spacer(Modifier.height(6.dp))
    c.next?.let { FixtureLine("Next", it, team.id, now, fmt) { onMatch(it) } }
    c.last?.let { FixtureLine("Last", it, team.id, now, fmt) { onMatch(it) } }
}

@Composable
private fun zoneInk(r: TableRow) = if (r.ink == 0) Ui.accent else Color(r.ink)

/** The rows around the team, or all of them. A small group is always whole. */
@Composable
private fun Standings(c: Campaign, t: Table, mine: TableRow, badgeRev: Int, onTeam: (Side) -> Unit) {
    var all by rememberSaveable(c.comp.id) { mutableStateOf(false) }
    val whole = all || t.rows.size <= 6
    val at = t.rows.indexOf(mine)
    val from = (at - 2).coerceIn(0, (t.rows.size - 5).coerceAtLeast(0))
    val rows = if (whole) t.rows else t.rows.subList(from, from + 5)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp).clearAndSetSemantics { }) {
            Spacer(Modifier.weight(1f))
            for ((label, w) in COLUMNS) Text(label, color = Ui.text2, fontSize = 11.sp, fontFamily = Ui.inter, textAlign = TextAlign.End, modifier = Modifier.width(w.dp))
        }
        rows.forEach { r -> StandingRow(r, r === mine, badgeRev) { onTeam(r.side) } }
        if (whole) {
            val zones = t.rows.filter { it.zone.isNotEmpty() && it.ink != 0 }.distinctBy { it.zone }
            if (zones.size > 1) Column(Modifier.padding(start = 8.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                zones.forEach { z ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(zoneInk(z)))
                        Text(z.zone, color = Ui.text2, fontSize = 11.5.sp, fontFamily = Ui.inter, modifier = Modifier.padding(start = 7.dp))
                    }
                }
            }
        }
        if (t.rows.size > 6) Text(
            if (all) "Show less" else "Show all ${t.rows.size} teams", color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { all = !all }.padding(vertical = 11.dp),
        )
    }
}

private val COLUMNS = listOf("P" to 24, "W" to 24, "D" to 24, "L" to 24, "+/\u2212" to 32, "Pts" to 32)

@Composable
private fun StandingRow(r: TableRow, mine: Boolean, badgeRev: Int, onOpen: () -> Unit) {
    val ink = zoneInk(r)
    val diff = if (r.diff > 0) "+${r.diff}" else if (r.diff < 0) "\u2212${-r.diff}" else "0"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).background(if (mine) Ui.accent.copy(alpha = 0.15f) else Color.Transparent)
            .then(if (mine) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open team", onClick = onOpen))
            // What the place leads to is a mark at the edge, explained under the whole table.
            .drawBehind { if (r.ink != 0) drawRect(ink, Offset(0f, 8.dp.toPx()), Size(2.5.dp.toPx(), size.height - 16.dp.toPx())) }
            .clearAndSetSemantics { contentDescription = "${r.rank}, ${r.side.name}, played ${r.played}, won ${r.won}, drawn ${r.drawn}, lost ${r.lost}, goal difference $diff, ${r.points} points" }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${r.rank}", color = if (mine) Ui.text else Ui.text2, fontSize = 13.sp, style = Ui.tnum, textAlign = TextAlign.End, modifier = Modifier.width(22.dp))
        Spacer(Modifier.width(8.dp))
        Crest(r.side, 20, badgeRev)
        BasicText(
            r.side.short, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 10.5.sp, maxFontSize = 13.5.sp, stepSize = 0.5.sp),
            style = TextStyle(color = Ui.text, fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Medium, fontFamily = Ui.inter), modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        val cells = listOf("${r.played}", "${r.won}", "${r.drawn}", "${r.lost}", diff, "${r.points}")
        cells.forEachIndexed { i, v ->
            val points = i == cells.lastIndex
            Text(v, color = if (points || mine) Ui.text else Ui.text2, fontSize = 13.sp, fontWeight = if (points) FontWeight.SemiBold else FontWeight.Normal, style = Ui.tnum, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(COLUMNS[i].second.dp))
        }
    }
}

/** "Next   v Harbour   Sat 8:00 PM": a team's coming or latest match in one competition. */
@Composable
private fun FixtureLine(label: String, m: Match, id: String, now: Long, fmt: TimeFmt, onOpen: () -> Unit) {
    val home = m.home.id == id
    val other = if (home) m.away else m.home
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Open match", onClick = onOpen).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, modifier = Modifier.width(38.dp))
        Text("${if (home) "v" else "at"} ${other.short}", color = Ui.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        MatchEnd(m, id, now, fmt)
    }
}

/** When it is, or how it went. */
@Composable
private fun MatchEnd(m: Match, id: String, now: Long, fmt: TimeFmt) {
    val on = m.running(now)
    if (m.state == MatchState.PRE) Text(
        if (on) "Now" else listOf(fmt.dayOrDate(m.at, now).ifEmpty { "Today" }, if (m.timeKnown) fmt.time(m.at) else "").filter { it.isNotEmpty() }.joinToString(" "),
        color = if (on) Ui.cream else Ui.text, fontSize = 13.sp, style = Ui.tnum, modifier = Modifier.padding(start = 10.dp),
    ) else {
        val home = m.home.id == id
        Text(fmt.dayOrDate(m.at, now).ifEmpty { "Today" }, color = Ui.text2, fontSize = 12.5.sp, style = Ui.tnum, modifier = Modifier.padding(start = 10.dp))
        Text(
            if (home) "${m.homeScore} \u2013 ${m.awayScore}" else "${m.awayScore} \u2013 ${m.homeScore}", color = if (on) Ui.cream else Ui.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum,
            textAlign = TextAlign.Center, modifier = Modifier.width(54.dp),
        )
        if (on) Text(m.clock, color = Ui.cream, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum) else ResultMark(resultOf(m, id), 21)
    }
}

// ---- Matches ----

@Composable
private fun Fixtures(team: Side, s: TeamSheet, now: Long, fmt: TimeFmt, badgeRev: Int, onMatch: (Match) -> Unit) {
    if (s.fixtures.isEmpty() && s.results.isEmpty()) Note("No matches were found for this team.")
    for ((title, matches, first) in listOf(Triple("Coming up", s.fixtures, 6), Triple("Results", s.results, 12))) if (matches.isNotEmpty()) {
        var all by rememberSaveable(title) { mutableStateOf(false) }
        Heading(title)
        Panel {
            (if (all) matches else matches.take(first)).forEach { m ->
                val home = m.home.id == team.id
                val other = if (home) m.away else m.home
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Open match") { onMatch(m) }.padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Crest(other, 26, badgeRev)
                    Column(Modifier.weight(1f).padding(start = 11.dp)) {
                        Text("${if (home) "v" else "at"} ${other.short}", color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(m.comp.name, m.stage).filter { it.isNotEmpty() }.joinToString(" \u00B7 "), color = Ui.text2, fontSize = 11.5.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MatchEnd(m, team.id, now, fmt)
                }
            }
            if (matches.size > first) Text(
                if (all) "Show less" else "Show all ${matches.size}", color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { all = !all }.padding(vertical = 11.dp),
            )
        }
    }
}

// ---- News ----

/** A headline, when it was, and its first sentence. It opens the story in the browser; the [crest] leads to the team it is about. */
@Composable
internal fun StoryRow(s: Story, now: Long, badgeRev: Int, crest: Boolean, onTeam: (Side) -> Unit) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = "Read on ESPN") { openStory(ctx, s.link) }.padding(horizontal = 6.dp, vertical = 10.dp)) {
        if (crest) Box(Modifier.padding(end = 8.dp).size(44.dp), contentAlignment = Alignment.TopCenter) {
            s.teams.firstOrNull()?.let { t ->
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Open team") { onTeam(t) }.semantics { contentDescription = t.name }, contentAlignment = Alignment.Center) { Crest(t, 30, badgeRev) }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(s.title, color = Ui.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
            if (s.text.isNotEmpty() && s.text != s.title) Text(s.text, color = Ui.text2, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Text(
                listOf("${NewsRepo.ago(s.at, now)} ago", if (crest) s.teams.firstOrNull()?.short.orEmpty() else "").filter { it.isNotEmpty() }.joinToString(" \u00B7 "),
                color = Ui.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = Ui.tnum, modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
internal fun Source() = Text(
    "Stories open on ESPN in your browser.", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
)

internal fun openStory(ctx: Context, link: String) {
    if (link.startsWith(FootballNews.SITE)) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
