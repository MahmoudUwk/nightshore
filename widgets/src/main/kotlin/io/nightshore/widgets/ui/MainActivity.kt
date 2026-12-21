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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.nightshore.widgets.R
import io.nightshore.widgets.data.AgendaRepo
import io.nightshore.widgets.data.Detail
import io.nightshore.widgets.data.Kind
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Place
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.wallpaper.CustomVideoWallpaper
import io.nightshore.widgets.wallpaper.WallpaperHelper
import io.nightshore.widgets.widget.AgendaReceiver
import io.nightshore.widgets.widget.ClockReceiver
import io.nightshore.widgets.widget.HeroReceiver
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
    // Read from the shared palette each time, so the screens follow the system colours like the widgets do.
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

class MainActivity : ComponentActivity() {
    private var openLocationToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ink.load(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Ink.NIGHT))
        Refresher.schedule(this)
        if (intent?.data?.getQueryParameter("focus") == "location") openLocationToken++
        setContent { Settings(openLocationToken) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data?.getQueryParameter("focus") == "location") openLocationToken++
    }
}

/** A widget as the launcher offers it: what to call it here, and which launcher entries add it. */
private class Entry(val kind: Kind, val name: String, val about: String, val previewHeight: Float, val add: List<Pair<String, Class<*>>>)

private val ENTRIES = listOf(
    Entry(Kind.WEATHER, "Weather", "Current conditions with a 5-day or hourly row. Expand it taller to automatically reveal a live clock and date header.", 235f,
        listOf("Add full size" to WeatherReceiver::class.java, "Add one-row strip" to WeatherStripReceiver::class.java)),
    Entry(Kind.PULSE, "System Pulse", "Live battery, power, temperature, RAM and per-core CPU frequency. Tap to open the live monitor.", 166f,
        listOf("Add to home screen" to PulseReceiver::class.java)),
    Entry(Kind.NEWS, "AI briefing", "Headlines from the HuggingNews Atom feed (just a feed reader). Tap any story to read inside the app.", 225f,
        listOf("Add to home screen" to NewsReceiver::class.java)),
    Entry(Kind.AGENDA, "Agenda", "Next-up countdown and upcoming events from Android\u2019s calendar store. Fills extra height with the rest of the week.", 166f,
        listOf("Add to home screen" to AgendaReceiver::class.java)),
    Entry(Kind.HERO, "Dashboard", "Weather on the left, your next events on the right.", 166f,
        listOf("Add to home screen" to HeroReceiver::class.java)),
    Entry(Kind.CLOCK, "Clock", "Time, date, day-progress hairline and an optional second time zone.", 80f,
        listOf("Add to home screen" to ClockReceiver::class.java)),
)

private val QUICK_ZONES = listOf(
    "UTC" to "UTC",
    "Europe/London" to "London",
    "Europe/Paris" to "Paris",
    "Africa/Cairo" to "Cairo",
    "Asia/Riyadh" to "Riyadh",
    "Asia/Dubai" to "Dubai",
    "Asia/Kolkata" to "India",
    "Asia/Tokyo" to "Tokyo",
    "Australia/Sydney" to "Sydney",
    "America/Los_Angeles" to "Los Angeles",
    "America/Chicago" to "Chicago",
    "America/New_York" to "New York",
    "Asia/Singapore" to "Singapore",
)

private val CANONICAL_PREFIXES = setOf("Africa", "America", "Antarctica", "Arctic", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")

private data class ZoneOption(val id: String, val city: String, val region: String, val offsetLabel: String, val offsetSec: Int)

private fun zoneLabel(id: String): String = when (id) {
    "" -> "Phone default"
    Prefs.ZONE_WEATHER -> "Weather city"
    else -> id.substringAfterLast('/').replace('_', ' ')
}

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

private fun pin(ctx: Context, receiver: Class<*>): Boolean {
    val manager = AppWidgetManager.getInstance(ctx)
    if (!manager.isRequestPinAppWidgetSupported) return false
    return manager.requestPinAppWidget(ComponentName(ctx, receiver), null, null)
}

private enum class ZonePickerTarget { PRIMARY, SECOND }

@Composable
private fun Settings(openLocationToken: Int) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    // Settings live in SharedPreferences; bumping `rev` makes this screen and the live preview re-read them.
    var rev by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(ENTRIES.first()) }
    var note by remember { mutableStateOf("") }
    var locStatus by remember { mutableStateOf("") }
    var zonePicker by remember { mutableStateOf<ZonePickerTarget?>(null) }
    var showLocationDialog by remember { mutableStateOf(openLocationToken > 0) }
    LaunchedEffect(openLocationToken) { if (openLocationToken > 0) showLocationDialog = true }

    fun restyle() { rev++; Refresher.redrawAsync(ctx) }
    fun refetch() {
        rev++
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { WeatherRepo.refresh(ctx, 0L) } }
            rev++
            Refresher.redraw(ctx)
        }
    }
    fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun grabFreshLocation() {
        locStatus = "Checking phone location\u2026"
        WeatherRepo.requestFreshFix(ctx) { ok ->
            if (ok) {
                locStatus = ""
                refetch()
            } else {
                locStatus = "No location fix yet. Turn on Location or search a city below."
                rev++
            }
        }
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) grabFreshLocation()
        else {
            locStatus = "Location permission denied. Search and pick any city below instead."
            rev++
        }
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { restyle() }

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
    // Coming back from the wallpaper picker or a permission screen: show the new state.
    LifecycleResumeEffect(Unit) { rev++; onPauseOrDispose { } }

    zonePicker?.let { target ->
        TimeZonePickerDialog(
            title = if (target == ZonePickerTarget.PRIMARY) "Primary time zone" else "Second time zone",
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
            currentLabel = when {
                prefs.autoLocation && has(Manifest.permission.ACCESS_COARSE_LOCATION) && prefs.deviceFix != null -> prefs.deviceFix!!.third
                prefs.hasCity -> prefs.city
                else -> "Not set yet"
            },
            onPickPlace = { place ->
                prefs.city = place.name; prefs.cityLat = place.lat; prefs.cityLon = place.lon
                prefs.autoLocation = false; prefs.deviceFix = null
                locStatus = ""; showLocationDialog = false; refetch()
            },
            onUseDevice = {
                prefs.autoLocation = true; locStatus = ""
                showLocationDialog = false
                if (!has(Manifest.permission.ACCESS_COARSE_LOCATION)) locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                else grabFreshLocation()
            },
            onDismiss = { showLocationDialog = false },
        )
    }

    Column(
        Modifier.fillMaxSize().background(Ui.night).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(6.dp))
        Text("Nightshore", color = Ui.text, fontSize = 30.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)

        // ── pick a widget, see it live, set it up
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ENTRIES.forEach { e -> Chip(e.name, selected = e == selected) { selected = e; note = "" } }
        }

        val stageH = (selected.previewHeight + 40f).coerceAtLeast(210f)
        BoxWithConstraints(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                .background(Brush.verticalGradient(listOf(Color(0xFF070B16), Color(0xFF16233C), Color(0xFF2A3A55))))
                .clickable(enabled = selected.kind == Kind.WEATHER) { showLocationDialog = true },
        ) {
            val wDp = maxWidth.value - 28f
            val stars = remember { List(80) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
            Canvas(Modifier.fillMaxWidth().height(stageH.dp)) {
                stars.forEachIndexed { idx, (x, y, s) ->
                    val tint = if (idx % 9 == 0) Ui.cream else Color.White
                    drawCircle(tint.copy(alpha = 0.22f + s * 0.58f), 0.6f + s * 2.0f, Offset(x * size.width, y * size.height))
                }
            }
            AnimatedContent(
                targetState = selected,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f)) togetherWith fadeOut(tween(110)) },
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
            Text(selected.about, color = Ui.text2, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter)
            Label("Look")
            Segmented(Style.entries.map { it.label }, Style.entries.indexOf(remember(rev, selected) { prefs.style(selected.kind) })) {
                prefs.setStyle(selected.kind, Style.entries[it]); restyle()
            }
            KindOptions(
                selected.kind, prefs, rev, onChange = ::restyle,
                onOpenZonePicker = { zonePicker = it },
                onOpenLocationPicker = { showLocationDialog = true },
            )
            selected.add.forEach { (label, receiver) ->
                PillButton(label) { note = if (pin(ctx, receiver)) "" else "Your launcher can\u2019t add it from here. Long-press the home screen, then Widgets \u203A Nightshore." }
            }
            if (note.isNotEmpty()) Text(note, color = Ui.cream, fontSize = 12.5.sp, fontFamily = Ui.inter)
        }

        Card("Location, time zone & units") {
            val auto = remember(rev) { prefs.autoLocation }
            val allowed = remember(rev) { has(Manifest.permission.ACCESS_COARSE_LOCATION) }
            val currentCity = remember(rev) { prefs.city }
            val hasCity = remember(rev) { prefs.hasCity }
            val fixName = remember(rev) { prefs.deviceFix?.third }
            val activeLabel = when {
                auto && allowed && !fixName.isNullOrBlank() -> fixName
                hasCity -> currentCity
                else -> "Not set yet"
            }

            if (!hasCity && !(auto && allowed && !fixName.isNullOrBlank())) {
                Text(
                    "Choose a city below or allow approximate location so Weather can load your forecast.",
                    color = Ui.cream, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter,
                )
            }

            ToggleRow(
                "Follow my location",
                when {
                    !auto -> if (hasCity) "Off. Weather uses $currentCity." else "Off. Search and pick a city below."
                    !allowed -> "Approximate location is not allowed yet. Allow it below or pick a city."
                    fixName != null -> "Active: $fixName (approximate location, no background GPS)."
                    else -> "Enabled. Tap below to grab a one-shot approximate fix, or pick a city."
                },
                auto,
            ) { on ->
                prefs.autoLocation = on
                locStatus = ""
                if (on) {
                    if (!allowed) locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    else grabFreshLocation()
                } else {
                    rev++
                    refetch()
                }
            }
            if (auto && !allowed) {
                PillButton("Allow approximate location") { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
            } else if (auto && allowed) {
                PillButton("Update current location now") { grabFreshLocation() }
            }
            if (locStatus.isNotEmpty()) Text(locStatus, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)

            LocationSearchBox(
                label = "Search city or lat, lon (current: $activeLabel)",
                onPickPlace = { place ->
                    prefs.city = place.name; prefs.cityLat = place.lat; prefs.cityLon = place.lon
                    prefs.autoLocation = false; prefs.deviceFix = null
                    locStatus = ""; refetch()
                },
            )

            Label("Time zone (for clock, weather, agenda & timestamps)")
            val primaryZone = remember(rev) { prefs.primaryZone }
            val modeIdx = when (primaryZone) {
                "" -> 0
                Prefs.ZONE_WEATHER -> 1
                else -> 2
            }
            Segmented(listOf("Phone", "Weather city", "Custom"), modeIdx) { idx ->
                when (idx) {
                    0 -> { prefs.primaryZone = ""; restyle() }
                    1 -> { prefs.primaryZone = Prefs.ZONE_WEATHER; restyle() }
                    2 -> zonePicker = ZonePickerTarget.PRIMARY
                }
            }
            val effectiveZone = remember(rev) { TimeFmt.displayZone(ctx) }
            val effectiveOffset = remember(rev) { formatOffset(effectiveZone.rules.getOffset(Instant.now()).totalSeconds) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Active: ${effectiveZone.id.replace('_', ' ')} ($effectiveOffset)",
                    color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f),
                )
                Text(
                    "Choose\u2026", color = Ui.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { zonePicker = ZonePickerTarget.PRIMARY }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Label("Temperature")
            Segmented(listOf("\u00B0C", "\u00B0F"), if (remember(rev) { prefs.fahrenheit }) 1 else 0) { prefs.fahrenheit = it == 1; refetch() }
        }

        Card("Calendars") {
            Text(
                "Reads Android\u2019s local calendar store only. For Outlook, open Outlook \u2192 Settings \u2192 your account \u2192 enable \u201CSync calendars\u201D.",
                color = Ui.text2, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = Ui.inter,
            )
            if (!remember(rev) { has(Manifest.permission.READ_CALENDAR) }) {
                PillButton("Allow calendar access") { calendarPermission.launch(Manifest.permission.READ_CALENDAR) }
            } else {
                val calendars = remember(rev) { AgendaRepo.calendars(ctx) }
                val hidden = remember(rev) { prefs.hiddenCalendars }
                if (calendars.isEmpty()) Text("No synced calendars found yet. Enable \u201CSync calendars\u201D in Outlook or another syncing calendar app, then return.",
                    color = Ui.cream, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter)
                calendars.forEach { cal ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(cal.id !in hidden, role = Role.Checkbox) {
                            prefs.hiddenCalendars = if (cal.id in hidden) hidden - cal.id else hidden + cal.id
                            restyle()
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = cal.id !in hidden, onCheckedChange = null, modifier = Modifier.padding(10.dp),
                            colors = CheckboxDefaults.colors(checkedColor = Ui.accent, uncheckedColor = Ui.text2, checkmarkColor = Ui.night),
                        )
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(cal.color)))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(cal.name, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter)
                            Text(cal.account, color = Ui.text2, fontSize = 11.5.sp, fontFamily = Ui.inter, maxLines = 1)
                        }
                    }
                }
            }
        }

        Card("Appearance") {
            Label("Colors")
            Segmented(listOf("Match system", "Nightshore blue"), if (remember(rev) { prefs.matchSystem }) 0 else 1) {
                prefs.matchSystem = it == 0
                Ink.load(ctx)
                Refresher.redrawAsync(ctx)
                (ctx as? android.app.Activity)?.recreate()
            }
            val alpha = remember(rev) { prefs.glassAlpha }
            Label("Frosted glass opacity: $alpha%")
            Slider(
                value = alpha.toFloat(), onValueChange = { prefs.glassAlpha = it.toInt(); restyle() }, valueRange = 45f..60f,
                colors = SliderDefaults.colors(thumbColor = Ui.accent, activeTrackColor = Ui.accent, inactiveTrackColor = Ui.surface),
            )
            ToggleRow(
                "Widget animations",
                "Subtle pulsing dots, twinkling weather icons, and charging shimmer. Off by default to keep Launcher CPU & GPU near zero.",
                remember(rev) { prefs.widgetMotion },
            ) { on ->
                prefs.widgetMotion = on
                restyle()
            }
        }

        WallpaperCard(rev = rev, prefs = prefs, onChanged = { rev++ })

        Card("About") {
            val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            val weatherAt = remember(rev) { prefs.weatherAt }
            val newsAt = remember(rev) { NewsRepo.fetchedAt(ctx) }
            val fmt = remember(rev) { TimeFmt(ctx, TimeFmt.displayZone(ctx)) }
            Text("Nightshore $version  \u00B7  GPL-3.0-or-later", color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.Medium)
            Text(
                "Lightweight, standalone widget suite. No telemetry, no AI, no ads, no accounts, and no payments.\n" +
                    "Queries two public services (three URLs): api.open-meteo.com & geocoding-api.open-meteo.com (last weather fetch ${if (weatherAt == 0L) "never" else fmt.time(weatherAt)}), " +
                    "and huggingnews.com/feed.xml (only when AI briefing is placed, last fetch ${if (newsAt == 0L) "never" else fmt.time(newsAt)}).\n" +
                    "Follow my location uses Android\u2019s built-in Geocoder to name the city. System Pulse runs locally; Calendar reads Android\u2019s local store.",
                color = Ui.text2, fontSize = 12.5.sp, lineHeight = 18.sp, fontFamily = Ui.inter,
            )
            PillButton("Refresh everything now") {
                scope.launch {
                    Refresher.refresh(ctx, force = true)
                    rev++
                }
            }
            Text(
                "Source code on GitHub",
                color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/MahmoudUwk/nightshore"))) }
                    }
                    .padding(vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** The settings that belong to one kind of widget. */
@Composable
private fun ColumnScope.KindOptions(
    kind: Kind, prefs: Prefs, rev: Int, onChange: () -> Unit,
    onOpenZonePicker: (ZonePickerTarget) -> Unit, onOpenLocationPicker: () -> Unit,
) {
    val ctx = LocalContext.current
    if (kind == Kind.WEATHER) {
        val locText = remember(rev) {
            when {
                prefs.autoLocation && prefs.deviceFix != null -> prefs.deviceFix!!.third
                prefs.hasCity -> prefs.city
                else -> "Not set yet"
            }
        }
        val unitText = if (remember(rev) { prefs.fahrenheit }) "\u00B0F" else "\u00B0C"
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Location: $locText ($unitText)", color = if (locText == "Not set yet") Ui.cream else Ui.text2,
                fontSize = 12.5.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            Text(
                if (locText == "Not set yet") "Set location" else "Change",
                color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onOpenLocationPicker)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Label("Forecast row (tapping the row on the widget flips it too)")
        Segmented(listOf("5-day", "Hourly"), if (remember(rev) { prefs.hourlyRow }) 1 else 0) { prefs.hourlyRow = it == 1; onChange() }
        Label("Chart on the full-size widget")
        Segmented(Detail.entries.map { it.label }, Detail.entries.indexOf(remember(rev) { prefs.detail })) { prefs.detail = Detail.entries[it]; onChange() }
    }
    if (kind == Kind.CLOCK) {
        val primary = remember(rev) { prefs.primaryZone }
        val second = remember(rev) { prefs.secondZone }
        Label("Primary time zone")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(zoneLabel(primary), color = Ui.text, fontSize = 13.5.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            Text(
                "Change\u2026", color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { onOpenZonePicker(ZonePickerTarget.PRIMARY) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Label("Second time zone")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("None", selected = second.isEmpty()) { prefs.secondZone = ""; onChange() }
            QUICK_ZONES.forEach { (id, label) -> Chip(label, selected = id == second) { prefs.secondZone = id; onChange() } }
            Chip("More\u2026", selected = second.isNotEmpty() && QUICK_ZONES.none { it.first == second }) {
                onOpenZonePicker(ZonePickerTarget.SECOND)
            }
        }
    }
    if (kind == Kind.NEWS) {
        val count = remember(rev) { NewsRepo.load(ctx).size }
        Text(if (count == 0) "No stories loaded yet." else "$count stories loaded. New ones are fetched every 3 hours while the widget is placed.",
            color = Ui.text2, fontSize = 12.5.sp, lineHeight = 18.sp, fontFamily = Ui.inter)
        PillButton("Read the news") { ctx.startActivity(NewsActivity.intent(ctx)) }
    }
    if (kind == Kind.PULSE) {
        Text("Tracks battery, wattage, temperature, RAM and per-core CPU frequencies right on your device, with zero extra permissions.",
            color = Ui.text2, fontSize = 12.5.sp, lineHeight = 18.sp, fontFamily = Ui.inter)
        PillButton("Open live monitor") { ctx.startActivity(PulseActivity.intent(ctx)) }
    }
    if (kind == Kind.AGENDA || kind == Kind.HERO) {
        Text("Shows the calendars ticked under Calendars below.",
            color = Ui.text2, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter)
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
        status = if (found.isFailure) "Search failed. Check the connection and try again." else if (results.isEmpty()) "No place by that name." else ""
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
        trailingIcon = {
            Text("Search", color = Ui.accent, fontSize = 13.sp, fontFamily = Ui.inter,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { scope.launch { runSearch(query) } }.padding(12.dp))
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ui.text, unfocusedTextColor = Ui.text, focusedBorderColor = Ui.accent, unfocusedBorderColor = Ui.border,
            focusedLabelColor = Ui.accent, unfocusedLabelColor = Ui.text2, cursorColor = Ui.accent,
        ),
        shape = RoundedCornerShape(14.dp),
    )
    if (status.isNotEmpty()) Text(status, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
    results.forEach { place ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                results = emptyList(); query = ""; status = ""; onPickPlace(place)
            }.padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(place.name, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.Medium)
            Text(place.detail, color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
        }
    }
}

@Composable
private fun LocationPickerDialog(
    currentLabel: String,
    onPickPlace: (Place) -> Unit,
    onUseDevice: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(26.dp))
                .background(Ui.sheet)
                .border(1.dp, Ui.border, RoundedCornerShape(26.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Set weather location", color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
                Text(
                    "Close", color = Ui.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onDismiss).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Text("Type a city, town, or latitude, longitude — or use your phone\u2019s approximate location.",
                color = Ui.text2, fontSize = 12.5.sp, lineHeight = 17.sp, fontFamily = Ui.inter)
            LocationSearchBox(label = "City or lat, lon ($currentLabel)", autoFocus = true, onPickPlace = onPickPlace)
            PillButton("Use approximate phone location", onClick = onUseDevice)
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
    val zones = remember { allZones() }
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
                Text(
                    "Close", color = Ui.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onDismiss).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            OutlinedTextField(
                value = search, onValueChange = { search = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search city, region, or UTC offset\u2026", fontFamily = Ui.inter, color = Ui.text2) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Ui.text, unfocusedTextColor = Ui.text, focusedBorderColor = Ui.accent, unfocusedBorderColor = Ui.border, cursorColor = Ui.accent,
                ),
                shape = RoundedCornerShape(14.dp),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPrimary) {
                    Chip("Follow phone", selected = currentId == "") { onPick("") }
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
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Ui.accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable(role = Role.Button) { onPick(z.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(z.city, color = if (selected) Ui.accent else Ui.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
                            Text("${z.region}  \u00B7  ${z.offsetLabel}", color = Ui.text2, fontSize = 12.sp, style = Ui.tnum)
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
    var targetIdx by remember { mutableIntStateOf(2) } // 0 = Home, 1 = Lock, 2 = Both
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val hasVideo = remember(rev) { WallpaperHelper.hasVideo(ctx) }
    val summary = remember(rev) { prefs.sp.getString("wp_summary", "") ?: "" }
    val activeLive = remember(rev) { WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName }

    fun openLivePicker() {
        runCatching {
            ctx.startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(ctx, CustomVideoWallpaper::class.java)),
            )
        }.onFailure { status = "Your device doesn\u2019t support live wallpapers." }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Setting image wallpaper\u2026"
        val flags = when (targetIdx) {
            0 -> WallpaperManager.FLAG_SYSTEM
            1 -> WallpaperManager.FLAG_LOCK
            else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) { WallpaperHelper.setImage(ctx, uri, flags) }
            busy = false
            status = res.fold(
                onSuccess = { "Wallpaper updated." },
                onFailure = { it.message ?: "Couldn\u2019t set that image." },
            )
            onChanged()
        }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Stripping audio and saving video\u2026"
        scope.launch {
            val res = withContext(Dispatchers.IO) { WallpaperHelper.importVideo(ctx, uri) }
            busy = false
            res.fold(
                onSuccess = { info ->
                    status = if (info.audioStripped) "Audio removed. Tap Preview to apply." else "Saved silent video. Tap Preview to apply."
                    onChanged()
                    openLivePicker()
                },
                onFailure = {
                    status = it.message ?: "Couldn\u2019t use that video."
                },
            )
        }
    }

    Card("Wallpaper") {
        Text(
            "Set any image (\u226425 MB) or video (\u2264100 MB, \u226460 s) using Android\u2019s photo picker \u2014 no storage permissions needed. " +
                "Audio is always stripped from videos so nothing runs idly, and playback stops whenever the home screen is hidden.",
            color = Ui.text2, fontSize = 12.5.sp, lineHeight = 18.sp, fontFamily = Ui.inter,
        )
        Label("Apply image to")
        Segmented(listOf("Home", "Lock", "Both"), targetIdx) { targetIdx = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                PillButton("Choose image") {
                    if (!busy) pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
            Box(Modifier.weight(1f)) {
                PillButton("Choose video") {
                    if (!busy) pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
            }
        }
        if (hasVideo) {
            Text(
                buildString {
                    if (activeLive) append("Active \u00B7 ")
                    append(summary.ifBlank { "Saved video ready" })
                },
                color = Ui.accent, fontSize = 12.sp, fontFamily = Ui.inter,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    PillButton("Preview & apply") { openLivePicker() }
                }
                Box(Modifier.weight(1f)) {
                    PillButton("Remove video") {
                        WallpaperHelper.clearVideo(ctx)
                        status = "Saved video deleted."
                        onChanged()
                    }
                }
            }
        }
        if (status.isNotEmpty()) Text(status, color = Ui.cream, fontSize = 12.5.sp, fontFamily = Ui.inter)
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
private fun Label(text: String) {
    Text(text, color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter, modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ui.night).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val fill by animateColorAsState(if (on) Ui.surface else Color.Transparent, tween(180), label = "segment")
            val ink by animateColorAsState(if (on) Ui.accent else Ui.text2, tween(180), label = "segmentText")
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(fill)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(i) }.padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = ink, fontSize = 13.sp, fontFamily = Ui.inter,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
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
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Ui.accent.copy(alpha = 0.16f) else Color.Transparent, tween(180), label = "chip")
    val ink by animateColorAsState(if (selected) Ui.accent else Ui.text2, tween(180), label = "chipText")
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(fill)
            .border(1.dp, if (selected) Ui.accent.copy(alpha = 0.5f) else Ui.border, RoundedCornerShape(50))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
    ) { Text(label, color = ink, fontSize = 13.sp, fontFamily = Ui.inter, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Ui.accent.copy(alpha = 0.14f))
            .border(1.dp, Ui.accent.copy(alpha = 0.4f), RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Ui.accent, fontSize = 14.sp, fontFamily = Ui.inter, fontWeight = FontWeight.SemiBold) }
}
