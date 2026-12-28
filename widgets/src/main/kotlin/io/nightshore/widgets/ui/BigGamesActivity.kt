package io.nightshore.widgets.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.BigGame
import io.nightshore.widgets.data.BigGameRepo
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.Rival
import io.nightshore.widgets.data.Sport
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.render.BigRender
import io.nightshore.widgets.render.SportGlyphs
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Every big game that is known, month by month, whatever the sport. Tapping one shows where and when, and puts it in the calendar. */
class BigGamesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        io.nightshore.widgets.render.Ink.load(this)
        setContent { BigGamesSheet(intent.data?.getQueryParameter("id"), onDismiss = { finish() }) }
    }

    companion object {
        fun intent(ctx: Context, id: String? = null): Intent =
            Intent(ctx, BigGamesActivity::class.java).setData(Uri.parse("nightshore://big" + (id?.let { "?id=" + Uri.encode(it) } ?: "")))
    }
}

@Composable
private fun BigGamesSheet(openId: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val fmt = remember { TimeFmt(ctx, TimeFmt.displayZone(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var all by remember { mutableStateOf(BigGameRepo.load(ctx)) }
    var fetchedAt by remember { mutableLongStateOf(BigGameRepo.fetchedAt(ctx)) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var badgeRev by remember { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableStateOf(openId) }

    suspend fun refresh(force: Boolean) {
        if (refreshing) return
        refreshing = true
        failed = runCatching { BigGameRepo.refresh(ctx, force) }.isFailure
        all = BigGameRepo.load(ctx)
        fetchedAt = BigGameRepo.fetchedAt(ctx)
        now = System.currentTimeMillis()
        refreshing = false
        all.filter { it.running(now) }.takeIf { it.isNotEmpty() }?.let {
            BigGameRepo.refreshLive(ctx, it)
            all = BigGameRepo.load(ctx)
        }
        Refresher.redrawBig(ctx)
    }
    LaunchedEffect(Unit) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh(force = false)
            while (true) {
                delay(60_000L)
                now = System.currentTimeMillis()
                val running = all.filter { it.running(now) }
                if (running.isNotEmpty() && !refreshing) {
                    BigGameRepo.refreshLive(ctx, running)
                    all = BigGameRepo.load(ctx)
                    fetchedAt = BigGameRepo.fetchedAt(ctx)
                    Refresher.redrawBig(ctx)
                }
            }
        }
    }
    LaunchedEffect(all) { if (Badges.ensure(ctx, all.flatMap { g -> g.rivals.map { it.side } })) badgeRev++ }

    val month = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()) }
    val sections = remember(all, now) {
        val (over, rest) = all.partition { it.over(now) }
        val (on, coming) = rest.partition { it.running(now) }
        listOf("On now" to on) + coming.groupBy { it.date(fmt.zone).format(month) }.toList() + listOf("Just finished" to over.filter { it.state == MatchState.POST && now - it.ended() < 14 * 86_400_000L }.reversed())
    }.filter { it.second.isNotEmpty() }
    val list = rememberLazyListState()
    // An event tapped on the widget opens where it stands in the list.
    LaunchedEffect(Unit) {
        val at = sections.flatMap { (t, g) -> listOf(t) + g.map { it.id } }.indexOf(openId)
        if (at > 2) list.scrollToItem(at - 1)
    }

    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.92f).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Ui.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ui.accent.copy(alpha = 0.35f)))
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Big games", color = Ui.text, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)
                    Text(
                        when {
                            refreshing -> "Looking for the big ones\u2026"
                            failed -> "Couldn\u2019t reach the schedules. Showing the last copy."
                            fetchedAt == 0L -> "Nothing loaded yet"
                            else -> "Updated ${fmt.time(fetchedAt)}"
                        },
                        color = if (failed) Ui.cream else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter,
                    )
                }
                RefreshButton(refreshing, onClick = { scope.launch { refresh(force = true) } })
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                if (sections.isEmpty()) item { Note(if (refreshing) "Loading\u2026" else "Nothing big in sight.") }
                for ((title, games) in sections) {
                    item(key = "s-$title") {
                        Text(title, color = if (title == "On now") Ui.cream else Ui.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 6.dp))
                    }
                    items(games, key = { it.id }) { g -> BigCard(g, now, fmt, badgeRev, open == g.id) { open = if (open == g.id) null else g.id } }
                }
                item(key = "what") {
                    Text(
                        "Only finals, title fights, majors, top-of-the-table NBA games and a few classics make this list. Later rounds are added once their dates are set. Football has its own widget.",
                        color = Ui.text2, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = Ui.inter, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SportMark(s: Sport, size: Int) {
    val path = remember(s) { PathParser().parsePathString(SportGlyphs.data(s)).toPath() }
    val ink = Color(s.ink)
    Box(Modifier.size(size.dp).clip(CircleShape).background(ink.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((size * 0.56f).dp)) {
            scale(this.size.width / 24f, Offset.Zero) { drawPath(path, ink, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

@Composable
private fun BigCard(g: BigGame, now: Long, fmt: TimeFmt, badgeRev: Int, open: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val on = g.running(now)
    val done = g.state == MatchState.POST
    Column(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(18.dp))
            .background(if (on) Ui.cream.copy(alpha = 0.09f).compositeOver(Ui.card) else Ui.card)
            .border(1.dp, if (on) Ui.cream.copy(alpha = 0.45f) else Ui.accent.copy(alpha = if (open) 0.40f else 0.20f), RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Show details", onClick = onToggle)
            .semantics { stateDescription = if (open) "Open" else "Closed" }.padding(horizontal = 13.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SportMark(g.sport, 42)
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text(g.title, color = Ui.text, fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                val about = listOf(BigRender.about(g), g.detail, g.series.takeIf { it !in g.title && g.detail.isEmpty() && g.rivals.isEmpty() }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
                if (about.isNotEmpty()) Text(about, color = Ui.text2, fontSize = 13.sp, lineHeight = 17.sp, fontFamily = Ui.inter)
                Text(
                    if (on) g.clock.ifEmpty { "Started" } else if (done) "${BigRender.score(g)}  ${g.clock}".trim() else BigRender.whenText(g, now, fmt),
                    color = Color(BigRender.stateInk(g, now)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum, modifier = Modifier.padding(top = 1.dp),
                )
            }
            val wait = BigRender.days(g, now, fmt)
            if (!on && !done && wait > 0) Column(Modifier.padding(start = 10.dp).width(46.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$wait", color = Ui.text, fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Light, fontFamily = Ui.outfit)
                Text(if (wait == 1) "day" else "days", color = Ui.text2, fontSize = 11.5.sp, lineHeight = 13.sp, fontFamily = Ui.inter)
            }
        }
        if (g.rivals.size == 2 && (open || on)) Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Opponent(g.rivals[0], badgeRev, Modifier.weight(1f))
            Text(BigRender.score(g).ifEmpty { "v" }, color = if (on) Ui.cream else Ui.text, fontSize = if (BigRender.score(g).length > 9) 17.sp else 26.sp, fontWeight = FontWeight.Light, fontFamily = Ui.outfit, textAlign = TextAlign.Center)
            Opponent(g.rivals[1], badgeRev, Modifier.weight(1f))
        }
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Fact("Where", g.venue)
                Fact("TV in the US", g.tv)
                if (g.sport == Sport.MUAY_THAI) Fact("Note", "The date is from ONE\u2019s own calendar, which can be late with changes.")
                Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!on && !done) CardAction("Add to calendar") { addToCalendar(ctx, g, fmt) }
                    if (BigGameRepo.trusted(g.link)) CardAction(if ("onefc" in g.link) "Open on ONE" else "Open on ESPN") { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(g.link))) } }
                }
            }
        }
    }
}

@Composable
private fun Opponent(r: Rival, badgeRev: Int, modifier: Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Crest(r.side, 40, badgeRev)
    Text(r.side.name, color = Ui.text, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = if (r.won) FontWeight.SemiBold else FontWeight.Medium, fontFamily = Ui.inter, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
}

@Composable
private fun Fact(label: String, value: String) {
    if (value.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
        Text(label, color = Ui.text2, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter, modifier = Modifier.width(92.dp))
        Text(value, color = Ui.text, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CardAction(label: String, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(50)).background(Ui.accent.copy(alpha = 0.13f)).border(1.dp, Ui.accent.copy(alpha = 0.32f), RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }

/** Hands the event to the calendar app, which shows it before anything is saved. Without a time it is an all-day event. */
private fun addToCalendar(ctx: Context, g: BigGame, fmt: TimeFmt) {
    val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, listOf(g.title, g.pairing().takeIf { it != g.title }.orEmpty()).filter { it.isNotEmpty() }.joinToString(": "))
        .putExtra(CalendarContract.Events.EVENT_LOCATION, g.venue)
    if (g.timeKnown) i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, g.at).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, g.ended())
    else {
        val day = g.date(fmt.zone).atTime(LocalTime.MIDNIGHT).toInstant(ZoneOffset.UTC).toEpochMilli() // all-day events are kept in UTC
        i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, day).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, day + 86_400_000L)
    }
    if (runCatching { ctx.startActivity(i) }.isFailure) android.widget.Toast.makeText(ctx, "No calendar app was found.", android.widget.Toast.LENGTH_SHORT).show()
}
