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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nightshore.widgets.data.NewsItem
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * The news reader. A headline tapped on the widget opens here, already unfolded, instead of in a browser;
 * the rest of the feed sits around it, grouped by day. Stories unfold in place.
 */
class NewsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val open = intent.data?.getQueryParameter("u")?.takeIf { it.isNotBlank() }
        io.nightshore.widgets.render.Ink.load(this)
        setContent { NewsSheet(open, onDismiss = { finish() }) }
    }

    companion object {
        fun intent(ctx: Context, link: String? = null): Intent =
            Intent(ctx, NewsActivity::class.java).setData(Uri.parse("nightshore://news" + (link?.let { "?u=" + Uri.encode(it) } ?: "")))
    }
}

private sealed interface Row
private class DayRow(val label: String) : Row
private class StoryRow(val item: NewsItem, val order: Int) : Row

private fun rowsOf(items: List<NewsItem>, now: Long, zone: ZoneId): List<Row> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val out = ArrayList<Row>()
    var last: LocalDate? = null
    for ((i, n) in items.withIndex()) {
        val d = Instant.ofEpochMilli(n.at).atZone(zone).toLocalDate()
        if (d != last) {
            out += DayRow(
                when (d) {
                    today -> "Today"
                    today.minusDays(1) -> "Yesterday"
                    else -> d.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
                },
            )
            last = d
        }
        out += StoryRow(n, i)
    }
    return out
}

/** A story's text as short paragraphs: the opening sentence on its own, then two sentences at a time. */
private fun paragraphs(summary: String): List<String> {
    val sentences = summary.split(Regex("(?<=[.!?][\"\u201D]?)\\s+(?=[A-Z\"\u201C])")).map { it.trim() }.filter { it.isNotEmpty() }
    if (sentences.size <= 1) return sentences
    return listOf(sentences.first()) + sentences.drop(1).chunked(2).map { it.joinToString(" ") }
}

@Composable
private fun NewsSheet(openLink: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = remember { System.currentTimeMillis() }
    val zone = remember { TimeFmt.displayZone(ctx) }
    val fmt = remember { TimeFmt(ctx, zone) }
    var items by remember { mutableStateOf(NewsRepo.load(ctx)) }
    var fetchedAt by remember { mutableStateOf(NewsRepo.fetchedAt(ctx)) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Which story is open for reading; null shows the list. A headline tapped on the widget opens straight here.
    var reading by remember { mutableStateOf(items.indexOfFirst { it.link == openLink }.takeIf { it >= 0 }) }
    val rows = remember(items, zone) { rowsOf(items, now, zone) }
    val listState = rememberLazyListState()
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { arrived = true }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        failed = false
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { NewsRepo.refresh(ctx, 0L) }.isSuccess }
            items = NewsRepo.load(ctx)
            fetchedAt = NewsRepo.fetchedAt(ctx)
            failed = !ok
            refreshing = false
            Refresher.redraw(ctx)
        }
    }
    LaunchedEffect(Unit) { if (items.isEmpty()) refresh() }
    BackHandler(enabled = reading != null) { reading = null }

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
            // The list slides away to the left as a story comes in from the right, and back again.
            AnimatedContent(
                targetState = reading != null,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(tween(300)) { it / 3 * dir } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(240)) { -it / 3 * dir } + fadeOut(tween(160)))
                },
                label = "reader",
                modifier = Modifier.fillMaxSize(),
            ) { open ->
                if (open) {
                    Reader(items, start = reading ?: 0, now = now, onBack = { reading = null })
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("AI briefing", color = Ui.text, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)
                                Text(
                                    when {
                                        refreshing -> "Checking for new stories\u2026"
                                        failed -> "Couldn\u2019t reach HuggingNews. Showing the last copy."
                                        items.isEmpty() -> "Nothing loaded yet"
                                        else -> "${items.size} stories \u00B7 updated ${fmt.time(fetchedAt)}"
                                    },
                                    color = if (failed) Ui.cream else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter,
                                )
                            }
                            RefreshButton(refreshing, onClick = ::refresh)
                        }
                        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            itemsIndexed(rows, key = { _, r -> if (r is StoryRow) r.item.link else "day-" + (r as DayRow).label }) { index, row ->
                                val rise by animateFloatAsState(if (arrived) 1f else 0f, tween(320, delayMillis = index.coerceIn(0, 9) * 38), label = "rise")
                                Box(Modifier.graphicsLayer { alpha = rise; translationY = (1f - rise) * 22.dp.toPx() }) {
                                    when (row) {
                                        is DayRow -> Text(
                                            row.label, color = Ui.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                                            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
                                        )
                                        is StoryRow -> Headline(row.item, now) { reading = row.order }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                }
            }
        }
    }
}

/** One line in the list: when, the headline, and the story's opening words. */
@Composable
private fun Headline(item: NewsItem, now: Long, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(NewsRepo.ago(item.at, now), color = Ui.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(38.dp).padding(top = 2.dp), style = Ui.tnum)
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Ui.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
            if (item.summary.isNotEmpty()) {
                Text(item.summary, color = Ui.text2, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** The reading view: one story per page across the full width, swipe sideways for the next one. */
@Composable
private fun Reader(items: List<NewsItem>, start: Int, now: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    val zone = remember { TimeFmt.displayZone(ctx) }
    val fmt = remember { TimeFmt(ctx, zone) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 22.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2039  All stories", color = Ui.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 12.dp, vertical = 10.dp))
            Spacer(Modifier.weight(1f))
            Text("${pager.currentPage + 1} of ${items.size}", color = Ui.text2, fontSize = 12.5.sp, style = Ui.tnum)
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), pageSpacing = 16.dp) { page ->
            val item = items[page]
            val parts = remember(item.link) { paragraphs(item.summary) }
            val published = remember(item.link) {
                Instant.ofEpochMilli(item.at).atZone(zone).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())) + " \u00B7 " + fmt.time(item.at)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(14.dp))
                Text("${NewsRepo.ago(item.at, now)} ago", color = Ui.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum)
                Spacer(Modifier.height(8.dp))
                Text(item.title, color = Ui.text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                Spacer(Modifier.height(8.dp))
                Text(published, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
                Spacer(Modifier.height(18.dp))
                Box(Modifier.width(36.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(Ui.accent.copy(alpha = 0.55f)))
                Spacer(Modifier.height(18.dp))
                if (parts.isEmpty()) Text("No summary came with this story.", color = Ui.text2, fontSize = 15.sp, fontFamily = Ui.inter)
                parts.forEachIndexed { i, text ->
                    // The opening sentence carries the story; it is set a little larger and brighter.
                    Text(
                        text, color = if (i == 0) Ui.text else Ui.text.copy(alpha = 0.86f), fontSize = if (i == 0) 17.5.sp else 16.sp,
                        lineHeight = if (i == 0) 27.sp else 26.sp, fontWeight = if (i == 0) FontWeight.Medium else FontWeight.Normal, fontFamily = Ui.inter,
                    )
                    Spacer(Modifier.height(16.dp))
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Ui.accent.copy(alpha = 0.14f))
                        .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable(role = Role.Button) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link))) } }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Open on HuggingNews", color = Ui.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }
                Spacer(Modifier.height(12.dp))
                Text(if (page < items.size - 1) "Swipe for the next story" else "That\u2019s the last one",
                    color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
internal fun RefreshButton(spinning: Boolean, onClick: () -> Unit) {
    val turn by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "turn")
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Ui.accent.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Refresh" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp).rotate(if (spinning) turn else 0f)) {
            val r = size.minDimension / 2 - 1.5.dp.toPx()
            val c = Offset(size.width / 2, size.height / 2)
            val w = 1.9.dp.toPx()
            drawArc(Ui.accent, -35f, 285f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round))
            val end = Math.toRadians(250.0)
            val ex = c.x + r * cos(end).toFloat()
            val ey = c.y + r * sin(end).toFloat()
            val tx = -sin(end).toFloat()
            val ty = cos(end).toFloat()
            val a = 3.4.dp.toPx()
            drawPath(Path().apply {
                moveTo(ex + tx * a * 1.1f, ey + ty * a * 1.1f)
                lineTo(ex - ty * a - tx * a * 0.25f, ey + tx * a - ty * a * 0.25f)
                lineTo(ex + ty * a - tx * a * 0.25f, ey - tx * a - ty * a * 0.25f)
                close()
            }, Ui.accent)
        }
    }
}
