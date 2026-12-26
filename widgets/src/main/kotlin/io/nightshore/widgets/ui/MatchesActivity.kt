package io.nightshore.widgets.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import io.nightshore.widgets.data.Football
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchDemo
import io.nightshore.widgets.data.MatchRepo
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.Side
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TeamColors
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.render.MatchRender
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Every match of a day: the big games first, then the rest by competition. Yesterday to a week ahead. Tapping one opens
 * its page, and so does tapping it on the widget.
 */
class MatchesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        io.nightshore.widgets.render.Ink.load(this)
        setContent { MatchesSheet(intent.data?.getQueryParameter("id"), onDismiss = { finish() }) }
    }

    companion object {
        fun intent(ctx: Context, id: String? = null): Intent =
            Intent(ctx, MatchesActivity::class.java).setData(Uri.parse("nightshore://matches" + (id?.let { "?id=" + Uri.encode(it) } ?: "")))
    }
}

private class Section(val title: String, val matches: List<Match>, val mixed: Boolean, val dated: Boolean = false)

/** Everything after the days that have their own chip, by date and with the most wanted first. */
private fun laterOf(matches: List<Match>, taste: Taste, fmt: TimeFmt): List<Section> {
    val date = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())
    return matches.groupBy { fmt.date(it.at) }.toSortedMap().map { (d, m) ->
        Section(d.format(date), m.sortedWith(compareBy<Match>({ !taste.favourite(it) }, { !taste.best(it) }, { Football.order(it.comp) }, { it.at })), mixed = true, dated = true)
    }
}

private fun sectionsOf(day: List<Match>, taste: Taste): List<Section> {
    val (best, rest) = day.partition { taste.best(it) }
    return listOfNotNull(if (best.isEmpty()) null else Section(if (best.any { taste.favourite(it) }) "Your teams and big games" else "Big games", best, mixed = true)) +
        rest.groupBy { it.comp }.toList().sortedBy { Football.order(it.first) }.map { (c, m) -> Section(c.name, m, mixed = false) }
}

@Composable
private fun MatchesSheet(openId: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val fmt = remember { TimeFmt(ctx, TimeFmt.displayZone(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var taste by remember { mutableStateOf(Taste.load(ctx)) }
    var all by remember { mutableStateOf(MatchRepo.load(ctx, taste)) }
    var fetchedAt by remember { mutableLongStateOf(MatchRepo.fetchedAt(ctx)) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var badgeRev by remember { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf(openId) }
    // Kept while its page slides away, and if the match drops out of the list, for example when VIP is switched.
    var page by remember { mutableStateOf<Match?>(null) }
    val today = fmt.date(now)
    var day by remember { mutableStateOf<LocalDate?>(today) } // null for everything later

    suspend fun refresh(force: Boolean) {
        if (refreshing) return
        refreshing = true
        taste = Taste.load(ctx) // teams may have been changed in the app since
        failed = runCatching { MatchRepo.refresh(ctx, force) }.isFailure
        all = MatchRepo.load(ctx, taste)
        fetchedAt = MatchRepo.fetchedAt(ctx)
        now = System.currentTimeMillis()
        refreshing = false
        if (runCatching { MatchRepo.refreshAhead(ctx) }.getOrDefault(false)) all = MatchRepo.load(ctx, taste)
        Refresher.redrawMatches(ctx)
    }
    // While the sheet is on screen, scores that are moving are asked for once a minute.
    LaunchedEffect(Unit) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh(force = false)
            while (true) {
                delay(60_000L)
                now = System.currentTimeMillis()
                val running = all.filter { it.running(now) }
                if (running.isNotEmpty() && !refreshing) {
                    MatchRepo.refreshLive(ctx, running)
                    all = MatchRepo.load(ctx, taste)
                    fetchedAt = MatchRepo.fetchedAt(ctx)
                    Refresher.redrawMatches(ctx)
                }
            }
        }
    }

    val shown = remember(all, day) { all.filter { m -> day.let { if (it == null) fmt.date(m.at) > today.plusDays(MatchRepo.DAYS_AHEAD) else fmt.date(m.at) == it } } }
    val sections = remember(shown, taste) { if (day == null) laterOf(shown, taste, fmt) else sectionsOf(shown, taste) }
    LaunchedEffect(shown) { if (Badges.ensure(ctx, shown.flatMap { listOf(it.home, it.away) })) badgeRev++ }
    remember(open, all) { open?.let { id -> all.firstOrNull { it.id == id } ?: if (id.startsWith("demo")) MatchDemo.matches(now).firstOrNull { it.id == id } else null } }?.let { page = it }
    LaunchedEffect(page?.id) { page?.let { if (Badges.ensure(ctx, listOf(it.home, it.away))) badgeRev++ } }
    BackHandler(enabled = open != null) { open = null }
    val list = rememberLazyListState()
    LaunchedEffect(day) { list.scrollToItem(0) }

    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Ui.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ui.accent.copy(alpha = 0.35f)))
            // The list slides away to the left as a match comes in from the right, and back again.
            AnimatedContent(
                targetState = open != null && page != null,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(tween(300)) { it / 3 * dir } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(240)) { -it / 3 * dir } + fadeOut(tween(160)))
                },
                label = "match",
                modifier = Modifier.fillMaxSize(),
            ) { opened ->
                if (opened) page?.let { MatchPage(it, now, fmt, fresh = now - fetchedAt < 6 * 60_000L, badgeRev, onBack = { open = null }) }
                else Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Matches", color = Ui.text, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)
                                Text(
                                    when {
                                        refreshing -> "Checking scores\u2026"
                                        failed -> "Couldn\u2019t reach the scores. Showing the last copy."
                                        fetchedAt == 0L -> "Nothing loaded yet"
                                        else -> "Updated ${fmt.time(fetchedAt)}"
                                    },
                                    color = if (failed) Ui.cream else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter,
                                )
                            }
                            if (taste.vipMatters) {
                                Chip("VIP", selected = taste.vip) {
                                    Taste.setVip(ctx, !taste.vip)
                                    taste = Taste.load(ctx)
                                    all = MatchRepo.load(ctx, taste)
                                    Refresher.scope.launch { Refresher.matchesChanged(ctx.applicationContext, refetch = false) }
                                }
                                Spacer(Modifier.width(10.dp))
                            }
                            RefreshButton(refreshing, onClick = { scope.launch { refresh(force = true) } })
                        }
                        LazyRow(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            state = rememberLazyListState(initialFirstVisibleItemIndex = 1),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items((-1L..MatchRepo.DAYS_AHEAD).map { today.plusDays(it) }) { d -> DayChip(d, today, selected = d == day) { day = d } }
                            item { DayChip(null, today, selected = day == null) { day = null } }
                        }
                        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                            if (sections.isEmpty()) item {
                                Text(
                                    when {
                                        refreshing && all.isEmpty() -> "Loading matches\u2026"
                                        day == null -> "Nothing further ahead yet."
                                        taste.vip -> "No big games on this day. VIP is hiding favourites and regional competitions."
                                        else -> "No matches from your teams and competitions on this day."
                                    },
                                    color = Ui.text2, fontSize = 14.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp),
                                )
                            }
                            for (s in sections) {
                                item(key = "s-${s.title}") {
                                    Text(
                                        s.title, color = if (s.mixed && !s.dated) Ui.cream else Ui.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                                        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 6.dp),
                                    )
                                }
                                items(s.matches, key = { it.id }) { m ->
                                    MatchCard(m, s.mixed, now, fmt, fresh = now - fetchedAt < 6 * 60_000L, badgeRev) { open = m.id }
                                }
                            }
                            item(key = "choose") {
                                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 24.dp), contentAlignment = Alignment.Center) {
                                    SubtleAction("Choose teams and competitions") {
                                        ctx.startActivity(Intent(ctx, MainActivity::class.java).setData(Uri.parse("nightshore://settings?focus=matches")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun DayChip(d: LocalDate?, today: LocalDate, selected: Boolean, onClick: () -> Unit) {
    val label = when (d) {
        null -> "Later"
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else -> d.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()))
    }
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) Ui.accent.copy(alpha = 0.20f) else Ui.card)
            .border(1.dp, if (selected) Ui.accent.copy(alpha = 0.55f) else Ui.border, RoundedCornerShape(50))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (selected) Ui.accent else Ui.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }
}

/** The two teams with the time or score between them, and the scorers below. */
@Composable
private fun MatchCard(m: Match, showComp: Boolean, now: Long, fmt: TimeFmt, fresh: Boolean, badgeRev: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val on = m.running(now)
    val fade = if (m.over(now)) 0.55f else 1f
    val done = m.state == MatchState.POST
    val homeInk = remember(m.home.id, badgeRev, fade, done) { if (done) Color(Ink.DONE).copy(alpha = 0.75f) else Color(TeamColors.of(ctx, m.home)).copy(alpha = fade) }
    val awayInk = remember(m.away.id, badgeRev, fade, done) { if (done) Color(Ink.DONE).copy(alpha = 0.75f) else Color(TeamColors.of(ctx, m.away)).copy(alpha = fade) }
    val score = m.state == MatchState.LIVE || m.state == MatchState.POST
    // The day is already chosen above, so only a live minute, a result or a postponement is worth repeating here.
    val status = if (m.state == MatchState.PRE && !on) "" else MatchRender.status(m, now, fmt, fresh).substringBefore(" \u00B7 ")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (on) Ui.cream.copy(alpha = 0.09f).compositeOver(Ui.card) else Ui.card)
            // The edges carry the two teams' colours until it is over, as on the widget.
            .drawBehind {
                val band = 4.dp.toPx()
                drawRect(homeInk, size = Size(band, size.height))
                drawRect(awayInk, topLeft = Offset(size.width - band, 0f), size = Size(band, size.height))
            }
            .border(1.dp, if (on) Ui.cream.copy(alpha = 0.45f) else Ui.accent.copy(alpha = 0.20f), RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = "Open match", onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Team(m.home, home = true, badgeRev, Modifier.weight(1f))
            Column(Modifier.width(74.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(
                    MatchRender.centre(m, now, fmt), maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = if (score) 18.sp else 14.sp, stepSize = 0.5.sp),
                    style = Ui.tnum.copy(color = if (on) Ui.cream else Ui.text, fontWeight = FontWeight.SemiBold),
                )
                if (status.isNotEmpty()) Text(status, color = if (on || done) Color(MatchRender.stateInk(m, now)) else Ui.text2, fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, maxLines = 1)
            }
            Team(m.away, home = false, badgeRev, Modifier.weight(1f))
        }
        val caption = listOf(if (showComp) m.comp.name else "", m.stage).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
        if (caption.isNotEmpty()) Text(
            caption, color = Ui.text2, fontSize = 11.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
        )
        if (m.goals.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            for (home in listOf(true, false)) {
                Column(Modifier.weight(1f)) { m.scorers(home).forEach { ScorerLine(it, home, 12f) } }
                if (home) Ball(Modifier.padding(top = 3.dp).size(11.dp))
            }
        }
    }
}

@Composable
private fun Team(s: Side, home: Boolean, badgeRev: Int, modifier: Modifier) {
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = s.name }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!home) Crest(s, 26, badgeRev)
        // One word stays on one line and shrinks to fit; only a space may break.
        val oneWord = ' ' !in s.short
        BasicText(
            s.short, maxLines = if (oneWord) 1 else 2, softWrap = !oneWord, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
            style = TextStyle(color = Ui.text, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, textAlign = if (home) TextAlign.End else TextAlign.Start),
            modifier = Modifier.weight(1f),
        )
        if (home) Crest(s, 26, badgeRev)
    }
}

/** The team's badge, or a disc with its initials. */
@Composable
internal fun Crest(s: Side, size: Int, badgeRev: Int) {
    val ctx = LocalContext.current
    val badge = remember(s.id, badgeRev) { Badges.get(ctx, s)?.asImageBitmap() }
    if (badge != null) Image(badge, contentDescription = null, modifier = Modifier.size(size.dp))
    else Box(Modifier.size(size.dp).clip(CircleShape).background(Ui.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(MatchRender.initials(s.short), color = Ui.accent, fontSize = (size * 0.4f).sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
    }
}
