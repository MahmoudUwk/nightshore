package io.nightshore.widgets.widget

import android.content.BroadcastReceiver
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
import androidx.glance.appwidget.state.updateAppWidgetState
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
import io.nightshore.widgets.data.AgendaData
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
import io.nightshore.widgets.render.WeatherRender
import io.nightshore.widgets.ui.BigGamesActivity
import io.nightshore.widgets.ui.HourlyActivity
import io.nightshore.widgets.ui.LinkActivity
import io.nightshore.widgets.ui.MainActivity
import io.nightshore.widgets.ui.MatchesActivity
import io.nightshore.widgets.ui.NewsActivity
import io.nightshore.widgets.ui.PulseActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
            Kind.WEATHER -> WeatherRender.render(ctx, w, h, style, WeatherRepo.load(ctx), Refresher.busy, prefs.detail, now, stripPreferred = stripPreferred, static = static)
            Kind.AGENDA -> AgendaRender.render(ctx, w, h, style, AgendaRepo.load(ctx, now), now)
            Kind.HERO -> HeroRender.render(ctx, w, h, style, WeatherRepo.load(ctx), AgendaRepo.load(ctx, now), Refresher.busy, now)
            Kind.CLOCK -> ClockRender.render(ctx, w, h, style, WeatherRepo.load(ctx), now, static = static)
            Kind.NEWS -> NewsRender.render(ctx, w, h, style, NewsRepo.load(ctx), NewsRepo.fetchedAt(ctx), Refresher.busy, now, static)
            Kind.PULSE -> PulseRender.render(ctx, w, h, style, PulseRepo.sample(ctx, recordHistory = !static))
            Kind.MATCHES -> {
                val taste = Taste.load(ctx)
                val stored = MatchRepo.load(ctx, taste)
                // The in-app preview has something to show before the widget is placed, without fetching anything.
                val news = if (FootballNews.onWidget(ctx)) FootballNews.top(ctx, taste, now) else emptyList()
                if (static && stored.isEmpty()) MatchRender.render(ctx, w, h, style, MatchDemo.matches(now), taste, news, now, false, now)
                else MatchRender.render(ctx, w, h, style, stored, taste, news, MatchRepo.fetchedAt(ctx), Refresher.busy, now)
            }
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

abstract class CanvasWidget(private val kind: Kind, private val stripPreferred: Boolean = false) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val tick = currentState(TICK) ?: 0L
            val size = LocalSize.current
            val ctx = LocalContext.current
            val r = remember(tick, size) { Renderer.render(ctx, kind, size.width.value, size.height.value, stripPreferred = stripPreferred) }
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

abstract class BaseReceiver(override val glanceAppWidget: GlanceAppWidget) : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Refresher.schedule(context)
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

class MatchesReceiver : BaseReceiver(MatchesWidget()) {
    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(Refresher.MATCH_TICK)
        super.onDisabled(context)
    }
}

class BigGamesReceiver : BaseReceiver(BigGamesWidget()) {
    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(Refresher.BIG_TICK)
        super.onDisabled(context)
    }
}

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
        Refresher.refresh(applicationContext, inputData.getBoolean("force", false), fromMinuteTick = tags.contains("minute"))
        if (tags.contains("observer")) Refresher.observeCalendar(applicationContext, append = true)
        return Result.success()
    }
}

/** Keeps scores moving while a match on the widget is being played. */
class MatchTickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Refresher.matchTick(applicationContext)
        return Result.success()
    }
}

/** The same for the big games of other sports. */
class BigTickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Refresher.bigTick(applicationContext)
        return Result.success()
    }
}

object Refresher {
    const val MATCH_TICK = "matches"
    const val BIG_TICK = "big"

    /** True while a user-requested refresh is in flight; widgets show "Updating…". */
    @Volatile var busy = false
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val widgets: List<GlanceAppWidget> by lazy {
        listOf(
            WeatherStripWidget(), WeatherWidget(), AgendaWidget(), HeroWidget(),
            ClockWidget(), NewsWidget(), PulseWidget(), MatchesWidget(), BigGamesWidget(),
        )
    }

    /** Periodic refresh every 15 min (WorkManager's floor) plus a wake-up whenever a calendar syncs. */
    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES).build(),
        )
        observeCalendar(ctx, append = false)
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

    suspend fun refresh(ctx: Context, force: Boolean, fromMinuteTick: Boolean = false) = withContext(Dispatchers.IO) {
        if (!fromMinuteTick) {
            try {
                WeatherRepo.refresh(ctx, if (force) 60_000L else 25 * 60_000L)
            } catch (e: Exception) {
                Log.w(TAG, "Open-Meteo fetch failed: $e")
            }
        }
        // Headlines: only while a news widget is placed; every 3 hours, or at once on a tap.
        if (!fromMinuteTick && GlanceAppWidgetManager(ctx).getGlanceIds(NewsWidget::class.java).isNotEmpty()) {
            try {
                NewsRepo.refresh(ctx, if (force) 60_000L else 3 * 3_600_000L)
            } catch (e: Exception) {
                Log.w(TAG, "HuggingNews fetch failed: $e")
            }
        }
        // Football: only while a matches widget is placed; the repo decides which days are worth asking for again.
        val matches = !fromMinuteTick && GlanceAppWidgetManager(ctx).getGlanceIds(MatchesWidget::class.java).isNotEmpty()
        if (matches) {
            try {
                MatchRepo.refresh(ctx, force)
                MatchRepo.refreshAhead(ctx)
                // Stories fill the room that today's matches leave, so they matter far less than a score.
                if (FootballNews.onWidget(ctx)) runCatching { FootballNews.refresh(ctx, maxAge = if (force) 10 * 60_000L else 2 * 3_600_000L) }.onFailure { Log.w(TAG, "Football news failed: $it") }
                Badges.ensure(ctx, shownMatches(ctx).flatMap { listOf(it.home, it.away) } + FootballNews.top(ctx, Taste.load(ctx), System.currentTimeMillis()).mapNotNull { it.teams.firstOrNull() })
            } catch (e: Exception) {
                Log.w(TAG, "Match fetch failed: $e")
            }
        }
        val big = !fromMinuteTick && GlanceAppWidgetManager(ctx).getGlanceIds(BigGamesWidget::class.java).isNotEmpty()
        if (big) {
            try {
                BigGameRepo.refresh(ctx, force)
                Badges.ensure(ctx, shownBig(ctx).flatMap { g -> g.rivals.map { it.side } })
            } catch (e: Exception) {
                Log.w(TAG, "Big games fetch failed: $e")
            }
        }
        busy = false
        val agenda = AgendaRepo.load(ctx)
        // Counts only: event titles never go to the system log.
        Log.i(TAG, "CalendarContract: granted=${agenda.granted} soon=${agenda.events.size} " +
            "video=${agenda.events.count { it.video }} later=${agenda.later != null}")
        redraw(ctx)
        scheduleEdge(ctx, agenda, fromMinuteTick)
        if (matches) scheduleMatchTick(ctx, fromTick = false)
        if (big) scheduleBigTick(ctx, fromTick = false)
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
        if (GlanceAppWidgetManager(ctx).getGlanceIds(MatchesWidget::class.java).isNotEmpty()) scheduleMatchTick(ctx, fromTick = false)
    }

    /** One step of the live loop. With the screen off nobody is looking, so nothing is fetched. */
    suspend fun matchTick(ctx: Context) {
        val now = System.currentTimeMillis()
        val running = shownMatches(ctx).filter { it.running(now) }
        if (running.isNotEmpty() && ctx.getSystemService(PowerManager::class.java).isInteractive) {
            MatchRepo.refreshLive(ctx, running)
            redrawMatches(ctx)
        }
        scheduleMatchTick(ctx, fromTick = true)
    }

    /** Every minute while a shown match is on, once at the next kick-off if that is near, otherwise not at all. */
    private suspend fun scheduleMatchTick(ctx: Context, fromTick: Boolean) {
        val now = System.currentTimeMillis()
        val shown = shownMatches(ctx)
        val delay = if (shown.any { it.running(now) }) 60_000L
        else shown.filter { it.timeKnown && it.at > now && it.at - now < 16 * 60_000L }.minOfOrNull { it.at - now + 30_000L }
        val wm = WorkManager.getInstance(ctx)
        if (delay == null) {
            if (!fromTick) wm.cancelUniqueWork(MATCH_TICK)
            return
        }
        wm.enqueueUniqueWork(
            MATCH_TICK, if (fromTick) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<MatchTickWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build(),
        )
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
        if (GlanceAppWidgetManager(ctx).getGlanceIds(BigGamesWidget::class.java).isNotEmpty()) scheduleBigTick(ctx, fromTick = false)
    }

    /** One step of the live loop, which like the one for football rests while the screen is off. */
    suspend fun bigTick(ctx: Context) {
        val now = System.currentTimeMillis()
        val running = shownBig(ctx).filter { it.running(now) }
        if (ctx.getSystemService(PowerManager::class.java).isInteractive) {
            if (running.isNotEmpty()) BigGameRepo.refreshLive(ctx, running)
            redrawBig(ctx)
        }
        scheduleBigTick(ctx, fromTick = true)
    }

    /** Every two minutes while a shown event is on, once at the next start if that is near, otherwise not at all. */
    private suspend fun scheduleBigTick(ctx: Context, fromTick: Boolean) {
        val now = System.currentTimeMillis()
        val shown = shownBig(ctx)
        val delay = if (shown.any { it.running(now) }) 120_000L
        else shown.filter { it.timeKnown && it.at > now && it.at - now < 16 * 60_000L }.minOfOrNull { it.at - now + 30_000L }
        val wm = WorkManager.getInstance(ctx)
        if (delay == null) {
            if (!fromTick) wm.cancelUniqueWork(BIG_TICK)
            return
        }
        wm.enqueueUniqueWork(
            BIG_TICK, if (fromTick) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<BigTickWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build(),
        )
    }

    suspend fun redrawBig(ctx: Context) = redrawOnly(ctx, BigGamesWidget())
    suspend fun redrawPulse(ctx: Context) = redrawOnly(ctx, PulseWidget())
    suspend fun redrawMatches(ctx: Context) = redrawOnly(ctx, MatchesWidget())

    private suspend fun redrawOnly(ctx: Context, w: GlanceAppWidget) {
        Ink.load(ctx)
        val mgr = GlanceAppWidgetManager(ctx)
        for (id in mgr.getGlanceIds(w.javaClass)) {
            runCatching {
                updateAppWidgetState(ctx, id) { it[TICK] = System.nanoTime() }
                w.update(ctx, id)
            }.onFailure { Log.w(TAG, "redraw failed for ${w.javaClass.simpleName}", it) }
        }
    }

    suspend fun redraw(ctx: Context) {
        Ink.load(ctx)
        val mgr = GlanceAppWidgetManager(ctx)
        for (w in widgets) {
            for (id in mgr.getGlanceIds(w.javaClass)) {
                runCatching {
                    updateAppWidgetState(ctx, id) { it[TICK] = System.nanoTime() }
                    w.update(ctx, id)
                }.onFailure { Log.w(TAG, "redraw failed for ${w.javaClass.simpleName}", it) }
            }
        }
        // Remember which palette the widgets now wear, so a change made while the app was not running is caught.
        Prefs(ctx).sp.edit().putInt("seed_drawn", Ink.seed).apply()
    }

    fun redrawAsync(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { redraw(app) }
    }

    /**
     * Keeps the countdown honest between the 15-minute runs: ticks each minute while the next event is under
     * an hour away, and wakes once at the moment an event ends or crosses the one-hour mark.
     */
    private fun scheduleEdge(ctx: Context, agenda: AgendaData, fromMinuteTick: Boolean) {
        val now = System.currentTimeMillis()
        val timed = agenda.events.filter { !it.allDay }
        val soon = timed.any { it.begin > now && it.begin - now <= 61 * 60_000L }
        val delay: Long? = if (soon) {
            60_000L - now % 60_000L + 500L
        } else {
            val edges = timed.flatMap { listOf(it.end, it.begin - 60 * 60_000L, it.begin) }.filter { it > now && it - now < 16 * 60_000L }
            edges.minOrNull()?.let { it - now + 500L }
        }
        val wm = WorkManager.getInstance(ctx)
        if (delay == null) {
            if (!fromMinuteTick) wm.cancelUniqueWork("minute")
            return
        }
        wm.enqueueUniqueWork(
            "minute", if (fromMinuteTick) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RefreshWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).addTag("minute").build(),
        )
    }
}
