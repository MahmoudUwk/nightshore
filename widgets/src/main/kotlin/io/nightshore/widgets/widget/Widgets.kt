package io.nightshore.widgets.widget

import androidx.glance.appwidget.runComposition
import androidx.glance.ExperimentalGlanceApi
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.nightshore.widgets.R
import io.nightshore.widgets.data.AgendaRepo
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.BigDemo
import io.nightshore.widgets.data.BigGame
import io.nightshore.widgets.data.BigGameRepo
import io.nightshore.widgets.data.BigPick
import io.nightshore.widgets.data.Kind
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.FootballNews
import io.nightshore.widgets.data.MatchDemo
import io.nightshore.widgets.data.MatchPick
import io.nightshore.widgets.data.MatchRepo
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.PulseRepo
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TAG
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.TodoRepo
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.render.Act
import io.nightshore.widgets.render.BigRender
import io.nightshore.widgets.render.AgendaRender
import io.nightshore.widgets.render.ClockBand
import io.nightshore.widgets.render.ClockRender
import io.nightshore.widgets.render.Fx
import io.nightshore.widgets.render.FxKind
import io.nightshore.widgets.render.HeroRender
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.render.MatchRender
import io.nightshore.widgets.render.NewsList
import io.nightshore.widgets.render.NewsRender
import io.nightshore.widgets.render.PulseRender
import io.nightshore.widgets.render.Rendered
import io.nightshore.widgets.render.SkyMove
import io.nightshore.widgets.render.SkyScene
import io.nightshore.widgets.render.TodoRender
import io.nightshore.widgets.render.WeatherRender
import io.nightshore.widgets.ui.BigGamesActivity
import io.nightshore.widgets.ui.HourlyActivity
import io.nightshore.widgets.ui.LinkActivity
import io.nightshore.widgets.ui.MainActivity
import io.nightshore.widgets.ui.MatchesActivity
import io.nightshore.widgets.ui.NewsActivity
import io.nightshore.widgets.ui.PulseActivity
import io.nightshore.widgets.ui.TodoActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Bumped in each widget's Glance state to make it redraw from the latest data and settings. */
private val TICK = longPreferencesKey("tick")

object Renderer {
    /** [static] is for previews: anything normally drawn live by the launcher is baked into the bitmap. */
    fun render(
        ctx: Context, kind: Kind, w: Float, h: Float,
        now: Long = System.currentTimeMillis(), static: Boolean = false, stripPreferred: Boolean = false,
    ): Rendered {
        val prefs = Prefs(ctx)
        val style = prefs.style(kind)
        return when (kind) {
            Kind.WEATHER -> WeatherRender.render(ctx, w, h, style, WeatherRepo.load(ctx)?.asOf(now), Refresher.busy, prefs.detail, now, stripPreferred = stripPreferred, static = static)
            Kind.AGENDA -> AgendaRender.render(ctx, w, h, style, AgendaRepo.load(ctx, now), now)
            Kind.HERO -> HeroRender.render(ctx, w, h, style, WeatherRepo.load(ctx)?.asOf(now), AgendaRepo.load(ctx, now), Refresher.busy, now)
            Kind.CLOCK -> ClockRender.render(ctx, w, h, style, WeatherRepo.load(ctx)?.asOf(now), now, static = static)
            Kind.NEWS -> NewsRender.render(ctx, w, h, style, NewsRepo.load(ctx), NewsRepo.fetchedAt(ctx), Refresher.busy, now, static)
            Kind.PULSE -> PulseRender.render(ctx, w, h, style, if (static) PulseRepo.sample(ctx, recordHistory = false) else PulseRepo.fresh(ctx))
            Kind.MATCHES -> {
                val taste = Taste.load(ctx)
                val stored = MatchRepo.load(ctx, taste)
                // The in-app preview has something to show before the widget is placed, without fetching anything.
                val news = if (FootballNews.onWidget(ctx)) FootballNews.top(ctx, taste, now) else emptyList()
                if (static && stored.isEmpty()) MatchRender.render(ctx, w, h, style, MatchDemo.matches(now), taste, news, now, false, now)
                else MatchRender.render(ctx, w, h, style, stored, taste, news, MatchRepo.fetchedAt(ctx), Refresher.busy, now)
            }
            Kind.TODO -> TodoRender.render(ctx, w, h, style, TodoRepo.load(ctx).ifEmpty { if (static) TodoRepo.demo() else emptyList() })
            Kind.BIG -> {
                val stored = BigGameRepo.load(ctx)
                if (static && stored.isEmpty()) BigRender.render(ctx, w, h, style, BigDemo.games(now), now, false, now)
                else BigRender.render(ctx, w, h, style, stored, BigGameRepo.fetchedAt(ctx), Refresher.busy, now)
            }
        }
    }
}

fun toAction(ctx: Context, act: Act): Action = when (act) {
    Act.Refresh -> actionRunCallback<RefreshCallback>()
    Act.Hourly -> actionStartActivity(Intent(ctx, HourlyActivity::class.java).setData(Uri.parse("nightshore://hourly")))
    Act.Settings -> actionStartActivity(Intent(ctx, MainActivity::class.java).setData(Uri.parse("nightshore://settings")))
    Act.PickLocation -> actionStartActivity(Intent(ctx, MainActivity::class.java).setData(Uri.parse("nightshore://settings?focus=location")))
    Act.CalendarPermission -> actionStartActivity(Intent(ctx, io.nightshore.widgets.ui.CalendarPermissionActivity::class.java).setData(Uri.parse("nightshore://calendar-permission")))
    Act.AddEvent -> actionStartActivity(LinkActivity.intent(ctx, "add"))
    Act.Alarms -> actionStartActivity(LinkActivity.intent(ctx, "alarms"))
    Act.Flip -> actionRunCallback<FlipCallback>()
    Act.Pulse -> actionStartActivity(PulseActivity.intent(ctx))
    Act.PulseToggleLive -> actionRunCallback<PulseToggleLiveCallback>()
    Act.ToggleVip -> actionRunCallback<VipCallback>()
    Act.Matches -> actionStartActivity(MatchesActivity.intent(ctx))
    is Act.OpenMatch -> actionStartActivity(MatchesActivity.intent(ctx, act.id))
    Act.Todo -> actionStartActivity(TodoActivity.intent(ctx))
    Act.AddTask -> actionStartActivity(TodoActivity.intent(ctx, add = true))
    is Act.OpenTask -> actionStartActivity(TodoActivity.intent(ctx, act.id))
    is Act.TickTask -> actionRunCallback<TickTaskCallback>(actionParametersOf(TASK to act.id))
    Act.BigGames -> actionStartActivity(BigGamesActivity.intent(ctx))
    is Act.OpenBig -> actionStartActivity(BigGamesActivity.intent(ctx, act.id))
    is Act.OpenTeam -> actionStartActivity(MatchesActivity.intent(ctx, act.team))
    is Act.ReadStory -> actionStartActivity(LinkActivity.intent(ctx, "story?u=" + Uri.encode(act.link)))
    is Act.OpenStory -> actionStartActivity(NewsActivity.intent(ctx, act.link.ifEmpty { null }))
    is Act.OpenEvent -> actionStartActivity(LinkActivity.intent(ctx, "event/${act.id}/${act.begin}/${act.end}/${act.calendarId}"))
}

/** Native AnimatedVectorDrawable micro-motion layer driven by launcher ProgressBars (zero wake-ups). */
@Composable
private fun FxOverlays(ctx: Context, fx: List<Fx>) {
    fx.take(4).forEach { f ->
        Box(GlanceModifier.fillMaxSize().padding(start = f.x.dp, top = f.y.dp)) {
            Box(GlanceModifier.size(f.w.dp, f.h.dp)) {
                AndroidRemoteViews(fxViews(ctx, f), GlanceModifier.fillMaxSize())
            }
        }
    }
}

private fun fxViews(ctx: Context, f: Fx): RemoteViews {
    val layout = when (f.kind) {
        FxKind.BEACON -> R.layout.fx_beacon
        FxKind.SHIMMER -> R.layout.fx_shimmer
        FxKind.WX_SUN -> R.layout.fx_wx_sun
        FxKind.WX_STARS -> R.layout.fx_wx_stars
        FxKind.WX_RAIN -> R.layout.fx_wx_rain
        FxKind.WX_SNOW -> R.layout.fx_wx_snow
    }
    return RemoteViews(ctx.packageName, layout).apply {
        setColorStateList(R.id.fx_view, "setIndeterminateTintList", ColorStateList.valueOf(f.color))
    }
}

/** The slow weather behind the figures: a flipper that turns between scenes and stillness. */
private fun skyViews(ctx: Context, turns: List<SkyScene>): RemoteViews = RemoteViews(ctx.packageName, R.layout.sky).apply {
    removeAllViews(R.id.sky)
    for (t in turns) {
        val layout = when {
            t.still -> R.layout.sky_still
            t.move == SkyMove.RAIN -> R.layout.sky_rain
            t.move == SkyMove.SNOW -> R.layout.sky_snow
            t.move == SkyMove.CLOUD -> R.layout.sky_cloud
            else -> R.layout.sky_blend
        }
        addView(R.id.sky, RemoteViews(ctx.packageName, layout).apply {
            listOf(R.id.sky_1, R.id.sky_2, R.id.sky_3).zip(t.frames).forEach { (id, b) -> setImageViewBitmap(id, b) }
        })
    }
}

/** The rendered bitmap, animated vector overlays, live TextClock views, and invisible tap targets. */
@Composable
private fun Layers(r: Rendered, middle: (@Composable () -> Unit)? = null) {
    val ctx = LocalContext.current
    if (r.sky.isNotEmpty()) {
        // The surface is a view here instead of part of the bitmap, so the sky can sit between it and the figures.
        val prefs = Prefs(ctx)
        val surface = when (prefs.style(Kind.WEATHER)) {
            Style.GLASS -> GlanceModifier.background(ColorProvider(Color(Ink.a(Ink.SURFACE, prefs.glassAlpha / 100f))))
            Style.OUTLINE -> GlanceModifier.background(ColorProvider(Color(0x1A0B1220)))
            Style.TRANSPARENT -> GlanceModifier
        }
        Box(surface.fillMaxSize().cornerRadius(24.dp)) { AndroidRemoteViews(skyViews(ctx, r.sky), GlanceModifier.fillMaxSize()) }
    }
    Box(GlanceModifier.fillMaxSize()) {
        Image(
            provider = ImageProvider(r.bitmap),
            contentDescription = r.description,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize().clickable(toAction(ctx, r.base)),
        )
        FxOverlays(ctx, r.fx)
        r.clockBand?.let { band ->
            Box(GlanceModifier.fillMaxSize().padding(start = band.x.dp, top = band.top.dp)) {
                Box(GlanceModifier.size(band.w.dp, band.h.dp)) {
                    AndroidRemoteViews(weatherClockViews(ctx, band), GlanceModifier.fillMaxSize())
                }
            }
        }
        middle?.invoke()
        // Glance allows ten views in a box.
        r.hits.take(36).chunked(9).forEach { group ->
            Box(GlanceModifier.fillMaxSize()) {
                group.forEach { h ->
                    Box(GlanceModifier.fillMaxSize().padding(start = h.x.dp, top = h.y.dp)) {
                        Box(GlanceModifier.size(h.w.dp, h.h.dp).clickable(toAction(ctx, h.act))) {}
                    }
                }
            }
        }
    }
}

/**
 * Editorial AI briefing widget: spotlighted top story with a Saturn-cream accent rail, followed by
 * clean, airy hairline-separated headlines sized for comfortable scanning.
 */
@Composable
private fun NewsLayers(r: Rendered, list: NewsList) {
    val ctx = LocalContext.current
    val prefs = Prefs(ctx)
    val style = prefs.style(Kind.NEWS)
    val floating = style != Style.GLASS
    val ink = ColorProvider(Color(Ink.TEXT))
    val dim = ColorProvider(Color(if (floating) Ink.TEXT2_BRIGHT else Ink.TEXT2))
    val leadBg = ColorProvider(Color(Ink.a(Ink.ACCENT, if (floating) 0.18f else 0.12f)))
    val hairline = ColorProvider(Color(Ink.a(Ink.ACCENT, 0.14f)))

    // Native Glance card surface saves ~11.5 MB of RemoteViews bitmap RAM compared to a full-height bitmap.
    val rootMod = when (style) {
        Style.GLASS -> GlanceModifier.fillMaxSize().cornerRadius(24.dp)
            .background(ColorProvider(Color(Ink.a(Ink.SURFACE, prefs.glassAlpha / 100f))))
        Style.OUTLINE -> GlanceModifier.fillMaxSize().cornerRadius(24.dp)
            .background(ColorProvider(Color(0x1A0B1220)))
        Style.TRANSPARENT -> GlanceModifier.fillMaxSize()
    }

    Box(rootMod.clickable(toAction(ctx, r.base))) {
        Image(
            provider = ImageProvider(r.bitmap), contentDescription = r.description, contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxWidth().height(list.headerH.dp),
        )
        FxOverlays(ctx, r.fx)
        Box(GlanceModifier.fillMaxSize().padding(start = list.side.dp, end = list.side.dp, top = list.top.dp, bottom = list.bottom.dp)) {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                itemsIndexed(list.items, itemId = { _, it -> it.link.hashCode().toLong() }) { index, item ->
                    val tag = NewsRender.tagOf(item, index)
                    val tagInk = ColorProvider(Color(tag.color))
                    val titleLines = ((item.title.length + 26) / 28).coerceIn(1, 3)
                    if (index == 0) {
                        val stripeH = (titleLines * 22 + (if (item.summary.isNotEmpty()) 54 else 20)).dp
                        // Featured Top Story spotlight card
                        Column(GlanceModifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            Row(
                                GlanceModifier
                                    .fillMaxWidth()
                                    .cornerRadius(16.dp)
                                    .background(leadBg)
                                    .clickable(toAction(ctx, Act.OpenStory(item.link)))
                                    .padding(start = 7.dp, end = 12.dp, top = 11.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    GlanceModifier
                                        .padding(top = 2.dp)
                                        .width(3.5.dp)
                                        .height(stripeH)
                                        .cornerRadius(2.dp)
                                        .background(tagInk),
                                ) {}
                                Spacer(GlanceModifier.width(10.dp))
                                Column(GlanceModifier.defaultWeight()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            tag.label,
                                            style = TextStyle(color = tagInk, fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                        )
                                        Text(
                                            "  \u00B7  ${NewsRender.readMeta(item, list.now)}",
                                            style = TextStyle(color = dim, fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                        )
                                    }
                                    Spacer(GlanceModifier.height(4.dp))
                                    Text(
                                        item.title,
                                        maxLines = 3,
                                        style = TextStyle(color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                    )
                                    if (item.summary.isNotEmpty()) {
                                        Spacer(GlanceModifier.height(5.dp))
                                        Text(
                                            item.summary.take(220),
                                            maxLines = 2,
                                            style = TextStyle(color = dim, fontSize = 12.5.sp),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val stripeH = (titleLines * 20 + 18).dp
                        // Airy editorial headline row with its own colored vertical stripe & category label
                        Column(
                            GlanceModifier
                                .fillMaxWidth()
                                .clickable(toAction(ctx, Act.OpenStory(item.link))),
                        ) {
                            if (index > 1) {
                                Box(GlanceModifier.fillMaxWidth().height(1.dp).background(hairline)) {}
                            }
                            Row(
                                GlanceModifier
                                    .fillMaxWidth()
                                    .padding(start = 2.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    GlanceModifier
                                        .padding(top = 2.dp)
                                        .width(3.5.dp)
                                        .height(stripeH)
                                        .cornerRadius(2.dp)
                                        .background(tagInk),
                                ) {}
                                Spacer(GlanceModifier.width(10.dp))
                                Column(GlanceModifier.defaultWeight()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            tag.label,
                                            style = TextStyle(color = tagInk, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        )
                                        Text(
                                            "  \u00B7  ${NewsRender.readMeta(item, list.now)}",
                                            style = TextStyle(color = dim, fontSize = 10.5.sp),
                                        )
                                    }
                                    Spacer(GlanceModifier.height(3.dp))
                                    Text(
                                        item.title,
                                        maxLines = 3,
                                        style = TextStyle(color = ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        r.hits.take(8).forEach { h ->
            Box(GlanceModifier.fillMaxSize().padding(start = h.x.dp, top = h.y.dp)) {
                Box(GlanceModifier.size(h.w.dp, h.h.dp).clickable(toAction(ctx, h.act))) {}
            }
        }
    }
}

abstract class CanvasWidget(val kind: Kind, private val stripPreferred: Boolean = false) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val tick = currentState(TICK) ?: 0L
            val size = LocalSize.current
            val ctx = LocalContext.current
            val r = remember(tick, size) {
                Renderer.render(ctx, kind, size.width.value, size.height.value, stripPreferred = stripPreferred)
                    .also { Refresher.look(id, size.toString(), it.signature()) }
            }
            val list = r.list
            when {
                list != null -> NewsLayers(r, list)
                kind == Kind.CLOCK -> {
                    val primary = TimeFmt.overrideZoneId(ctx)
                    val second = Prefs(ctx).secondZone
                    Layers(r) { AndroidRemoteViews(clockViews(ctx, primary, second), GlanceModifier.fillMaxSize()) }
                }
                else -> Layers(r)
            }
        }
    }
}

private fun weatherClockViews(ctx: Context, band: ClockBand): RemoteViews = RemoteViews(ctx.packageName, R.layout.weather_clock).apply {
    val floating = Prefs(ctx).style(Kind.WEATHER) != Style.GLASS
    setTextColor(R.id.wclock_time, Ink.TEXT)
    setTextViewTextSize(R.id.wclock_time, TypedValue.COMPLEX_UNIT_DIP, band.timeSize)
    setTextColor(R.id.wclock_ampm, Ink.ACCENT)
    setTextColor(R.id.wclock_date, Ink.ACCENT)
    setTextColor(R.id.wclock_sub, if (floating) Ink.TEXT2_BRIGHT else Ink.TEXT2)
    if (band.zoneId.isNotEmpty()) {
        setString(R.id.wclock_time, "setTimeZone", band.zoneId)
        setString(R.id.wclock_ampm, "setTimeZone", band.zoneId)
        setString(R.id.wclock_date, "setTimeZone", band.zoneId)
    }
    if (band.sub.isNotEmpty()) {
        setViewVisibility(R.id.wclock_sub, View.VISIBLE)
        setTextViewText(R.id.wclock_sub, band.sub)
    } else {
        setViewVisibility(R.id.wclock_sub, View.GONE)
    }
}

private fun clockViews(ctx: Context, primaryZone: String, secondZone: String): RemoteViews = RemoteViews(ctx.packageName, R.layout.clock).apply {
    setTextColor(R.id.clock_time, Ink.TEXT)
    setTextColor(R.id.clock_ampm, Ink.ACCENT)
    setTextColor(R.id.clock_date, Ink.ACCENT)
    setTextColor(R.id.clock_tz_label, Ink.TEXT2_BRIGHT)
    setTextColor(R.id.clock_tz_time, Ink.TEXT)
    if (primaryZone.isNotEmpty()) {
        setString(R.id.clock_time, "setTimeZone", primaryZone)
        setString(R.id.clock_ampm, "setTimeZone", primaryZone)
        setString(R.id.clock_date, "setTimeZone", primaryZone)
    }
    if (secondZone.isNotEmpty()) {
        setViewVisibility(R.id.clock_tz_row, View.VISIBLE)
        setString(R.id.clock_tz_time, "setTimeZone", secondZone)
        setTextViewText(R.id.clock_tz_label, secondZone.substringAfterLast('/').replace('_', ' '))
    }
}

class WeatherStripWidget : CanvasWidget(Kind.WEATHER, stripPreferred = true)
class WeatherWidget : CanvasWidget(Kind.WEATHER, stripPreferred = false)
class AgendaWidget : CanvasWidget(Kind.AGENDA)
class HeroWidget : CanvasWidget(Kind.HERO)
class ClockWidget : CanvasWidget(Kind.CLOCK)
class NewsWidget : CanvasWidget(Kind.NEWS)
class PulseWidget : CanvasWidget(Kind.PULSE)
class MatchesWidget : CanvasWidget(Kind.MATCHES)
class BigGamesWidget : CanvasWidget(Kind.BIG)
class TodoWidget : CanvasWidget(Kind.TODO)

abstract class BaseReceiver(override val glanceAppWidget: GlanceAppWidget, private val quiet: Boolean = false) : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        if (quiet) return
        Refresher.schedule(context, calendar = glanceAppWidget.let { it is AgendaWidget || it is HeroWidget })
        Refresher.kick(context, force = false)
    }
}

class WeatherStripReceiver : BaseReceiver(WeatherStripWidget())
class WeatherReceiver : BaseReceiver(WeatherWidget())
class AgendaReceiver : BaseReceiver(AgendaWidget())
class HeroReceiver : BaseReceiver(HeroWidget())
class ClockReceiver : BaseReceiver(ClockWidget())
class NewsReceiver : BaseReceiver(NewsWidget())
class PulseReceiver : BaseReceiver(PulseWidget()) {
    override fun onDisabled(context: Context) {
        PulseLiveService.stop(context)
        super.onDisabled(context)
    }
}

class MatchesReceiver : BaseReceiver(MatchesWidget())

class BigGamesReceiver : BaseReceiver(BigGamesWidget())

/** Nothing to fetch and nothing that changes by itself, so unlike the others it asks for no background work. */
class TodoReceiver : BaseReceiver(TodoWidget(), quiet = true)

/** Updates the System Pulse widget immediately when power changes or the app updates. */
class PowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Refresher.scope.launch {
            try {
                if (GlanceAppWidgetManager(app).getGlanceIds(PulseWidget::class.java).isNotEmpty()) {
                    Refresher.redrawPulse(app)
                    if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && Prefs(app).pulseLive) {
                        PulseLiveService.start(app)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class RefreshCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Refresher.kick(context, force = true)
    }
}

class PulseToggleLiveCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        PulseLiveService.toggle(app)
        Refresher.redrawPulse(app)
    }
}

/** The VIP switch: only the world's biggest games, or favourites and niche competitions too. */
class VipCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        Taste.setVip(app, !Taste.load(app).vip)
        Refresher.matchesChanged(app, refetch = false)
    }
}

private val TASK = ActionParameters.Key<Long>("task")

/** The ring in front of a task: done, or not after all. */
class TickTaskCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext
        TodoRepo.toggle(app, parameters[TASK] ?: return)
        Refresher.redraw(app, setOf(Kind.TODO))
    }
}

/** Tapping a compact forecast row flips it between the 5-day and the hourly view. */
class FlipCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val prefs = Prefs(context)
        prefs.hourlyRow = !prefs.hourlyRow
        Refresher.redraw(context)
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Refresher.refresh(applicationContext, inputData.getBoolean("force", false))
        if (tags.contains("observer") && Refresher.placed(applicationContext, Kind.AGENDA, Kind.HERO)) Refresher.observeCalendar(applicationContext, append = true)
        return Result.success()
    }
}

/** Keeps going what moves by the minute: scores while something is on, and the countdown to an event. */
class TickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Refresher.tick(applicationContext)
        return Result.success()
    }
}

object Refresher {
    private const val TICK_WORK = "tick"

    /** True while a user-requested refresh is in flight; widgets show "Updating…". */
    @Volatile var busy = false
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val widgets: List<Pair<CanvasWidget, Class<out BaseReceiver>>> by lazy {
        listOf(
            WeatherStripWidget() to WeatherStripReceiver::class.java, WeatherWidget() to WeatherReceiver::class.java,
            AgendaWidget() to AgendaReceiver::class.java, HeroWidget() to HeroReceiver::class.java,
            ClockWidget() to ClockReceiver::class.java, NewsWidget() to NewsReceiver::class.java,
            PulseWidget() to PulseReceiver::class.java, MatchesWidget() to MatchesReceiver::class.java,
            BigGamesWidget() to BigGamesReceiver::class.java, TodoWidget() to TodoReceiver::class.java,
        )
    }

    /** The placed widgets of these [kinds], or all. Asked of Android itself, because Glance learns of a new one a little later. */
    private fun placedWidgets(ctx: Context, kinds: Collection<Kind>? = null): List<Pair<CanvasWidget, Int>> {
        val mgr = AppWidgetManager.getInstance(ctx)
        return widgets.filter { kinds == null || it.first.kind in kinds }.flatMap { (w, r) -> mgr.getAppWidgetIds(ComponentName(ctx, r)).map { w to it } }
    }

    /** Whether any widget of these kinds is on a home screen, or any at all. */
    fun placed(ctx: Context, vararg kinds: Kind): Boolean = placedWidgets(ctx, kinds.toList().ifEmpty { null }).isNotEmpty()

    /** Whether anything on show can change by itself. */
    private fun moving(ctx: Context): Boolean = placedWidgets(ctx, Kind.entries - Kind.TODO).isNotEmpty()

    /** On opening the app: makes sure the refresh runs, if there is a widget for it to run for. */
    fun ensureScheduled(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { if (moving(app)) schedule(app, calendar = placed(app, Kind.AGENDA, Kind.HERO)) }
    }

    /** Periodic refresh every 15 min (WorkManager's floor), and a wake-up whenever a [calendar] on show syncs. */
    fun schedule(ctx: Context, calendar: Boolean) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build(),
        )
        if (calendar) observeCalendar(ctx, append = false)
    }

    fun observeCalendar(ctx: Context, append: Boolean) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(android.provider.CalendarContract.CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
                    .setTriggerContentMaxDelay(20, TimeUnit.SECONDS)
                    .build(),
            )
            .addTag("observer").build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "observer", if (append) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, req,
        )
    }

    /** Tap-to-refresh and settings changes: redraw at once, then fetch in an expedited job. */
    fun kick(ctx: Context, force: Boolean) {
        val app = ctx.applicationContext
        if (force) {
            busy = true
            scope.launch { redraw(app) }
        }
        WorkManager.getInstance(app).enqueueUniqueWork(
            "kick", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RefreshWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf("force" to force)).build(),
        )
    }

    /**
     * Fetches what the placed widgets need, or on a tap ([force]) whatever can be had, and redraws. Returns what could
     * not be reached, in words for the person who asked.
     */
    suspend fun refresh(ctx: Context, force: Boolean): List<String> = withContext(Dispatchers.IO) {
        val wm = WorkManager.getInstance(ctx)
        listOf("matches", "big", "minute").forEach { wm.cancelUniqueWork(it) } // as they were called up to 0.7.2
        if (!force && !moving(ctx)) {
            // The last widget is gone. Placing one starts all of this again.
            listOf("periodic", "observer", TICK_WORK).forEach { wm.cancelUniqueWork(it) }
            return@withContext emptyList()
        }
        val missed = ArrayList<String>()
        suspend fun reach(what: String, fetch: suspend () -> Unit) {
            try {
                fetch()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "$what fetch failed: $e")
                missed += what
            }
        }
        if (force || placed(ctx, Kind.WEATHER, Kind.HERO, Kind.CLOCK)) reach("weather") { WeatherRepo.refresh(ctx, if (force) 60_000L else 25 * 60_000L) }
        // Headlines: only while a news widget is placed; every 3 hours, or at once on a tap.
        if (placed(ctx, Kind.NEWS)) reach("headlines") { NewsRepo.refresh(ctx, if (force) 60_000L else 3 * 3_600_000L) }
        // Football: only while a matches widget is placed; the repo decides which days are worth asking for again.
        if (placed(ctx, Kind.MATCHES)) {
            reach("matches") {
                MatchRepo.refresh(ctx, force)
                MatchRepo.refreshAhead(ctx)
            }
            // Stories fill the room that today's matches leave, so they matter far less than a score.
            if (FootballNews.onWidget(ctx)) runCatching { FootballNews.refresh(ctx, maxAge = if (force) 10 * 60_000L else 2 * 3_600_000L) }.onFailure { Log.w(TAG, "Football news failed: $it") }
            Badges.ensure(ctx, shownMatches(ctx).flatMap { listOf(it.home, it.away) } + FootballNews.top(ctx, Taste.load(ctx), System.currentTimeMillis()).mapNotNull { it.teams.firstOrNull() })
        }
        if (placed(ctx, Kind.BIG)) {
            reach("big games") {
                BigGameRepo.refresh(ctx, force)
                val now = System.currentTimeMillis()
                BigGameRepo.load(ctx).filter { it.running(now) }.takeIf { it.isNotEmpty() }?.let { BigGameRepo.refreshLive(ctx, it) }
            }
            Badges.ensure(ctx, shownBig(ctx).flatMap { g -> g.rivals.map { it.side } })
        }
        busy = false
        redraw(ctx)
        scheduleTick(ctx, fromTick = false)
        missed
    }

    /** Everything on show across the placed matches widgets. */
    private suspend fun shownMatches(ctx: Context): List<Match> {
        val mgr = GlanceAppWidgetManager(ctx)
        val style = Prefs(ctx).style(Kind.MATCHES)
        val tallest = mgr.getGlanceIds(MatchesWidget::class.java).flatMap { mgr.getAppWidgetSizes(it) }.maxOfOrNull { it.height.value } ?: return emptyList()
        return MatchPick.pick(MatchRepo.load(ctx), Taste.load(ctx), System.currentTimeMillis(), TimeFmt.displayZone(ctx), MatchRender.capacity(tallest, style))
    }

    /** After VIP, a favourite or a competition changed: redraw at once from what is stored, then fill any gaps. */
    suspend fun matchesChanged(ctx: Context, refetch: Boolean) {
        redrawMatches(ctx)
        if (refetch) {
            MatchRepo.invalidate(ctx)
            runCatching { MatchRepo.refresh(ctx, force = false); MatchRepo.refreshAhead(ctx) }.onFailure { Log.w(TAG, "Match fetch failed: $it") }
        }
        if (Badges.ensure(ctx, shownMatches(ctx).flatMap { listOf(it.home, it.away) }) || refetch) redrawMatches(ctx)
        scheduleTick(ctx, fromTick = false)
    }

    /** Everything on show across the placed Big games widgets. */
    private suspend fun shownBig(ctx: Context): List<BigGame> {
        val mgr = GlanceAppWidgetManager(ctx)
        val tallest = mgr.getGlanceIds(BigGamesWidget::class.java).flatMap { mgr.getAppWidgetSizes(it) }.maxOfOrNull { it.height.value } ?: return emptyList()
        return BigPick.pick(BigGameRepo.load(ctx), System.currentTimeMillis(), BigRender.capacity(tallest, Prefs(ctx).style(Kind.BIG)))
    }

    /** After a sport was switched on or off. */
    suspend fun bigChanged(ctx: Context) {
        redrawBig(ctx)
        if (runCatching { BigGameRepo.refresh(ctx, force = false) }.onFailure { Log.w(TAG, "Big games fetch failed: $it") }.getOrDefault(false)) {
            Badges.ensure(ctx, shownBig(ctx).flatMap { g -> g.rivals.map { it.side } })
            redrawBig(ctx)
        }
        scheduleTick(ctx, fromTick = false)
    }

    private fun awake(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isInteractive

    /** One step of what goes by the minute. With the screen off nobody is looking, so nothing is fetched or drawn. */
    suspend fun tick(ctx: Context) = withContext(Dispatchers.IO) {
        if (awake(ctx)) {
            val now = System.currentTimeMillis()
            shownMatches(ctx).filter { it.running(now) }.takeIf { it.isNotEmpty() }?.let { MatchRepo.refreshLive(ctx, it) }
            shownBig(ctx).filter { it.running(now) }.takeIf { it.isNotEmpty() }?.let { BigGameRepo.refreshLive(ctx, it) }
            redraw(ctx, setOf(Kind.MATCHES, Kind.BIG, Kind.AGENDA, Kind.HERO))
        }
        scheduleTick(ctx, fromTick = true)
    }

    /**
     * Asks for the next [tick]: in a minute while a shown game is on or an event is less than an hour away, otherwise at
     * the next moment something starts or ends, if that comes before the regular refresh. There may be none.
     */
    private suspend fun scheduleTick(ctx: Context, fromTick: Boolean) {
        val now = System.currentTimeMillis()
        val matches = shownMatches(ctx)
        val big = shownBig(ctx)
        val events = if (placed(ctx, Kind.AGENDA, Kind.HERO)) AgendaRepo.load(ctx).events.filter { !it.allDay } else emptyList()
        val moving = matches.any { it.running(now) } || big.any { it.running(now) } || events.any { it.begin > now && it.begin - now <= 61 * 60_000L }
        val moments = matches.filter { it.timeKnown }.map { it.at + 30_000L } + big.filter { it.timeKnown }.map { it.at + 30_000L } + events.flatMap { listOf(it.begin - 60 * 60_000L, it.begin, it.end) }
        val next = listOfNotNull(
            // With the screen off only now and then, to be ready when it comes on.
            if (!moving) null else if (awake(ctx)) 60_000L - now % 60_000L + 500L else 2 * 60_000L,
            moments.filter { it > now && it - now < 16 * 60_000L }.minOrNull()?.let { it - now + 500L },
        ).minOrNull()
        val wm = WorkManager.getInstance(ctx)
        if (next == null) {
            if (!fromTick) wm.cancelUniqueWork(TICK_WORK)
            return
        }
        wm.enqueueUniqueWork(
            TICK_WORK, if (fromTick) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TickWorker>().setInitialDelay(next, TimeUnit.MILLISECONDS).build(),
        )
    }

    suspend fun redrawBig(ctx: Context) = redraw(ctx, setOf(Kind.BIG))
    suspend fun redrawPulse(ctx: Context) = redraw(ctx, setOf(Kind.PULSE))
    suspend fun redrawMatches(ctx: Context) = redraw(ctx, setOf(Kind.MATCHES))

    /** Draws the placed widgets of these [kinds] again, or all of them. */
    suspend fun redraw(ctx: Context, kinds: Set<Kind>? = null) = withContext(Dispatchers.Default) {
        Ink.load(ctx)
        val mgr = GlanceAppWidgetManager(ctx)
        for ((w, number) in placedWidgets(ctx, kinds)) {
            runCatching { draw(ctx, w, mgr.getGlanceIdBy(number), number) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException && it !is kotlinx.coroutines.TimeoutCancellationException) throw it
                Log.w(TAG, "redraw failed for ${w.javaClass.simpleName}", it)
            }
        }
        // Remember which palette the widgets now wear, so a change made while the app was not running is caught.
        if (kinds == null) Prefs(ctx).sp.edit().putInt("seed_drawn", Ink.seed).apply()
    }

    private val drawing = Mutex()
    private val looks = ConcurrentHashMap<GlanceId, ConcurrentHashMap<String, Long>>()
    private val drawn = ConcurrentHashMap<Int, String>()

    /** What a widget came to look like at one size; see [Rendered.signature]. */
    fun look(id: GlanceId, size: String, signature: Long) { looks.getOrPut(id) { ConcurrentHashMap() }[size] = signature }

    /**
     * Composes a widget once and hands the result to the launcher. Glance's own update keeps a session open for the better
     * part of a minute afterwards, awake all the while, in case something changes: here everything that changes comes
     * through this function anyway. One at a time, because the pictures are large.
     */
    @OptIn(ExperimentalGlanceApi::class)
    private suspend fun draw(ctx: Context, w: CanvasWidget, id: GlanceId, number: Int) = drawing.withLock {
        looks.remove(id)
        var same = false
        val launcher = AppWidgetManager.getInstance(ctx)
        // Its size on the home screen. Left out, Glance would draw the smallest there can be.
        val options = launcher.getAppWidgetOptions(number)
        val views = withTimeout(20_000L) {
            w.runComposition(ctx, id, options).map { views ->
                val prefs = Prefs(ctx)
                val look = looks[id].orEmpty().toSortedMap().toString() + prefs.style(w.kind) + prefs.glassAlpha + Ink.seed + prefs.secondZone + TimeFmt.overrideZoneId(ctx)
                same = drawn.put(number, look) == look
                // Right after this, Glance writes down which layout it used, by which the launcher tells that taps and
                // places have moved. Leaving at once would cut that short.
                delay(200)
                views
            }.first()
        }
        if (!same) launcher.updateAppWidget(number, views)
    }

    fun redrawAsync(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { redraw(app) }
    }
}
