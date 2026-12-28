package io.nightshore.widgets.ui

import android.Manifest
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.nightshore.widgets.BuildConfig
import io.nightshore.widgets.R
import io.nightshore.widgets.data.AgendaRepo
import io.nightshore.widgets.data.Detail
import io.nightshore.widgets.data.Kind
import io.nightshore.widgets.data.MatchRepo
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Place
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.Updates
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.wallpaper.CustomVideoWallpaper
import io.nightshore.widgets.wallpaper.GalleryItem
import io.nightshore.widgets.wallpaper.WallpaperGallery
import io.nightshore.widgets.wallpaper.WallpaperHelper
import io.nightshore.widgets.widget.AgendaReceiver
import io.nightshore.widgets.widget.ClockReceiver
import io.nightshore.widgets.widget.HeroReceiver
import io.nightshore.widgets.data.BigGameRepo
import io.nightshore.widgets.data.Sport
import io.nightshore.widgets.widget.BigGamesReceiver
import io.nightshore.widgets.widget.TodoReceiver
import io.nightshore.widgets.widget.MatchesReceiver
import io.nightshore.widgets.widget.NewsReceiver
import io.nightshore.widgets.widget.NewsWidget
import io.nightshore.widgets.widget.PulseReceiver
import io.nightshore.widgets.widget.Refresher
import io.nightshore.widgets.widget.Renderer
import io.nightshore.widgets.widget.WeatherReceiver
import io.nightshore.widgets.widget.WeatherStripReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

object Ui {
    val night get() = Color(Ink.NIGHT)
    val sheet get() = Color(Ink.SHEET)
    val card get() = Color(Ink.CARD)
    val surface get() = Color(Ink.SURFACE)
    val accent get() = Color(Ink.ACCENT)
    val cream get() = Color(Ink.CREAM)
    val text get() = Color(Ink.TEXT)
    val text2 get() = Color(Ink.TEXT2)
    val border get() = Color(Ink.BORDER)

    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    val inter = FontFamily(
        Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(420))),
        Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(520))),
        Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(620))),
    )

    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    val outfit = FontFamily(Font(R.font.outfit, FontWeight.Light, variationSettings = FontVariation.Settings(FontVariation.weight(300))))
    val tnum = TextStyle(fontFamily = inter, fontFeatureSettings = "tnum")
}

private enum class AppTab(val label: String) { WIDGETS("Widgets"), SETTINGS("Settings") }
private enum class ZonePickerTarget { PRIMARY, SECOND }

class MainActivity : ComponentActivity() {
    private var openLocationToken by mutableIntStateOf(0)
    private var openMatchesToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ink.load(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Ink.NIGHT))
        Refresher.ensureScheduled(this)
        if (intent?.data?.getQueryParameter("focus") == "location") openLocationToken++
        if (intent?.data?.getQueryParameter("focus") == "matches") openMatchesToken++
        setContent { NightshoreAppScreen(openLocationToken, openMatchesToken) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data?.getQueryParameter("focus") == "location") openLocationToken++
        if (intent.data?.getQueryParameter("focus") == "matches") openMatchesToken++
    }
}

private class Entry(
    val kind: Kind,
    val name: String,
    val about: String,
    val previewHeight: Float,
    val primaryAdd: Pair<String, Class<*>>,
    val secondaryAdd: Pair<String, Class<*>>? = null,
)

private val ENTRIES = listOf(
    Entry(Kind.WEATHER, "Weather", "Forecast, sparkline or arc. Expand for clock.", 235f,
        "Add to home screen" to WeatherReceiver::class.java, "Add strip" to WeatherStripReceiver::class.java),
    Entry(Kind.MATCHES, "Matches", "Your teams and the biggest football games, live.", 166f,
        "Add to home screen" to MatchesReceiver::class.java),
    Entry(Kind.BIG, "Big games", "Only the events everyone talks about, in every sport but football: finals, title fights, majors and the NBA\u2019s top teams.", 190f,
        "Add to home screen" to BigGamesReceiver::class.java),
    Entry(Kind.TODO, "To-do", "Your list, kept only on this phone. Tick things off right on the home screen.", 190f,
        "Add to home screen" to TodoReceiver::class.java),
    Entry(Kind.PULSE, "Pulse", "Battery, power, temp, RAM & CPU.", 166f,
        "Add to home screen" to PulseReceiver::class.java),
    Entry(Kind.NEWS, "Briefing", "HuggingNews feed reader.", 225f,
        "Add to home screen" to NewsReceiver::class.java),
    Entry(Kind.AGENDA, "Agenda", "Upcoming events from Android calendar.", 166f,
        "Add to home screen" to AgendaReceiver::class.java),
    Entry(Kind.HERO, "Dashboard", "Weather + next events.", 166f,
        "Add to home screen" to HeroReceiver::class.java),
    Entry(Kind.CLOCK, "Clock", "Time, day progress & second zone.", 80f,
        "Add to home screen" to ClockReceiver::class.java),
)

private val QUICK_ZONES = listOf(
    "America/Los_Angeles" to "Los Angeles",
    "America/Chicago" to "Chicago",
    "America/New_York" to "New York",
    "UTC" to "UTC",
    "Europe/London" to "London",
    "Europe/Paris" to "Paris",
    "Africa/Cairo" to "Cairo",
    "Asia/Riyadh" to "Riyadh",
    "Asia/Dubai" to "Dubai",
    "Asia/Kolkata" to "India",
    "Asia/Singapore" to "Singapore",
    "Asia/Tokyo" to "Tokyo",
    "Australia/Sydney" to "Sydney",
)

private val CANONICAL_PREFIXES = setOf("Africa", "America", "Antarctica", "Arctic", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")

private data class ZoneOption(val id: String, val city: String, val region: String, val offsetLabel: String, val offsetSec: Int)

private fun formatOffset(totalSeconds: Int): String {
    if (totalSeconds == 0) return "UTC+00:00"
    val sign = if (totalSeconds >= 0) "+" else "\u2212"
    val abs = kotlin.math.abs(totalSeconds)
    return "UTC$sign%02d:%02d".format(abs / 3600, (abs % 3600) / 60)
}

private fun allZones(): List<ZoneOption> {
    val now = Instant.now()
    return ZoneId.getAvailableZoneIds()
        .asSequence()
        .filter { id -> id == "UTC" || (id.contains('/') && id.substringBefore('/') in CANONICAL_PREFIXES) }
        .map { id ->
            val z = ZoneId.of(id)
            val sec = z.rules.getOffset(now).totalSeconds
            val city = id.substringAfterLast('/').replace('_', ' ')
            val region = if (id.contains('/')) id.substringBeforeLast('/').replace('_', ' ') else "Universal"
            ZoneOption(id, city, region, formatOffset(sec), sec)
        }
        .sortedWith(compareBy<ZoneOption> { it.offsetSec }.thenBy { it.city })
        .toList()
}

private fun hasPerm(ctx: Context, perm: String) =
    ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

private fun locationSummary(ctx: Context, prefs: Prefs): String {
    val allowed = hasPerm(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
    return when {
        prefs.autoLocation && allowed -> prefs.deviceFix?.third?.takeIf { it.isNotBlank() }?.let { "Phone \u00B7 $it" } ?: "Phone (locating)"
        prefs.hasCity -> prefs.city
        else -> "Not set"
    }
}

private fun hasLocationConfigured(ctx: Context, prefs: Prefs): Boolean =
    (prefs.autoLocation && hasPerm(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) && prefs.deviceFix != null) || prefs.hasCity

private fun pin(ctx: Context, receiver: Class<*>): Boolean {
    val manager = AppWidgetManager.getInstance(ctx)
    if (!manager.isRequestPinAppWidgetSupported) return false
    return manager.requestPinAppWidget(ComponentName(ctx, receiver), null, null)
}

@Composable
private fun NightshoreAppScreen(openLocationToken: Int, openMatchesToken: Int) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    // Saved because setting a wallpaper changes the system colours, which restarts this screen.
    var tab by rememberSaveable { mutableStateOf(if (openLocationToken > 0) AppTab.SETTINGS else AppTab.WIDGETS) }
    var selected by remember { mutableStateOf(ENTRIES.first()) }
    var locStatus by remember { mutableStateOf("") }
    var zonePicker by remember { mutableStateOf<ZonePickerTarget?>(null) }
    var showLocationDialog by remember { mutableStateOf(openLocationToken > 0) }

    LaunchedEffect(openMatchesToken) {
        if (openMatchesToken > 0) {
            tab = AppTab.WIDGETS
            selected = ENTRIES.first { it.kind == Kind.MATCHES }
        }
    }
    LaunchedEffect(openLocationToken) {
        if (openLocationToken > 0) {
            tab = AppTab.SETTINGS
            showLocationDialog = true
        }
    }

    fun restyle() { rev++; Refresher.redrawAsync(ctx) }
    fun refetch() {
        rev++
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { WeatherRepo.refresh(ctx, 0L) } }
            rev++
            Refresher.redraw(ctx)
        }
    }
    fun grabFreshLocation() {
        locStatus = "Locating\u2026"
        WeatherRepo.requestFreshFix(ctx) { ok ->
            if (ok) {
                locStatus = ""
                refetch()
            } else {
                locStatus = "No fix yet — enable Location or pick a city."
                rev++
            }
        }
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) grabFreshLocation()
        else {
            locStatus = "Location denied — search a city instead."
            rev++
        }
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        prefs.sp.edit().putBoolean("cal_asked", true).apply()
        restyle()
    }

    LaunchedEffect(Unit) {
        val changed = withContext(Dispatchers.IO) {
            val w = runCatching { WeatherRepo.refresh(ctx, 20 * 60_000L) }.getOrDefault(false)
            val hasNewsWidget = runCatching { GlanceAppWidgetManager(ctx).getGlanceIds(NewsWidget::class.java).isNotEmpty() }.getOrDefault(false)
            val n = if (hasNewsWidget) runCatching { NewsRepo.refresh(ctx, 3 * 3_600_000L) }.getOrDefault(false) else false
            w || n
        }
        if (changed) {
            rev++
            Refresher.redraw(ctx)
        }
    }
    LifecycleResumeEffect(Unit) { rev++; onPauseOrDispose { } }

    zonePicker?.let { target ->
        TimeZonePickerDialog(
            title = if (target == ZonePickerTarget.PRIMARY) "Time zone" else "Second time zone",
            currentId = if (target == ZonePickerTarget.PRIMARY) prefs.primaryZone else prefs.secondZone,
            isPrimary = target == ZonePickerTarget.PRIMARY,
            onPick = { id ->
                if (target == ZonePickerTarget.PRIMARY) prefs.primaryZone = id else prefs.secondZone = id
                zonePicker = null
                restyle()
            },
            onDismiss = { zonePicker = null },
        )
    }

    if (showLocationDialog) {
        LocationPickerDialog(
            autoLocation = remember(rev) { prefs.autoLocation },
            allowed = remember(rev) { hasPerm(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) },
            onToggleAuto = { on ->
                prefs.autoLocation = on
                locStatus = ""
                if (on) {
                    if (!hasPerm(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)) {
                        locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    } else {
                        grabFreshLocation()
                    }
                    showLocationDialog = false
                } else {
                    rev++
                    refetch()
                }
            },
            onLocateNow = {
                showLocationDialog = false
                if (!hasPerm(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)) {
                    locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                } else {
                    grabFreshLocation()
                }
            },
            onPickPlace = { place ->
                prefs.city = place.name; prefs.cityLat = place.lat; prefs.cityLon = place.lon
                prefs.autoLocation = false; prefs.deviceFix = null
                locStatus = ""; showLocationDialog = false; refetch()
            },
            onDismiss = { showLocationDialog = false },
        )
    }

    Box(Modifier.fillMaxSize().background(Ui.night)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            Text("Nightshore", color = Ui.text, fontSize = 30.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)

            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(100)) },
                label = "tab",
            ) { activeTab ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (activeTab) {
                        AppTab.WIDGETS -> WidgetsTab(
                            selected = selected,
                            onSelect = { selected = it },
                            prefs = prefs,
                            rev = rev,
                            onChange = ::restyle,
                            onRev = { rev++ },
                            onOpenSecondZone = { zonePicker = ZonePickerTarget.SECOND },
                            onGoSetLocation = {
                                tab = AppTab.SETTINGS
                                showLocationDialog = true
                            },
                            onAllowCalendar = {
                                prefs.sp.edit().putBoolean("cal_asked", true).apply()
                                calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                            },
                        )
                        AppTab.SETTINGS -> SettingsTab(
                            prefs = prefs,
                            rev = rev,
                            locStatus = locStatus,
                            onOpenLocation = { showLocationDialog = true },
                            onOpenPrimaryZone = { zonePicker = ZonePickerTarget.PRIMARY },
                            onAllowCalendar = {
                                prefs.sp.edit().putBoolean("cal_asked", true).apply()
                                calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                            },
                            onRestyle = ::restyle,
                            onRefetch = ::refetch,
                            onRev = { rev++ },
                        )
                    }
                }
            }
            Spacer(Modifier.height(84.dp))
        }

        // Sleek floating 2-tab pill bar with a soft fade scrim so scrolled text never bleeds behind it
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Ui.night.copy(alpha = 0.88f), Ui.night)))
                .navigationBarsPadding()
                .padding(top = 18.dp, bottom = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Ui.card)
                    .border(1.dp, Ui.border, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppTab.entries.forEach { t ->
                    val active = t == tab
                    val fill by animateColorAsState(if (active) Ui.accent.copy(alpha = 0.16f) else Color.Transparent, tween(180), label = "tabFill")
                    val ink by animateColorAsState(if (active) Ui.accent else Ui.text2, tween(180), label = "tabInk")
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .background(fill)
                            .selectable(selected = active, role = Role.Tab) { tab = t }
                            .padding(horizontal = 26.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t.label, color = ink, fontSize = 14.sp, fontFamily = Ui.inter,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetsTab(
    selected: Entry,
    onSelect: (Entry) -> Unit,
    prefs: Prefs,
    rev: Int,
    onChange: () -> Unit,
    onRev: () -> Unit,
    onOpenSecondZone: () -> Unit,
    onGoSetLocation: () -> Unit,
    onAllowCalendar: () -> Unit,
) {
    val ctx = LocalContext.current
    var note by remember(selected) { mutableStateOf("") }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ENTRIES.forEach { e -> Chip(e.name, selected = e == selected) { onSelect(e) } }
    }

    val stageH = selected.previewHeight + 32f
    // The stage is as bright as the wallpaper, so what is seen here is what will be on the home screen.
    val day = remember(rev) { io.nightshore.widgets.data.Backdrop.light(ctx) > 0.3f }
    val skyTop = if (day) Color(0xFFDCE8F5) else Ui.night
    val skyMid = if (day) Color(0xFFC3D6EB) else lerp(Ui.night, Ui.surface, 0.55f)
    val skyBot = if (day) Color(0xFFA9C2DE) else lerp(Ui.surface, Ui.accent, 0.14f)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .background(Brush.verticalGradient(listOf(skyTop, skyMid, skyBot))),
    ) {
        val wDp = maxWidth.value - 28f
        val stars = remember { List(56) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
        if (!day) Canvas(Modifier.fillMaxWidth().height(stageH.dp)) {
            stars.forEachIndexed { idx, (x, y, s) ->
                val tint = if (idx % 9 == 0) Ui.cream else Color.White
                drawCircle(tint.copy(alpha = 0.20f + s * 0.50f), 0.6f + s * 1.9f, Offset(x * size.width, y * size.height))
            }
        }
        AnimatedContent(
            targetState = selected,
            transitionSpec = { (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f)) togetherWith fadeOut(tween(100)) },
            modifier = Modifier.fillMaxWidth().height(stageH.dp),
            contentAlignment = Alignment.Center,
            label = "preview",
        ) { entry ->
            val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, rev, entry, wDp) {
                value = withContext(Dispatchers.Default) {
                    Renderer.render(ctx, entry.kind, wDp, entry.previewHeight, static = true).bitmap.asImageBitmap()
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                bmp?.let { Image(it, contentDescription = "${entry.name} preview", modifier = Modifier.size(wDp.dp, entry.previewHeight.dp)) }
            }
        }
    }

    Card(selected.name) {
        Text(selected.about, color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter)

        // One-shot setup callouts shown ONLY while unset — disappear once configured.
        if (selected.kind == Kind.WEATHER && remember(rev) { !hasLocationConfigured(ctx, prefs) }) {
            CalloutRow("Location not set", "Set", onClick = onGoSetLocation)
        }
        if ((selected.kind == Kind.AGENDA || selected.kind == Kind.HERO) && remember(rev) { !hasPerm(ctx, Manifest.permission.READ_CALENDAR) }) {
            CalloutRow("Calendar access needed", "Allow", onClick = onAllowCalendar)
        }

        Label("Style")
        Segmented(
            listOf("Clear", "Glass", "Outline"),
            Style.entries.indexOf(remember(rev, selected) { prefs.style(selected.kind) }),
        ) {
            prefs.setStyle(selected.kind, Style.entries[it])
            onChange()
        }

        when (selected.kind) {
            Kind.WEATHER -> {
                Label("Forecast")
                Segmented(listOf("5-day", "Hourly"), if (remember(rev) { prefs.hourlyRow }) 1 else 0) {
                    prefs.hourlyRow = it == 1
                    onChange()
                }
                Label("Chart")
                Segmented(listOf("Sparkline", "Daylight arc"), Detail.entries.indexOf(remember(rev) { prefs.detail })) {
                    prefs.detail = Detail.entries[it]
                    onChange()
                }
            }
            Kind.CLOCK -> {
                val second = remember(rev) { prefs.secondZone }
                Label("Second zone")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("None", selected = second.isEmpty()) { prefs.secondZone = ""; onChange() }
                    QUICK_ZONES.forEach { (id, label) -> Chip(label, selected = id == second) { prefs.secondZone = id; onChange() } }
                    Chip("More\u2026", selected = second.isNotEmpty() && QUICK_ZONES.none { it.first == second }) {
                        onOpenSecondZone()
                    }
                }
            }
            Kind.NEWS -> {
                val count = remember(rev) { NewsRepo.load(ctx).size }
                if (count > 0) Text("$count stories \u00B7 updates every 3 h", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
                SecondaryPill("Open reader") { ctx.startActivity(NewsActivity.intent(ctx)) }
            }
            Kind.PULSE -> {
                ToggleRow("Live updates", "Every 5 s while screen is on.", remember(rev) { prefs.pulseLive }) { on ->
                    io.nightshore.widgets.widget.PulseLiveService.setEnabled(ctx, on)
                    onChange()
                }
                SecondaryPill("Open live monitor") { ctx.startActivity(PulseActivity.intent(ctx)) }
            }
            Kind.MATCHES -> {
                MatchSettings(rev, onRev)
                SecondaryPill("Open all matches") { ctx.startActivity(MatchesActivity.intent(ctx)) }
            }
            Kind.BIG -> {
                Label("Sports")
                var off by remember(rev) { mutableStateOf(BigGameRepo.off(ctx)) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sport.entries.forEach { s ->
                        Chip(s.label, selected = s !in off) {
                            off = if (s in off) off - s else off + s
                            BigGameRepo.setOff(ctx, off)
                            Refresher.scope.launch { Refresher.bigChanged(ctx.applicationContext); onRev() }
                        }
                    }
                }
                SecondaryPill("Open the full list") { ctx.startActivity(BigGamesActivity.intent(ctx)) }
            }
            Kind.TODO -> SecondaryPill("Open the list") { ctx.startActivity(TodoActivity.intent(ctx)) }
            Kind.AGENDA, Kind.HERO -> Unit
        }

        Spacer(Modifier.height(2.dp))
        PrimaryPill(selected.primaryAdd.first) {
            note = if (pin(ctx, selected.primaryAdd.second)) "" else "Long-press the home screen \u2192 Widgets \u2192 Nightshore."
        }
        selected.secondaryAdd?.let { (label, receiver) ->
            SecondaryPill(label) {
                note = if (pin(ctx, receiver)) "" else "Long-press the home screen \u2192 Widgets \u2192 Nightshore."
            }
        }
        if (note.isNotEmpty()) Text(note, color = Ui.cream, fontSize = 12.sp, fontFamily = Ui.inter)
    }
}

@Composable
private fun SettingsTab(
    prefs: Prefs,
    rev: Int,
    locStatus: String,
    onOpenLocation: () -> Unit,
    onOpenPrimaryZone: () -> Unit,
    onAllowCalendar: () -> Unit,
    onRestyle: () -> Unit,
    onRefetch: () -> Unit,
    onRev: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    Card("Location & time") {
        val summary = remember(rev) { locationSummary(ctx, prefs) }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onOpenLocation)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Location", color = Ui.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
                Text(summary, color = if (summary == "Not set") Ui.cream else Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
            }
            Text("Change", color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
        }
        if (locStatus.isNotEmpty()) Text(locStatus, color = Ui.cream, fontSize = 12.sp, fontFamily = Ui.inter)

        Label("Units")
        Segmented(listOf("\u00B0C", "\u00B0F"), if (remember(rev) { prefs.fahrenheit }) 1 else 0) {
            prefs.fahrenheit = it == 1
            onRefetch()
        }

        Label("Time zone")
        val primaryZone = remember(rev) { prefs.primaryZone }
        val modeIdx = when (primaryZone) {
            "" -> 0
            Prefs.ZONE_WEATHER -> 1
            else -> 2
        }
        Segmented(listOf("Phone", "City", "Custom"), modeIdx) { idx ->
            when (idx) {
                0 -> { prefs.primaryZone = ""; onRestyle() }
                1 -> { prefs.primaryZone = Prefs.ZONE_WEATHER; onRestyle() }
                2 -> onOpenPrimaryZone()
            }
        }
        val effectiveZone = remember(rev) { TimeFmt.displayZone(ctx) }
        val effectiveOffset = remember(rev) { formatOffset(effectiveZone.rules.getOffset(Instant.now()).totalSeconds) }
        Text(
            "${effectiveZone.id.replace('_', ' ')} ($effectiveOffset)",
            color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter,
        )
    }

    Card("Calendars") {
        if (!remember(rev) { hasPerm(ctx, Manifest.permission.READ_CALENDAR) }) {
            SecondaryPill("Allow calendar access", onClick = onAllowCalendar)
        } else {
            val calendars = remember(rev) { AgendaRepo.calendars(ctx) }
            val hidden = remember(rev) { prefs.hiddenCalendars }
            if (calendars.isEmpty()) {
                Text(
                    "No synced calendars found. For Outlook: Settings \u2192 account \u2192 Sync calendars.",
                    color = Ui.cream, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter,
                )
            }
            calendars.forEach { cal ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(cal.id !in hidden, role = Role.Checkbox) {
                            prefs.hiddenCalendars = if (cal.id in hidden) hidden - cal.id else hidden + cal.id
                            onRestyle()
                        }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = cal.id !in hidden, onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = Ui.accent, uncheckedColor = Ui.text2, checkmarkColor = Ui.night),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(cal.color)))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(cal.name, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter)
                        if (cal.account.isNotBlank()) Text(cal.account, color = Ui.text2, fontSize = 11.5.sp, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    Card("Appearance") {
        Label("Colors")
        Segmented(listOf("System", "Classic"), if (remember(rev) { prefs.matchSystem }) 0 else 1) {
            prefs.matchSystem = it == 0
            Ink.load(ctx)
            Refresher.redrawAsync(ctx)
            (ctx as? android.app.Activity)?.recreate()
        }
        var alpha by remember(rev) { mutableFloatStateOf(prefs.glassAlpha.toFloat()) }
        val auto = remember(rev) { prefs.glassAuto }
        Label("Glass opacity: ${alpha.toInt()}%" + if (auto) ", set by your wallpaper" else "")
        Slider(
            value = alpha,
            onValueChange = { alpha = it },
            onValueChangeFinished = { prefs.glassAlpha = alpha.toInt(); onRestyle() },
            valueRange = 45f..95f,
            colors = SliderDefaults.colors(thumbColor = Ui.accent, activeTrackColor = Ui.accent, inactiveTrackColor = Ui.surface),
        )
        if (!auto) SubtleAction("Let the wallpaper decide") { prefs.glassAuto = true; onRestyle() }
        ToggleRow("Living sky", "Slow rain, snow, stars, sun and aurora behind the weather. Rests between scenes and in Battery Saver.", remember(rev) { prefs.skyScenes }) { on ->
            prefs.skyScenes = on
            onRestyle()
        }
        ToggleRow("Animations", "Weather, clock & agenda (Pulse is always on).", remember(rev) { prefs.widgetMotion }) { on ->
            prefs.widgetMotion = on
            onRestyle()
        }
    }

    WallpaperCard(rev = rev, prefs = prefs, onChanged = onRev)

    Card("About") {
        val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
        val weatherAt = remember(rev) { prefs.weatherAt }
        val newsAt = remember(rev) { NewsRepo.fetchedAt(ctx) }
        val fmt = remember(rev) { TimeFmt(ctx, TimeFmt.displayZone(ctx)) }
        var refreshState by remember { mutableStateOf("") }
        var refreshing by remember { mutableStateOf(false) }

        Text("Nightshore $version \u00B7 GPL-3.0-or-later", color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
        Text("No telemetry \u00B7 no AI \u00B7 no ads \u00B7 no payments", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
        Row(Modifier.fillMaxWidth()) {
            Text("Weather (Open-Meteo)", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            Text(if (weatherAt == 0L) "Never" else fmt.time(weatherAt), color = Ui.text, fontSize = 12.sp, style = Ui.tnum)
        }
        Row(Modifier.fillMaxWidth()) {
            Text("Briefing (HuggingNews)", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            Text(if (newsAt == 0L) "Never" else fmt.time(newsAt), color = Ui.text, fontSize = 12.sp, style = Ui.tnum)
        }
        val matchesAt = remember(rev) { MatchRepo.fetchedAt(ctx) }
        Row(Modifier.fillMaxWidth()) {
            Text("Matches (ESPN, FIFA)", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            Text(if (matchesAt == 0L) "Never" else fmt.time(matchesAt), color = Ui.text, fontSize = 12.sp, style = Ui.tnum)
        }
        SecondaryPill(if (refreshing) "Refreshing\u2026" else "Refresh all") {
            if (!refreshing) {
                refreshing = true
                refreshState = ""
                scope.launch {
                    val missed = runCatching { Refresher.refresh(ctx, force = true) }.getOrDefault(listOf("anything"))
                    refreshing = false
                    refreshState = if (missed.isEmpty()) "Updated." else "Couldn\u2019t reach: ${missed.joinToString(", ")}. Showing the last copy."
                    onRev()
                }
            }
        }
        if (refreshState.isNotEmpty()) Text(refreshState, color = Ui.accent, fontSize = 12.sp, fontFamily = Ui.inter)
        if (Updates.available(ctx)) UpdateButton()
        SubtleAction("Source code on GitHub") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/MahmoudUwk/nightshore"))) }
        }
    }
}

@Composable
private fun LocationSearchBox(
    label: String,
    autoFocus: Boolean = false,
    onPickPlace: (Place) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    suspend fun runSearch(q: String) {
        val trimmed = q.trim()
        if (trimmed.length < 2) {
            results = emptyList(); status = ""; return
        }
        status = "Searching\u2026"
        val found = withContext(Dispatchers.IO) { runCatching { WeatherRepo.search(trimmed) } }
        if (query.trim() != trimmed) return
        results = found.getOrDefault(emptyList())
        status = if (found.isFailure) "Search failed." else if (results.isEmpty()) "No matches." else ""
    }

    LaunchedEffect(query) {
        delay(400L)
        if (query.trim().length >= 2) runSearch(query)
        else { results = emptyList(); status = "" }
    }
    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focus.requestFocus() }
    }

    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(label, fontFamily = Ui.inter) },
        placeholder = { Text("London or 51.50, -0.12", fontFamily = Ui.inter, color = Ui.text2, maxLines = 1) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { scope.launch { runSearch(query) } }),
        trailingIcon = if (query.isNotEmpty()) {
            {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { query = ""; results = emptyList(); status = "" },
                    contentAlignment = Alignment.Center,
                ) { Text("\u00D7", color = Ui.text2, fontSize = 20.sp, fontFamily = Ui.inter) }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ui.text, unfocusedTextColor = Ui.text, focusedBorderColor = Ui.accent, unfocusedBorderColor = Ui.border,
            focusedLabelColor = Ui.accent, unfocusedLabelColor = Ui.text2, cursorColor = Ui.accent,
        ),
        shape = RoundedCornerShape(14.dp),
    )
    if (status.isNotEmpty()) Text(status, color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
    results.forEach { place ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) {
                    results = emptyList(); query = ""; status = ""; onPickPlace(place)
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(place.name, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.Medium)
            Text(place.detail, color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
        }
    }
}

@Composable
private fun LocationPickerDialog(
    autoLocation: Boolean,
    allowed: Boolean,
    onToggleAuto: (Boolean) -> Unit,
    onLocateNow: () -> Unit,
    onPickPlace: (Place) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Ui.sheet)
                .border(1.dp, Ui.border, RoundedCornerShape(26.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Location", color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
                HeaderAction("Close", onClick = onDismiss)
            }
            LocationSearchBox(label = "Search city or lat, lon", autoFocus = true, onPickPlace = onPickPlace)
            ToggleRow("Use phone location", if (allowed) "Approximate fix on demand." else "Needs location permission.", autoLocation, onChange = onToggleAuto)
            SecondaryPill(if (autoLocation && allowed) "Locate now" else "Use phone location", onClick = onLocateNow)
        }
    }
}

@Composable
private fun TimeZonePickerDialog(
    title: String,
    currentId: String,
    isPrimary: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val zones by produceState<List<ZoneOption>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.Default) { allZones() }
    }
    var search by remember { mutableStateOf("") }
    val timePattern = remember(ctx) {
        if (android.text.format.DateFormat.is24HourFormat(ctx)) DateTimeFormatter.ofPattern("H:mm")
        else DateTimeFormatter.ofPattern("h:mm a")
    }
    val now = remember { Instant.now() }
    val filtered = remember(search, zones) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) zones
        else zones.filter {
            it.city.lowercase().contains(q) || it.region.lowercase().contains(q) ||
                it.id.lowercase().contains(q) || it.offsetLabel.lowercase().contains(q)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.78f)
                .clip(RoundedCornerShape(26.dp))
                .background(Ui.sheet)
                .border(1.dp, Ui.border, RoundedCornerShape(26.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
                HeaderAction("Close", onClick = onDismiss)
            }
            OutlinedTextField(
                value = search, onValueChange = { search = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search city, region, or UTC offset", fontFamily = Ui.inter, color = Ui.text2) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Ui.text, unfocusedTextColor = Ui.text, focusedBorderColor = Ui.accent, unfocusedBorderColor = Ui.border, cursorColor = Ui.accent,
                ),
                shape = RoundedCornerShape(14.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPrimary) {
                    Chip("Phone", selected = currentId == "") { onPick("") }
                    Chip("Weather city", selected = currentId == Prefs.ZONE_WEATHER) { onPick(Prefs.ZONE_WEATHER) }
                } else {
                    Chip("None", selected = currentId == "") { onPick("") }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(filtered, key = { it.id }) { z ->
                    val selected = z.id == currentId
                    val localNow = remember(z.id) { now.atZone(ZoneId.of(z.id)).format(timePattern) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Ui.accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable(role = Role.Button) { onPick(z.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(z.city, color = if (selected) Ui.accent else Ui.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
                            Text("${z.region} \u00B7 ${z.offsetLabel}", color = Ui.text2, fontSize = 12.sp, style = Ui.tnum)
                        }
                        Text(localNow, color = if (selected) Ui.accent else Ui.text2, fontSize = 13.sp, style = Ui.tnum)
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperCard(rev: Int, prefs: Prefs, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by rememberSaveable { mutableStateOf<Uri?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var galleryNote by remember { mutableStateOf("") }
    var playNote by remember { mutableStateOf("") }
    val hasVideo = remember(rev) { WallpaperHelper.hasVideo(ctx) }
    val summary = remember(rev) { prefs.sp.getString("wp_summary", "") ?: "" }
    val activeLive = remember(rev) { WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName }
    val preparing by WallpaperHelper.preparing.collectAsState()
    val working = busy || preparing != null
    val bothWays = remember(rev, preparing == null) { WallpaperHelper.bothWays(ctx) }
    val ready = remember(rev, preparing == null) { WallpaperHelper.isReady(ctx) }
    val speed = remember(rev) { WallpaperHelper.speed(ctx) }
    val view = LocalView.current
    DisposableEffect(preparing != null) {
        view.keepScreenOn = preparing != null
        onDispose { view.keepScreenOn = false }
    }

    fun openLivePicker() {
        runCatching {
            ctx.startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(ctx, CustomVideoWallpaper::class.java)),
            )
        }.onFailure { status = "Live wallpapers aren\u2019t supported on this device." }
    }

    suspend fun prepare() {
        playNote = ""
        WallpaperHelper.prepare(ctx).onFailure { playNote = it.message.orEmpty() }
        onChanged()
    }

    /** A new video is saved: make it play as chosen, then offer to set it. */
    suspend fun finishVideo() {
        status = ""
        busy = false
        onChanged()
        prepare()
        openLivePicker()
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = ""
        scope.launch {
            if (withContext(Dispatchers.IO) { WallpaperHelper.isVideo(ctx, uri) }) {
                status = "Reading the video\u2026"
                withContext(Dispatchers.IO) { WallpaperHelper.importVideo(ctx, uri) }.fold(
                    onSuccess = { finishVideo() },
                    onFailure = { status = it.message ?: "Couldn\u2019t use this video." },
                )
            } else image = uri
            busy = false
        }
    }

    image?.let { uri ->
        ImageTargetDialog(onDismiss = { image = null }) { flags ->
            image = null
            busy = true
            status = "Setting the image\u2026"
            scope.launch {
                val res = withContext(Dispatchers.IO) { WallpaperHelper.setImage(ctx, uri, flags) }
                busy = false
                status = res.fold(onSuccess = { "Wallpaper updated." }, onFailure = { it.message ?: "Couldn\u2019t set this image." })
                onChanged()
            }
        }
    }

    Card("Wallpaper") {
        Label("Nightshore live wallpapers")
        Gallery(working, downloading?.let { (id, p) -> id to (preparing?.let { "Preparing ${(it * 100).toInt()}%" } ?: "Downloading $p%") }, galleryNote) { item ->
            busy = true
            galleryNote = ""
            downloading = item.id to 0
            scope.launch {
                val res = WallpaperGallery.download(ctx, item) { p -> downloading = item.id to (p * 100).toInt() }
                res.fold(
                    onSuccess = { finishVideo() },
                    onFailure = { galleryNote = it.message?.takeIf { m -> m.startsWith("The download") } ?: "Couldn\u2019t download it. Check your connection and try again." },
                )
                busy = false
                downloading = null
            }
        }

        Spacer(Modifier.height(2.dp))
        Label("From your phone")
        SecondaryPill("Choose image or video", enabled = !working) {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
        if (status.isNotEmpty()) Text(status, color = Ui.cream, fontSize = 12.sp, fontFamily = Ui.inter)

        if (hasVideo) {
            Spacer(Modifier.height(2.dp))
            Label("Saved video")
            Text(
                (if (activeLive) "Active \u00B7 " else "") + summary.ifBlank { "Video ready" },
                color = Ui.accent, fontSize = 12.sp, fontFamily = Ui.inter,
            )
            ToggleRow("Play back and forth", "Forward, then backward, so the loop never jumps.", bothWays, enabled = !busy) { on ->
                WallpaperHelper.setBothWays(ctx, on)
                onChanged()
                scope.launch { prepare() }
            }
            Label("Speed")
            Segmented(WallpaperHelper.SPEEDS.map { "${it.toString().removeSuffix(".0")}\u00D7" }, WallpaperHelper.SPEEDS.indexOf(speed), enabled = !busy) {
                WallpaperHelper.setSpeed(ctx, WallpaperHelper.SPEEDS[it])
                onChanged()
                scope.launch { prepare() }
            }
            if (playNote.isNotEmpty()) Text(playNote, color = Ui.cream, fontSize = 12.sp, fontFamily = Ui.inter)
            else if (!ready && !working) Text("Not finished preparing. Tap Apply to continue.", color = Ui.cream, fontSize = 12.sp, fontFamily = Ui.inter)
            PrimaryPill(preparing?.let { "Preparing ${(it * 100).toInt()}%" } ?: "Apply", enabled = !working) {
                scope.launch {
                    if (!ready) prepare()
                    openLivePicker()
                }
            }
            SubtleAction("Remove saved video", enabled = !working) {
                WallpaperHelper.clearVideo(ctx)
                status = "Video removed."
                onChanged()
            }
        }
    }
}

/** Where a picture goes. For a live wallpaper, Android asks this itself. */
@Composable
private fun ImageTargetDialog(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ui.sheet).border(1.dp, Ui.border, RoundedCornerShape(26.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Set this image on", color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
            Spacer(Modifier.height(2.dp))
            SecondaryPill("Home screen") { onPick(WallpaperManager.FLAG_SYSTEM) }
            SecondaryPill("Lock screen") { onPick(WallpaperManager.FLAG_LOCK) }
            SecondaryPill("Both") { onPick(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK) }
            SubtleAction("Cancel", onClick = onDismiss)
        }
    }
}

/** Free wallpapers to download. The list is only asked for once this is opened. */
@Composable
private fun Gallery(busy: Boolean, progress: Pair<String, String>?, note: String, onPick: (GalleryItem) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var failed by remember { mutableStateOf(false) }
    if (!open) {
        SecondaryPill("Browse") { open = true }
        return
    }
    LaunchedEffect(failed) { if (items == null && !failed) WallpaperGallery.list().fold({ items = it }, { failed = true }) }
    val list = items
    when {
        failed -> {
            Text("Couldn\u2019t load the wallpapers.", color = Ui.cream, fontSize = 12.5.sp, fontFamily = Ui.inter)
            SecondaryPill("Try again") { failed = false }
        }
        list == null -> Text("Loading\u2026", color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
        list.isEmpty() -> Text("Nothing here yet.", color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
        else -> {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                list.forEach { item ->
                    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, item.id) { value = WallpaperGallery.preview(item)?.asImageBitmap() }
                    Column(
                        Modifier
                            .width(132.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Download and set") { onPick(item) },
                    ) {
                        Box(Modifier.fillMaxWidth().height(234.dp).clip(RoundedCornerShape(18.dp)).background(Ui.surface)) {
                            picture?.let {
                                Image(it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Text(item.title, color = Ui.text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                        Text(
                            if (progress?.first == item.id) progress.second else "Download \u00B7 ${"%.1f".format(item.bytes / 1_000_000f)} MB", color = Ui.accent, fontSize = 12.sp, fontFamily = Ui.inter,
                            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                        )
                    }
                }
            }
            if (note.isNotEmpty()) Text(note, color = Ui.cream, fontSize = 12.5.sp, fontFamily = Ui.inter)
            Text("Made with AI (Google Veo). Free to use and share. Replaces your saved video.", color = Ui.text2, fontSize = 11.5.sp, lineHeight = 16.sp, fontFamily = Ui.inter)
        }
    }
}

/** Looks for a new version when tapped, and asks before opening its download. */
@Composable
private fun UpdateButton() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf<Updates.Release?>(null) }
    SecondaryPill(if (checking) "Checking\u2026" else "Check for updates") {
        if (!checking) {
            checking = true
            note = ""
            scope.launch {
                Updates.find().fold(
                    { offer = it; note = if (it == null) "You have the latest version." else "Nightshore ${it.version} is available." },
                    { note = "Couldn\u2019t check. Try again when you\u2019re online." },
                )
                checking = false
            }
        }
    }
    if (note.isNotEmpty()) Text(note, color = Ui.accent, fontSize = 12.sp, fontFamily = Ui.inter)
    offer?.let { release ->
        Dialog(onDismissRequest = { offer = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ui.sheet).border(1.dp, Ui.border, RoundedCornerShape(26.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Update to Nightshore ${release.version}?", color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                Text(
                    "You have ${BuildConfig.VERSION_NAME}. Your browser downloads the new version from GitHub. Open the file to install it over this one; your widgets and settings stay.",
                    color = Ui.text2, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { SecondaryPill("Not now") { offer = null } }
                    Box(Modifier.weight(1f)) {
                        PrimaryPill("Update") {
                            offer = null
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.download))) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ui.card).border(1.dp, Ui.border, RoundedCornerShape(22.dp))
            .animateContentSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Ui.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
        content()
    }
}

@Composable
private fun CalloutRow(message: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Ui.cream.copy(alpha = 0.10f))
            .border(1.dp, Ui.cream.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = Ui.cream, fontSize = 13.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
        Text(action, color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, modifier = Modifier.padding(top = 2.dp))
}

@Composable
internal fun Segmented(options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().dimUnless(enabled).clip(RoundedCornerShape(14.dp)).background(Ui.night).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val fill by animateColorAsState(if (on) Ui.surface else Color.Transparent, tween(180), label = "segment")
            val ink by animateColorAsState(if (on) Ui.accent else Ui.text2, tween(180), label = "segmentText")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(fill)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton) { onSelect(i) }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = ink, fontSize = 13.sp, fontFamily = Ui.inter,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ToggleRow(title: String, sub: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().dimUnless(enabled).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.Medium)
            Text(sub, color = Ui.text2, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = Ui.inter)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedThumbColor = Ui.night, checkedTrackColor = Ui.accent, uncheckedThumbColor = Ui.text2,
                uncheckedTrackColor = Ui.night, uncheckedBorderColor = Ui.border),
        )
    }
}

@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Ui.accent.copy(alpha = 0.16f) else Color.Transparent, tween(180), label = "chip")
    val ink by animateColorAsState(if (selected) Ui.accent else Ui.text2, tween(180), label = "chipText")
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(fill)
            .border(1.dp, if (selected) Ui.accent.copy(alpha = 0.5f) else Ui.border, RoundedCornerShape(50))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = ink, fontSize = 13.sp, fontFamily = Ui.inter, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
}

private fun Modifier.dimUnless(enabled: Boolean) = if (enabled) this else alpha(0.4f)

@Composable
private fun PrimaryPill(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .dimUnless(enabled)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(Ui.accent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Ui.night, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
internal fun SecondaryPill(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .dimUnless(enabled)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(Ui.accent.copy(alpha = 0.12f))
            .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Ui.accent, fontSize = 13.5.sp, fontFamily = Ui.inter, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
internal fun SubtleAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .dimUnless(enabled)
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter, fontWeight = FontWeight.Medium) }
}

@Composable
internal fun HeaderAction(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Ui.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }
}
