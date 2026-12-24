package io.nightshore.widgets.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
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
import io.nightshore.widgets.data.EventKind
import io.nightshore.widgets.data.FormGame
import io.nightshore.widgets.data.Kick
import io.nightshore.widgets.data.Lineup
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchDetail
import io.nightshore.widgets.data.MatchDetails
import io.nightshore.widgets.data.MatchEvent
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.Player
import io.nightshore.widgets.data.Stat
import io.nightshore.widgets.data.TeamColors
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.render.MatchRender
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val YELLOW = Color(0xFFF3C94B)
private val RED = Color(0xFFE8505B)
private val GREEN = Color(0xFF7EE0B5)

private enum class MatchTab(val label: String) { FORM("Form"), EVENTS("Events"), LINEUPS("Line-ups"), STATS("Stats") }

/** One match in full: the score, then what happened, who played and the numbers, or before kick-off, the form of both teams. */
@Composable
internal fun MatchPage(m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, badgeRev: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var detail by remember(m.id) { mutableStateOf(MatchDetails.stored(ctx, m)) }
    var loading by remember(m.id) { mutableStateOf(false) }
    var failed by remember(m.id) { mutableStateOf(false) }
    // While the page is on screen, a match being played is asked for once a minute. It starts again when the score changes.
    LaunchedEffect(m.id, m.state, m.homeScore, m.awayScore) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                if (MatchDetails.due(ctx, m, System.currentTimeMillis())) {
                    loading = true
                    val got = runCatching { MatchDetails.fetch(ctx, m) }
                    got.onSuccess { detail = it }
                    failed = got.isFailure
                    loading = false
                }
                delay(if (failed) 20_000L else 60_000L)
            }
        }
    }

    val started = m.state == MatchState.LIVE || m.state == MatchState.POST
    val tabs = if (started) listOf(MatchTab.EVENTS, MatchTab.LINEUPS, MatchTab.STATS) else listOf(MatchTab.FORM, MatchTab.LINEUPS)
    var chosen by rememberSaveable(m.id) { mutableStateOf<MatchTab?>(null) }
    val tab = chosen?.takeIf { it in tabs } ?: tabs.first()
    val (homeInk, awayInk) = remember(m.id, badgeRev) { TeamColors.pair(ctx, m.home, m.away).let { Color(it.first) to Color(it.second) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 22.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "\u2039  All matches", color = Ui.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 12.dp, vertical = 10.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                when { loading -> "Updating\u2026"; failed -> "Couldn\u2019t update"; else -> "" },
                color = if (failed && !loading) Ui.cream else Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter,
            )
        }
        ScoreHeader(m, now, fmt, fresh, badgeRev, homeInk, awayInk)
        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { Segmented(tabs.map { it.label }, tabs.indexOf(tab)) { chosen = tabs[it] } }
        // Each tab keeps its own place.
        val scroll = tabs.associateWith { rememberScrollState() }.getValue(tab)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
            val d = detail
            when {
                d == null -> Note(if (failed) "Couldn\u2019t reach the match centre. It will try again by itself." else "Loading\u2026")
                tab == MatchTab.EVENTS -> Events(m, d, now)
                tab == MatchTab.LINEUPS -> Lineups(m, d, homeInk, awayInk, started)
                tab == MatchTab.STATS -> Stats(d, homeInk, awayInk)
                else -> Form(m, d, fmt)
            }
            if (d != null && tab != MatchTab.LINEUPS) Facts(m, d, fmt, started)
        }
    }
}

@Composable
private fun ScoreHeader(m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, badgeRev: Int, homeInk: Color, awayInk: Color) {
    val on = m.running(now)
    val score = m.state == MatchState.LIVE || m.state == MatchState.POST
    val glow = 0.16f
    Column(
        // Light in each team's colour comes in from its own side, as on the widget.
        Modifier.fillMaxWidth().drawBehind {
            for ((ink, x) in listOf(homeInk to size.width * 0.18f, awayInk to size.width * 0.82f)) drawCircle(
                androidx.compose.ui.graphics.Brush.radialGradient(listOf(ink.copy(alpha = glow), Color.Transparent), Offset(x, size.height * 0.36f), size.width * 0.34f),
                size.width * 0.34f, Offset(x, size.height * 0.36f),
            )
        }.padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val caption = listOf(m.comp.name, m.stage).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
        Text(caption, color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (side in listOf(m.home, m.away)) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = side.name }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Crest(side, 54, badgeRev)
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        side.short, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 14.5.sp, stepSize = 0.5.sp),
                        style = TextStyle(color = Ui.text, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, textAlign = TextAlign.Center), modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                if (side === m.home) Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(MatchRender.centre(m, now, fmt), color = if (on) Ui.cream else Ui.text, fontSize = if (score) 40.sp else 27.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light, maxLines = 1)
                    Text(MatchRender.status(m, now, fmt, fresh).ifEmpty { "Today" }, color = if (on) Ui.cream else Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                }
            }
        }
        if (m.goals.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (home in listOf(true, false)) {
                Column(Modifier.weight(1f)) {
                    m.scorers(home).forEach { ScorerLine(it, home) }
                }
                if (home) Ball(Modifier.padding(top = 2.dp).size(13.dp))
            }
        }
    }
}

@Composable
internal fun ScorerLine(text: String, home: Boolean, size: Float = 12.5f) = Text(
    text, color = Ui.text.copy(alpha = 0.88f), fontSize = size.sp, lineHeight = (size + 5f).sp, fontFamily = Ui.inter,
    textAlign = if (home) TextAlign.End else TextAlign.Start, modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun Note(text: String) = Text(
    text, color = Ui.text2, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
)

@Composable
private fun Heading(text: String) = Text(
    text, color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
)

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ui.card).border(1.dp, Ui.border, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
    content = content,
)

// ---- Events ----

/** Down the middle runs the clock; what happened stands on the side of the team it belongs to. */
@Composable
private fun Events(m: Match, d: MatchDetail, now: Long) {
    if (d.events.isEmpty() && d.homeKicks.isEmpty()) {
        Note(if (m.running(now)) "Nothing to report yet." else "No events were recorded for this match.")
        return
    }
    val line = Ui.accent.copy(alpha = 0.22f)
    Column(Modifier.fillMaxWidth().drawBehind { drawLine(line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx()) }) {
        var h = 0
        var a = 0
        var half = 1
        for (e in d.events) {
            if (e.half > 1 && half < 2) Whistle("Half-time", h, a)
            if (e.half > 2 && half < 3) Whistle("90 minutes", h, a)
            half = maxOf(half, e.half)
            if (e.kind.goal) if (e.home) h++ else a++
            EventRow(e, if (e.kind.goal) "$h \u2013 $a" else null, m)
        }
        if (half < 2 && (m.clock == "HT" || m.state == MatchState.POST)) Whistle("Half-time", h, a)
        if (m.state == MatchState.POST) Whistle(if (half > 2 || m.pens.isNotEmpty() || m.clock == "AET") "After extra time" else "Full time", m.homeScore, m.awayScore)
        if (d.homeKicks.isNotEmpty() || d.awayKicks.isNotEmpty()) Shootout(m, d)
    }
}

@Composable
private fun Whistle(label: String, h: Int, a: Int) = Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
    Text(
        "$label  $h \u2013 $a", color = Ui.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = Ui.tnum,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Ui.sheet).border(1.dp, Ui.border, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 5.dp),
    )
}

@Composable
private fun EventRow(e: MatchEvent, score: String?, m: Match) {
    val said = listOf(
        e.minute, when (e.kind) {
            EventKind.GOAL -> "Goal"; EventKind.PENALTY -> "Penalty scored"; EventKind.OWN_GOAL -> "Own goal"; EventKind.MISSED -> "Penalty missed"
            EventKind.YELLOW -> "Yellow card"; EventKind.SECOND_YELLOW -> "Second yellow card"; EventKind.RED -> "Red card"; EventKind.SUB -> "Substitution"
        }, if (e.home) m.home.name else m.away.name, e.who, if (e.other.isEmpty()) "" else if (e.kind == EventKind.SUB) "for ${e.other}" else "set up by ${e.other}", score.orEmpty(),
    ).filter { it.isNotEmpty() }.joinToString(", ")
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clearAndSetSemantics { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { if (e.home) EventText(e, score) }
        Text(
            e.minute, color = if (e.kind.goal) Ui.night else Ui.text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum, textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp).width(46.dp).clip(RoundedCornerShape(50)).background(if (e.kind.goal) Ui.cream else Ui.surface).padding(vertical = 4.dp),
        )
        Box(Modifier.weight(1f)) { if (!e.home) EventText(e, score) }
    }
}

@Composable
private fun EventText(e: MatchEvent, score: String?) {
    val align = if (e.home) TextAlign.End else TextAlign.Start
    @Composable
    fun Words() = Column(horizontalAlignment = if (e.home) Alignment.End else Alignment.Start) {
        Text(e.who, color = Ui.text, fontSize = if (e.kind.goal) 14.5.sp else 13.sp, fontWeight = if (e.kind.goal) FontWeight.SemiBold else FontWeight.Medium, fontFamily = Ui.inter, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val under = when (e.kind) {
            EventKind.PENALTY -> "Penalty"; EventKind.OWN_GOAL -> "Own goal"; EventKind.MISSED -> "Missed a penalty"; EventKind.SECOND_YELLOW -> "Second yellow"
            EventKind.GOAL -> if (e.other.isEmpty()) "" else "assist ${e.other}"
            EventKind.SUB -> if (e.other.isEmpty()) "" else "for ${e.other}"
            else -> ""
        }
        if (under.isNotEmpty()) Text(under, color = Ui.text2, fontSize = 12.sp, lineHeight = 15.sp, fontFamily = Ui.inter, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (score != null) Text(score, color = Ui.cream, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum)
    }
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp, if (e.home) Alignment.End else Alignment.Start),
    ) {
        if (e.home) { Box(Modifier.weight(1f, fill = false)) { Words() }; EventMark(e.kind) } else { EventMark(e.kind); Box(Modifier.weight(1f, fill = false)) { Words() } }
    }
}

@Composable
private fun EventMark(kind: EventKind) = Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
    when (kind) {
        EventKind.GOAL, EventKind.PENALTY -> Ball(Modifier.size(17.dp))
        EventKind.OWN_GOAL -> Ball(Modifier.size(17.dp), RED)
        EventKind.MISSED -> Canvas(Modifier.size(15.dp)) { cross(RED) }
        EventKind.YELLOW -> Card(YELLOW, 11, 15)
        EventKind.RED -> Card(RED, 11, 15)
        EventKind.SECOND_YELLOW -> { Card(YELLOW, 10, 14, Modifier.offset(x = (-3).dp)); Card(RED, 10, 14, Modifier.offset(x = 3.dp, y = 1.dp)) }
        EventKind.SUB -> Canvas(Modifier.size(17.dp)) {
            arrow(GREEN, size.width * 0.28f, up = true)
            arrow(RED, size.width * 0.74f, up = false)
        }
    }
}

@Composable
private fun Shootout(m: Match, d: MatchDetail) = Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(Ui.sheet), horizontalAlignment = Alignment.CenterHorizontally) {
    Heading("Penalties ${m.pens.replace("-", " \u2013 ")}")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for (home in listOf(true, false)) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (if (home) d.homeKicks else d.awayKicks).forEach { KickRow(it, home) }
        }
    }
}

@Composable
private fun KickRow(k: Kick, home: Boolean) = Row(
    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${k.who}, ${if (k.scored) "scored" else "missed"}" }, verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp, if (home) Alignment.End else Alignment.Start),
) {
    @Composable
    fun Mark() = if (k.scored) Ball(Modifier.size(13.dp)) else Canvas(Modifier.size(12.dp)) { cross(RED) }
    if (!home) Mark()
    Text(k.who, color = if (k.scored) Ui.text else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    if (home) Mark()
}

// ---- Line-ups ----

@Composable
private fun Lineups(m: Match, d: MatchDetail, homeInk: Color, awayInk: Color, started: Boolean) {
    val home = d.home
    val away = d.away
    if (home == null || away == null || home.rows.isEmpty() || away.rows.isEmpty()) {
        Note(if (started) "No line-ups were published for this match." else "Line-ups are usually out about an hour before kick-off.")
        return
    }
    val chalk = Ui.accent.copy(alpha = 0.26f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ui.card).border(1.dp, Ui.border, RoundedCornerShape(20.dp))) {
        // The home team plays down the page, so its left is on the reader's right.
        Column(Modifier.fillMaxWidth().drawBehind { halfPitch(chalk, top = true) }.padding(bottom = 10.dp)) {
            TeamLine(m.home.short, home.formation)
            home.rows.forEach { PlayerRow(it.reversed(), homeInk) }
        }
        Column(Modifier.fillMaxWidth().drawBehind { halfPitch(chalk, top = false) }.padding(top = 10.dp)) {
            away.rows.reversed().forEach { PlayerRow(it, awayInk) }
            TeamLine(m.away.short, away.formation)
        }
    }
    Heading("Substitutes")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((side, l) in listOf(m.home to home, m.away to away)) Column(Modifier.weight(1f)) {
            Text(side.short, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            l.bench.forEach { BenchRow(it) }
            if (l.coach.isNotEmpty()) Text("Coach  ${l.coach}", color = Ui.text2, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = Ui.inter, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
    }
}

@Composable
private fun TeamLine(name: String, formation: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
    Text(name, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Text(formation, color = Ui.text2, fontSize = 13.sp, style = Ui.tnum)
}

/** The lines of one half, with its goal at the [top] or the bottom. */
private fun DrawScope.halfPitch(ink: Color, top: Boolean) {
    val w = 1.dp.toPx()
    val goal = if (top) 0f else size.height
    val middle = if (top) size.height else 0f
    fun box(width: Float, depth: Float) = drawRect(ink, Offset(size.width * (1 - width) / 2, if (top) goal else goal - depth), Size(size.width * width, depth), style = Stroke(w))
    box(0.58f, 92.dp.toPx())
    box(0.28f, 38.dp.toPx())
    drawLine(ink, Offset(0f, middle), Offset(size.width, middle), w)
    val r = 46.dp.toPx()
    drawArc(ink, if (top) 180f else 0f, 180f, false, Offset(size.width / 2 - r, middle - r), Size(r * 2, r * 2), style = Stroke(w))
}

@Composable
private fun PlayerRow(players: List<Player>, ink: Color) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 4.dp)) { players.forEach { PlayerDot(it, ink) } }

@Composable
private fun RowScope.PlayerDot(p: Player, ink: Color) {
    val said = listOf(
        p.number, p.name, if (p.goals > 0) "${p.goals} ${if (p.goals == 1) "goal" else "goals"}" else "", if (p.ownGoals > 0) "own goal" else "",
        when (p.card) { null -> ""; EventKind.YELLOW -> "booked"; else -> "sent off" }, if (p.off.isEmpty()) "" else "off ${p.off}",
    ).filter { it.isNotEmpty() }.joinToString(", ")
    Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp, 36.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(33.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
                Text(p.number, color = if (ink.luminance() > 0.32f) Color(0xFF0B1220) else Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum)
            }
            if (p.goals + p.ownGoals > 0) Row(Modifier.align(Alignment.TopStart).padding(start = 41.dp).clip(RoundedCornerShape(50)).background(Ui.card).padding(1.5.dp), verticalAlignment = Alignment.CenterVertically) {
                Ball(Modifier.size(13.dp), if (p.goals == 0) RED else Ui.cream)
                if (p.goals > 1) Text("${p.goals}", color = Ui.cream, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum, modifier = Modifier.padding(start = 2.dp, end = 3.dp))
            }
            p.card?.let { Card(if (it == EventKind.YELLOW) YELLOW else RED, 9, 12, Modifier.align(Alignment.TopStart).padding(start = 12.dp)) }
            if (p.off.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp).size(14.dp).clip(CircleShape).background(Ui.card), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(11.dp)) { arrow(RED, size.width / 2, up = false) }
            }
        }
        BasicText(
            onPitch(p.name), maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 11.5.sp, stepSize = 0.25.sp),
            style = TextStyle(color = Ui.text, fontFamily = Ui.inter, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center), modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** A long given name becomes an initial. */
private fun onPitch(name: String): String {
    val given = name.substringBefore(' ')
    return if (name.length <= 13 || ' ' !in name || given.length < 3) name else "${given.first()}. ${name.substringAfter(' ')}"
}

@Composable
private fun BenchRow(p: Player) = Row(
    Modifier.fillMaxWidth().heightIn(min = 28.dp).semantics(mergeDescendants = true) { }.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val used = p.on.isNotEmpty()
    Text(p.number, color = Ui.text2, fontSize = 12.sp, style = Ui.tnum, modifier = Modifier.width(24.dp))
    Text(p.name, color = if (used) Ui.text else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    if (p.goals > 0) Ball(Modifier.padding(start = 5.dp).size(12.dp))
    p.card?.let { Card(if (it == EventKind.YELLOW) YELLOW else RED, 8, 11, Modifier.padding(start = 5.dp)) }
    if (used) {
        Canvas(Modifier.padding(start = 5.dp).size(11.dp).semantics { contentDescription = "on" }) { arrow(GREEN, size.width / 2, up = true) }
        Text(p.on, color = GREEN, fontSize = 11.5.sp, style = Ui.tnum, maxLines = 1, modifier = Modifier.padding(start = 1.dp))
    }
}

// ---- Stats ----

@Composable
private fun Stats(d: MatchDetail, homeInk: Color, awayInk: Color) {
    if (d.stats.isEmpty()) {
        Note("No stats for this match yet.")
        return
    }
    Panel {
        d.stats.forEachIndexed { i, s ->
            if (i > 0) Spacer(Modifier.height(15.dp))
            StatRow(s, homeInk, awayInk)
        }
    }
    if (d.stats.none { it.label == "Shots" }) Note("Shots and passes aren\u2019t published for this competition.")
}

@Composable
private fun StatRow(s: Stat, homeInk: Color, awayInk: Color) {
    fun figure(v: Float) = v.roundToInt().toString() + if (s.percent) "%" else ""
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${s.label}: ${figure(s.home)}, ${figure(s.away)}" }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (home in listOf(true, false)) {
                val mine = if (home) s.home else s.away
                val lead = mine > (if (home) s.away else s.home)
                Text(
                    figure(mine), color = if (lead) Ui.text else Ui.text2, fontSize = 15.sp, fontWeight = if (lead) FontWeight.SemiBold else FontWeight.Normal, style = Ui.tnum,
                    textAlign = if (home) TextAlign.Start else TextAlign.End, modifier = Modifier.width(58.dp),
                )
                if (home) Text(s.label, color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val total = s.home + s.away
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for ((v, ink) in listOf(s.home to homeInk, s.away to awayInk)) {
                val part = if (total == 0f) 0.5f else (v / total).coerceIn(0.012f, 0.988f)
                Box(Modifier.weight(part).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (v == 0f) Ui.surface else ink))
            }
        }
    }
}

// ---- Before kick-off ----

@Composable
private fun Form(m: Match, d: MatchDetail, fmt: TimeFmt) {
    val date = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    fun day(at: Long) = Instant.ofEpochMilli(at).atZone(fmt.zone).format(date)
    if (d.homeForm.isEmpty() && d.awayForm.isEmpty() && d.meetings.isEmpty()) Note("Events, line-ups and stats appear here once the match is on.")
    for ((side, form) in listOf(m.home to d.homeForm, m.away to d.awayForm)) if (form.isNotEmpty()) {
        Heading("${side.short}\u2019s last ${form.size}")
        Panel { form.forEach { FormRow(it, day(it.at)) } }
    }
    if (d.meetings.isNotEmpty()) {
        Heading("Last meetings")
        val year = remember { DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault()) }
        Panel {
            d.meetings.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                    Text(Instant.ofEpochMilli(g.at).atZone(fmt.zone).format(year), color = Ui.text2, fontSize = 12.sp, style = Ui.tnum, modifier = Modifier.width(72.dp))
                    Text(g.home, color = Ui.text, fontSize = 13.sp, fontFamily = Ui.inter, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(g.score, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum, textAlign = TextAlign.Center, modifier = Modifier.width(54.dp))
                    Text(g.away, color = Ui.text, fontSize = 13.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun FormRow(g: FormGame, day: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
    val ink = when (g.result) { 'W' -> GREEN; 'L' -> RED; else -> Ui.text2 }
    Box(Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text("${g.result}", color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
    }
    Text(g.score, color = Ui.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum, textAlign = TextAlign.Center, modifier = Modifier.width(58.dp))
    Text("${if (g.away) "at" else "v"} ${g.opponent}", color = Ui.text, fontSize = 13.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Text(day, color = Ui.text2, fontSize = 12.sp, style = Ui.tnum)
}

@Composable
private fun Facts(m: Match, d: MatchDetail, fmt: TimeFmt, started: Boolean) {
    val facts = listOfNotNull(
        if (started && m.timeKnown) "Kick-off ${fmt.time(m.at)}" else null, m.venue.takeIf { it.isNotEmpty() }, d.referee.takeIf { it.isNotEmpty() }?.let { "Referee $it" },
    )
    if (facts.isNotEmpty()) Text(
        facts.joinToString("\n"), color = Ui.text2, fontSize = 12.5.sp, lineHeight = 19.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
    )
}

// ---- Marks ----

/** A football small enough to sit in a line of text: a disc with one dark patch and the seams that leave it. */
@Composable
internal fun Ball(modifier: Modifier, ink: Color = Ui.cream) {
    val dark = Ui.night
    Canvas(modifier) {
        val r = size.minDimension / 2
        fun at(k: Float, turn: Float) = Offset(center.x + r * k * kotlin.math.sin(turn), center.y - r * k * kotlin.math.cos(turn))
        val fifth = (2 * Math.PI / 5).toFloat()
        drawCircle(ink, r)
        drawPath(Path().apply { (0..4).forEach { i -> at(0.42f, fifth * i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }, dark)
        (0..4).forEach { drawLine(dark, at(0.42f, fifth * it), at(0.94f, fifth * it), r * 0.15f) }
    }
}

@Composable
private fun Card(ink: Color, w: Int, h: Int, modifier: Modifier = Modifier) = Box(modifier.rotate(6f).size(w.dp, h.dp).clip(RoundedCornerShape(2.dp)).background(ink))

private fun DrawScope.arrow(ink: Color, x: Float, up: Boolean) {
    val a = size.width * 0.21f
    val tip = if (up) size.height * 0.08f else size.height * 0.92f
    val dir = if (up) 1f else -1f
    drawPath(Path().apply { moveTo(x, tip); lineTo(x - a, tip + dir * a * 1.5f); lineTo(x + a, tip + dir * a * 1.5f); close() }, ink)
    drawLine(ink, Offset(x, tip + dir * a), Offset(x, size.height - tip), size.width * 0.13f)
}

private fun DrawScope.cross(ink: Color) {
    val w = size.width * 0.17f
    val i = size.width * 0.14f
    drawLine(ink, Offset(i, i), Offset(size.width - i, size.height - i), w, androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(ink, Offset(size.width - i, i), Offset(i, size.height - i), w, androidx.compose.ui.graphics.StrokeCap.Round)
}
