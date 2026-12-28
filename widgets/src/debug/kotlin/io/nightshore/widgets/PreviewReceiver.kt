package io.nightshore.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.glance.appwidget.compose
import io.nightshore.widgets.data.AgendaData
import io.nightshore.widgets.data.AgendaRepo
import io.nightshore.widgets.data.Day
import io.nightshore.widgets.data.Detail
import io.nightshore.widgets.data.Event
import io.nightshore.widgets.data.Hour
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchDemo
import io.nightshore.widgets.data.MatchPick
import io.nightshore.widgets.data.MatchRepo
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.PulseRepo
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TAG
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.Weather
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.render.AgendaRender
import io.nightshore.widgets.render.ClockRender
import io.nightshore.widgets.render.HeroRender
import io.nightshore.widgets.render.MatchRender
import io.nightshore.widgets.render.NewsRender
import io.nightshore.widgets.render.PulseRender
import io.nightshore.widgets.render.WeatherRender
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.thread

/**
 * Debug builds only. Refreshes the data, logs what arrived, and writes every widget in every style to
 * files/preview/ as PNG so the result can be judged without placing anything on the home screen.
 *
 *   adb shell am broadcast --include-stopped-packages -n io.nightshore.widgets/.PreviewReceiver [--ef w 300] [--ez demo true]
 */
class PreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val ctx = context.applicationContext
        intent.getStringExtra("paper")?.let { color ->
            // A plain wallpaper, to see what Glass makes of it: --es paper "#FFFFFF"
            thread {
                val b = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.parseColor(color)) }
                android.app.WallpaperManager.getInstance(ctx).setBitmap(b)
                Thread.sleep(2500)
                io.nightshore.widgets.data.Backdrop.forget()
                val light = io.nightshore.widgets.data.Backdrop.light(ctx)
                Log.i(TAG, "PAPER $color light=$light glass=${io.nightshore.widgets.data.Prefs(ctx).glassAlpha}")
                pending.finish()
            }
            return
        }
        if (intent.hasExtra("code")) {
            // Pretend it is this weather until the next fetch: --ei code 73 --ez night true
            val prefs = io.nightshore.widgets.data.Prefs(ctx)
            prefs.weatherJson = org.json.JSONObject(prefs.weatherJson!!).also {
                it.getJSONObject("current").put("weather_code", intent.getIntExtra("code", 0)).put("is_day", if (intent.getBooleanExtra("night", false)) 0 else 1)
            }.toString()
            kotlinx.coroutines.runBlocking { io.nightshore.widgets.widget.Refresher.redraw(ctx) }
            pending.finish()
            return
        }
        intent.getStringExtra("teams")?.let { ids ->
            // What the app makes of these teams, one line for each of their competitions: --es teams 364,8392
            thread {
                val now = System.currentTimeMillis()
                val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
                ids.split(',').map { id ->
                    pool.submit {
                        runCatching { kotlinx.coroutines.runBlocking { io.nightshore.widgets.data.TeamRepo.fetch(ctx, io.nightshore.widgets.data.Side(id, id, id, "")) } }.onSuccess { t ->
                            for (c in t.campaigns) Log.i(TAG, "TEAM|$id|${c.comp.id}|${c.comp.slug}|${c.comp.name}|${c.table?.row(id)?.let { "${it.rank}/${c.table.rows.size}/${it.points}/${it.played}/${it.diff}" }}|${c.table?.name}|" +
                                "${c.last?.let { "${it.id}:${it.homeScore}-${it.awayScore}:${it.pens}" }}|${c.next?.id}|${c.open(now)}|${c.note}")
                            Log.i(TAG, "TEAM|$id|total|${t.results.size}|${t.fixtures.size}")
                        }.onFailure { Log.i(TAG, "TEAM|$id|failed|$it") }
                    }
                }.forEach { it.get() }
                pool.shutdown()
                Log.i(TAG, "TEAM|done")
                pending.finish()
            }
            return
        }
        if (intent.hasExtra("bigFrom")) {
            // Which big games the rules pick in the ten months from this moment: --el bigFrom 1767225600000
            thread {
                val from = intent.getLongExtra("bigFrom", 0L)
                val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
                val repo = io.nightshore.widgets.data.BigGameRepo
                // --es bigLive cricket/24198 reads everything on one scoreboard today, to see how something that is on comes out.
                val feeds = intent.getStringExtra("bigLive")?.let { p -> listOf(io.nightshore.widgets.data.BigGameRepo.Feed(p, io.nightshore.widgets.data.Sport.valueOf(intent.getStringExtra("sport")!!), "Test", null, pick = { l -> l.map { e ->
                    val c = e.optJSONArray("competitions")?.optJSONObject(0)
                    io.nightshore.widgets.data.BigGameRepo.Pick(e, c, e.optString("name"), "", java.time.OffsetDateTime.parse(e.getString("date")).toInstant().toEpochMilli(), true, e.optString("id"))
                } })) } ?: repo.FEEDS
                feeds.flatMap { f -> f.periods(from).map { p -> pool.submit { runCatching { repo.ask(f, p, System.currentTimeMillis()) }.onSuccess { l ->
                    l.forEach { g -> Log.i(TAG, "BIG|${java.time.Instant.ofEpochMilli(g.at)}|${g.timeKnown}|${g.sport}|${g.series}|${g.title}|${g.detail}|${g.rivals.joinToString(" v ") { it.side.short + " " + it.score + (if (it.won) "*" else "") }}|${g.state}|${g.clock}|${g.result}|${g.venue}|${g.tv}|${g.link}") }
                    Log.i(TAG, "BIGFEED|${f.path}|$p|${l.size}")
                    if (intent.getBooleanExtra("again", false)) l.groupBy { it.event }.forEach { (e, games) ->
                        // The way a live score is updated must come to the same as the way it was found.
                        fun all(g: io.nightshore.widgets.data.BigGame) = listOf(g.id, g.title, g.at, g.state, g.clock, g.result, g.venue, g.rivals.map { "${it.side.id} ${it.side.short} ${it.score} ${it.won}" }, g.link, g.contest).joinToString("|")
                        runCatching { repo.again(f, e, games, System.currentTimeMillis()) }.onSuccess { b -> games.zip(b).forEach { (x, y) -> Log.i(TAG, if (all(x) == all(y)) "AGAIN|same|${x.title}" else "AGAIN|DIFF|${all(x)}|||${all(y)}") } }.onFailure { Log.i(TAG, "AGAIN|failed|${f.path} $e $it") }
                    }
                }.onFailure { Log.i(TAG, "BIGFEED|${f.path}|$p|failed $it") } } } }.forEach { it.get() }
                pool.shutdown()
                Log.i(TAG, "BIG|done")
                pending.finish()
            }
            return
        }
        val w = intent.getFloatExtra("w", 290f)
        val h1 = intent.getFloatExtra("h1", 77f)
        val h2 = intent.getFloatExtra("h2", 166f)
        val h3 = intent.getFloatExtra("h3", 255f)
        val demo = intent.getBooleanExtra("demo", false)
        thread {
            try {
                if (!demo) {
                    runCatching { WeatherRepo.refresh(ctx, 5 * 60_000L) }.onFailure { Log.w(TAG, "Open-Meteo fetch failed: $it") }
                }
                val now = System.currentTimeMillis()
                val wx = if (demo) demoWeather(now) else WeatherRepo.load(ctx)
                val real = AgendaRepo.load(ctx, now)
                Log.i(TAG, "CalendarContract: granted=${real.granted} calendars=${AgendaRepo.calendars(ctx).size} soon=${real.events.size} later=${real.later != null}")
                val agenda = if (demo) demoAgenda(now) else real
                runCatching { NewsRepo.refresh(ctx, 10 * 60_000L) }.onFailure { Log.w(TAG, "HuggingNews fetch failed: $it") }
                val news = NewsRepo.load(ctx)
                Log.i(TAG, "HuggingNews stored: ${news.size} stories")
                Log.i(TAG, "precip note: " + (wx?.let { WeatherRender.precipNote(it, now, TimeFmt(ctx, TimeFmt.displayZone(ctx, it.zone))) }))
                val pulse = PulseRepo.sample(ctx, recordHistory = true)
                Log.i(TAG, "Pulse: bat=${pulse.batteryPct}% (${pulse.batteryStatus}) temp=${pulse.tempC}C pwr=${pulse.powerW}W cpu=${pulse.cpuPct}% (${pulse.cores.size} cores, peak=${pulse.peakGhz}GHz) ram=${pulse.ramPct}%")
                val taste = if (demo) Taste(emptyList(), setOf(io.nightshore.widgets.data.Group.CAF), vip = true) else Taste.load(ctx)
                val matches = matchCheck(ctx, demo, intent.getLongExtra("matchAt", now))
                val stories = if (demo) MatchDemo.stories(intent.getLongExtra("matchAt", now)) else runCatching {
                    kotlinx.coroutines.runBlocking {
                        io.nightshore.widgets.data.FootballNews.refresh(ctx, maxAge = 600_000L)
                        io.nightshore.widgets.data.FootballNews.top(ctx, taste, now).also { l -> Badges.ensure(ctx, l.mapNotNull { it.teams.firstOrNull() }) }
                    }
                }.getOrDefault(emptyList())
                val big = if (demo) io.nightshore.widgets.data.BigDemo.games(intent.getLongExtra("matchAt", now)) else kotlinx.coroutines.runBlocking {
                    runCatching { io.nightshore.widgets.data.BigGameRepo.refresh(ctx, false) }.onFailure { Log.w(TAG, "big games failed: $it") }
                    io.nightshore.widgets.data.BigGameRepo.load(ctx).also { l -> Badges.ensure(ctx, l.flatMap { g -> g.rivals.map { it.side } }) }
                }
                val dir = File(ctx.filesDir, "preview").apply { deleteRecursively(); mkdirs() }
                fun save(name: String, b: Bitmap) = File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                for (s in Style.entries) {
                    val t = s.name.lowercase()
                    save("strip_$t", WeatherRender.render(ctx, w, h1, s, wx, false, Detail.SPARK, now, stripPreferred = true, static = true).bitmap)
                    save("strip2_$t", WeatherRender.render(ctx, w, h2, s, wx, false, Detail.SPARK, now, stripPreferred = true, static = true).bitmap)
                    save("weather_spark_$t", WeatherRender.render(ctx, w, h2, s, wx, false, Detail.SPARK, now, static = true).bitmap)
                    save("weather_arc_$t", WeatherRender.render(ctx, w, h2, s, wx, false, Detail.ARC, now, static = true).bitmap)
                    save("weather3_spark_$t", WeatherRender.render(ctx, w, h3, s, wx, false, Detail.SPARK, now, static = true).bitmap)
                    save("weather4_spark_$t", WeatherRender.render(ctx, w, 344f, s, wx, false, Detail.SPARK, now, static = true).bitmap)
                    save("pulse1_$t", PulseRender.render(ctx, w, h1, s, pulse).bitmap)
                    save("pulse2_$t", PulseRender.render(ctx, w, h2, s, pulse).bitmap)
                    save("pulse3_$t", PulseRender.render(ctx, w, h3, s, pulse).bitmap)
                    save("agenda_$t", AgendaRender.render(ctx, w, h2, s, agenda, now).bitmap)
                    save("hero_$t", HeroRender.render(ctx, w, h2, s, wx, agenda, false, now).bitmap)
                    save("clock_$t", ClockRender.render(ctx, w, h1, s, wx, now, static = true, previewSecondZone = if (demo) "Asia/Tokyo" else io.nightshore.widgets.data.Prefs(ctx).secondZone).bitmap)
                    save("news2_$t", NewsRender.render(ctx, w, h2, s, news, NewsRepo.fetchedAt(ctx), false, now, static = true).bitmap)
                    for ((n, hh) in listOf("1" to h1, "2" to h2, "3" to h3, "4" to 344f)) {
                        save("matches${n}_$t", MatchRender.render(ctx, w, hh, s, matches, taste, stories, intent.getLongExtra("matchAt", now), false, intent.getLongExtra("matchAt", now)).bitmap)
                    }
                    for ((n, hh) in listOf("1" to h1, "2" to h2, "3" to h3, "4" to 344f)) {
                        val at = intent.getLongExtra("matchAt", now)
                        save("big${n}_$t", io.nightshore.widgets.render.BigRender.render(ctx, w, hh, s, if (intent.getBooleanExtra("calm", false)) big.filter { it.state == io.nightshore.widgets.data.MatchState.PRE } else big, at, false, at).bitmap)
                    }
                    val todo = if (demo) io.nightshore.widgets.data.TodoRepo.demo() else io.nightshore.widgets.data.TodoRepo.load(ctx)
                    for ((n, hh) in listOf("1" to h1, "2" to h2, "3" to h3)) save("todo${n}_$t", io.nightshore.widgets.render.TodoRender.render(ctx, w, hh, s, todo).bitmap)
                    save("news4_$t", NewsRender.render(ctx, w, 320f, s, news, NewsRepo.fetchedAt(ctx), false, now, static = true).bitmap)
                }
                if (demo && wx != null) {
                    // A clear night with its aurora, put together the way the launcher does it.
                    val night = Weather(wx.place, wx.fetchedAt, wx.zone, wx.temp, wx.feels, 0, false, wx.wind, wx.humidity, wx.windUnit, wx.allHours, wx.days)
                    val front = WeatherRender.render(ctx, w, h2, Style.GLASS, night, false, Detail.SPARK, now)
                    front.sky.firstOrNull { it.move == io.nightshore.widgets.render.SkyMove.BLEND && it.frames.firstOrNull()?.let { f -> f.width * f.height < 45_000 } == true }?.let { a ->
                        val out = Bitmap.createBitmap(front.bitmap.width, front.bitmap.height, Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(out)
                        val r = android.graphics.RectF(0f, 0f, out.width.toFloat(), out.height.toFloat())
                        val rad = 24f * out.width / w
                        c.clipPath(android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) })
                        c.drawColor(io.nightshore.widgets.render.Ink.a(io.nightshore.widgets.render.Ink.SURFACE, 0.52f))
                        c.drawBitmap(a.frames[1], null, r, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                        c.drawBitmap(front.bitmap, 0f, 0f, null)
                        save("sky_aurora", out)
                    }
                }
                save("agenda_empty", AgendaRender.render(ctx, w, h2, Style.GLASS, AgendaData(true, emptyList(), null), now).bitmap)
                glanceCheck(ctx, dir, w, h1, h2, h3)
                Log.i(TAG, "preview written: ${dir.list()?.size} files at ${w}x$h1 / ${w}x$h2 dp (demo=$demo)")
            } catch (e: Throwable) {
                Log.e(TAG, "preview failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** Fetches the fixtures and logs what each widget size would pick, as if it were [at]. */
    private fun matchCheck(ctx: Context, demo: Boolean, at: Long): List<Match> = kotlinx.coroutines.runBlocking {
        if (demo) return@runBlocking MatchDemo.matches(at)
        runCatching { MatchRepo.refresh(ctx, force = false) }.onFailure { Log.w(TAG, "Match fetch failed: $it", it) }
        val all = MatchRepo.load(ctx)
        val fmt = TimeFmt(ctx, TimeFmt.displayZone(ctx))
        fun line(m: Match) = "${fmt.date(m.at)} ${MatchRender.centre(m, at, fmt)} ${MatchRender.status(m, at, fmt, true)} | ${m.home.short} v ${m.away.short} | ${m.comp.name} ${m.stage}"
        for ((d, ms) in all.groupBy { fmt.date(it.at) }) Log.i(TAG, "MATCHDAY $d: ${ms.size} kept, best: " + ms.filter { Taste.load(ctx).best(it) }.joinToString("; ") { "${it.home.short}-${it.away.short}" })
        for (cap in listOf(1, 3, 5, 7)) MatchPick.pick(all, Taste.load(ctx), at, fmt.zone, cap).forEach { Log.i(TAG, "PICK$cap ${line(it)}") }
        Badges.ensure(ctx, MatchPick.pick(all, Taste.load(ctx), at, fmt.zone, 9).flatMap { listOf(it.home, it.away) })
        all
    }

    /**
     * Runs each real Glance widget through composition, inflates the resulting RemoteViews exactly as a
     * launcher would and draws it, so the widget plumbing (bitmap, tap targets, TextClock) is proven end to end.
     */
    private fun glanceCheck(ctx: Context, dir: File, w: Float, h1: Float, h2: Float, h3: Float) {
        val d = ctx.resources.displayMetrics.density
        val cases = listOf(
            Triple("glance_strip", io.nightshore.widgets.widget.WeatherStripWidget(), h1),
            Triple("glance_strip2", io.nightshore.widgets.widget.WeatherStripWidget(), h2),
            Triple("glance_weather2", io.nightshore.widgets.widget.WeatherWidget(), h2),
            Triple("glance_weather3", io.nightshore.widgets.widget.WeatherWidget(), h3),
            Triple("glance_pulse2", io.nightshore.widgets.widget.PulseWidget(), h2),
            Triple("glance_pulse3", io.nightshore.widgets.widget.PulseWidget(), h3),
            Triple("glance_agenda", io.nightshore.widgets.widget.AgendaWidget(), h2),
            Triple("glance_hero", io.nightshore.widgets.widget.HeroWidget(), h2),
            Triple("glance_clock", io.nightshore.widgets.widget.ClockWidget(), h1),
            Triple("glance_matches1", io.nightshore.widgets.widget.MatchesWidget(), h1),
            Triple("glance_matches2", io.nightshore.widgets.widget.MatchesWidget(), h2),
            Triple("glance_matches3", io.nightshore.widgets.widget.MatchesWidget(), h3),
            Triple("glance_news", io.nightshore.widgets.widget.NewsWidget(), 320f),
        )
        for ((name, widget, h) in cases) {
            val rv = kotlinx.coroutines.runBlocking {
                widget.compose(ctx, size = androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(w), androidx.compose.ui.unit.Dp(h)))
            }
            val latch = java.util.concurrent.CountDownLatch(1)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                try {
                    val host = android.widget.FrameLayout(ctx)
                    val v = rv.apply(ctx, host)
                    val pw = (w * d).toInt()
                    val ph = (h * d).toInt()
                    v.measure(android.view.View.MeasureSpec.makeMeasureSpec(pw, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(ph, android.view.View.MeasureSpec.EXACTLY))
                    v.layout(0, 0, pw, ph)
                    val b = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
                    v.draw(android.graphics.Canvas(b))
                    File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    var clickable = 0
                    fun walk(x: android.view.View) {
                        if (x.hasOnClickListeners()) clickable++
                        if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
                    }
                    walk(v)
                    Log.i(TAG, "glance ok: $name ${pw}x$ph tapTargets=$clickable")
                } catch (e: Throwable) {
                    Log.e(TAG, "glance FAILED: $name", e)
                } finally {
                    latch.countDown()
                }
            }
            latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    /** Neutral synthetic forecast (London) so previews and README screenshots never leak personal location. */
    private fun demoWeather(now: Long): Weather {
        // Use the local wall-clock zone for synthetic sunrise/sunset so the screenshot times look natural (7:15 AM / 5:45 PM).
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hourBase = (now / 3_600_000L) * 3_600_000L
        val temps = listOf(14.0, 15.0, 15.5, 16.0, 15.0, 13.5, 12.0, 11.0, 10.5, 10.0, 9.5, 9.5, 10.5, 12.0, 13.5, 15.0)
        val pops = listOf(5, 10, 10, 20, 35, 25, 15, 10, 5, 5, 0, 0, 5, 10, 15, 10)
        val codes = listOf(2, 2, 1, 2, 61, 3, 2, 1, 0, 0, 1, 1, 2, 2, 1, 0)
        val hours = List(24) { i ->
            val at = hourBase + i * 3_600_000L
            val hr = Instant.ofEpochMilli(at).atZone(zone).hour
            Hour(at, temps[i % temps.size], pops[i % pops.size], codes[i % codes.size], hr in 7..18, 12.0 + (i % 5))
        }
        val dayCodes = listOf(2, 1, 61, 3, 0, 2, 1)
        val dayHis = listOf(16.0, 17.0, 13.0, 14.0, 18.0, 16.0, 15.0)
        val dayLos = listOf(9.0, 10.0, 8.0, 7.0, 9.0, 10.0, 8.0)
        val days = List(7) { i ->
            val d = today.plusDays(i.toLong())
            val sr = d.atTime(7, 15).atZone(zone).toInstant().toEpochMilli()
            val ss = d.atTime(17, 45).atZone(zone).toInstant().toEpochMilli()
            Day(d, dayCodes[i], dayHis[i], dayLos[i], sr, ss, if (dayCodes[i] == 61) 65 else 15)
        }
        val curHr = Instant.ofEpochMilli(now).atZone(zone).hour
        return Weather(
            place = "London", fetchedAt = now, zone = zone, temp = 14.2, feels = 13.1,
            code = 2, isDay = curHr in 7..18, wind = 14.0, humidity = 62, windUnit = "km/h",
            allHours = hours, days = days,
        )
    }

    /** Synthetic placeholder events so calendar screenshots never touch private data. */
    private fun demoAgenda(now: Long): AgendaData {
        val m = 60_000L
        val day = 86_400_000L
        val slot = (now / (30 * m) + 1) * 30 * m
        return AgendaData(
            true,
            listOf(
                Event(1, slot - 5 * m, slot + 25 * m, "Team standup", false, 0xFF3A7BD5.toInt(), true, 1),
                Event(2, slot + 90 * m, slot + 120 * m, "Coffee with Alex", false, 0xFF56B8A6.toInt(), false, 1),
                Event(3, slot + 240 * m, slot + 300 * m, "Sprint planning", false, 0xFF8C7AE6.toInt(), true, 1),
                Event(4, slot + day, slot + day + 60 * m, "Weekly sync", false, 0xFFE6A23C.toInt(), true, 1),
            ),
            null,
        )
    }
}
