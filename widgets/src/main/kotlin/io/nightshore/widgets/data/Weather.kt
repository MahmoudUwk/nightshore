package io.nightshore.widgets.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

const val TAG = "Nightshore"

enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDER }

fun skyOf(code: Int): Sky = when (code) {
    0 -> Sky.CLEAR
    1, 2 -> Sky.PARTLY
    3 -> Sky.CLOUDY
    45, 48 -> Sky.FOG
    51, 53, 55, 56, 57 -> Sky.DRIZZLE
    61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
    71, 73, 75, 77, 85, 86 -> Sky.SNOW
    95, 96, 99 -> Sky.THUNDER
    else -> Sky.CLOUDY
}

fun skyLabel(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61 -> "Light rain"
    63 -> "Rain"
    65 -> "Heavy rain"
    66, 67 -> "Freezing rain"
    71 -> "Light snow"
    73 -> "Snow"
    75 -> "Heavy snow"
    77 -> "Snow grains"
    80, 81 -> "Showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunder, hail"
    else -> "Cloudy"
}

class Hour(val at: Long, val temp: Double, val pop: Int, val code: Int, val isDay: Boolean, val wind: Double)
class Day(val date: LocalDate, val code: Int, val hi: Double, val lo: Double, val sunrise: Long, val sunset: Long, val pop: Int)

class Weather(
    val place: String,
    val fetchedAt: Long,
    val zone: ZoneId,
    val temp: Double,
    val feels: Double,
    val code: Int,
    val isDay: Boolean,
    val wind: Double,
    val humidity: Int,
    val windUnit: String,
    /** Every hour of the forecast window, starting at local midnight today. */
    val allHours: List<Hour>,
    val days: List<Day>,
    /** Nothing was measured lately, so the current values are what the forecast said for this hour. */
    val old: Boolean = false,
) {
    /** This weather, or once the measurement is an hour and a half old, the forecast for the hour it is now. */
    fun asOf(now: Long): Weather {
        if (now - fetchedAt < 90 * 60_000L) return this
        val h = allHours.lastOrNull { it.at <= now }?.takeIf { now - it.at < 3_600_000L } ?: return Weather(place, fetchedAt, zone, temp, feels, code, isDay, wind, humidity, windUnit, allHours, days, old = true)
        return Weather(place, fetchedAt, zone, h.temp, h.temp, h.code, h.isDay, h.wind, humidity, windUnit, allHours, days, old = true)
    }

    /** From the current hour on. The first one carries the measured temperature, so "now" reads the same everywhere. */
    fun hoursFrom(now: Long): List<Hour> = allHours.filter { it.at > now - 3_600_000L }
        .mapIndexed { i, h -> if (i == 0 && h.at <= now) Hour(h.at, temp, h.pop, code, isDay, wind) else h }

    /** Sunrise/sunset pair bracketing [now]: (start, end, isDaylight). */
    fun sunSpan(now: Long): Triple<Long, Long, Boolean>? {
        for ((i, d) in days.withIndex()) {
            if (now < d.sunrise) {
                val prevSet = days.getOrNull(i - 1)?.sunset ?: (d.sunset - 86_400_000L)
                return Triple(prevSet, d.sunrise, false)
            }
            if (now < d.sunset) return Triple(d.sunrise, d.sunset, true)
        }
        return null
    }
}

fun deg(v: Double): String {
    val r = v.roundToInt()
    return (if (r < 0) "\u2212${-r}" else "$r") + "\u00B0"
}

class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

object WeatherRepo {
    @Volatile private var cached: Pair<String, Weather>? = null

    fun load(context: Context): Weather? {
        val prefs = Prefs(context)
        val json = prefs.weatherJson ?: return null
        cached?.let { if (it.first === json || it.first == json) return it.second }
        return runCatching { parse(json, prefs.weatherPlace, prefs.weatherAt) }
            .onFailure { Log.w(TAG, "cached weather unreadable", it) }
            .getOrNull()?.also { cached = json to it }
    }

    /** Where to fetch for: the phone's coarse fix when allowed and known, else the chosen city, else null. */
    fun target(context: Context): Place? {
        val prefs = Prefs(context)
        if (prefs.autoLocation) {
            captureDeviceFix(context)
            prefs.deviceFix?.let { (lat, lon, name) -> return Place(name, "", lat, lon) }
        }
        if (prefs.hasCity) return Place(prefs.city, "", prefs.cityLat, prefs.cityLon)
        return null
    }

    /** Reads the last known coarse location (no active GPS request) and remembers it; clears stale fix if revoked. */
    fun captureDeviceFix(context: Context): Boolean {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Prefs(context).deviceFix = null
            return false
        }
        var saved = false
        runCatching {
            val lm = context.getSystemService(LocationManager::class.java)
            val fix = lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time } ?: return false
            saveFix(context, fix)
            saved = true
        }.onFailure { Log.w(TAG, "no device location: ${it.message}") }
        return saved
    }

    /** Requests a single coarse location fix after an explicit user tap (never runs in the background). */
    fun requestFreshFix(context: Context, onResult: (Boolean) -> Unit) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            onResult(false)
            return
        }
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
        if (provider == null) {
            onResult(captureDeviceFix(context))
            return
        }
        val app = context.applicationContext
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val cancel = CancellationSignal()
        val timeout = android.os.Handler(android.os.Looper.getMainLooper())
        timeout.postDelayed({
            if (done.compareAndSet(false, true)) {
                cancel.cancel()
                onResult(captureDeviceFix(app))
            }
        }, 8_000L)
        runCatching {
            lm.getCurrentLocation(provider, cancel, app.mainExecutor) { fix ->
                if (done.compareAndSet(false, true)) {
                    timeout.removeCallbacksAndMessages(null)
                    if (fix != null) {
                        kotlin.concurrent.thread {
                            saveFix(app, fix)
                            app.mainExecutor.execute { onResult(true) }
                        }
                    } else {
                        onResult(captureDeviceFix(app))
                    }
                }
            }
        }.onFailure {
            if (done.compareAndSet(false, true)) {
                timeout.removeCallbacksAndMessages(null)
                onResult(captureDeviceFix(app))
            }
        }
    }

    private const val UNNAMED = "Current location"

    private fun saveFix(context: Context, fix: Location) {
        val prefs = Prefs(context)
        // The same spot, as far as weather goes: its name is known, so nobody has to be asked for it again.
        val before = prefs.deviceFix
        if (before != null && before.third != UNNAMED && distanceKm(fix.latitude, fix.longitude, before.first, before.second) < 2 && !(prefs.hasCity && before.third != prefs.city)) return
        val nearCity = prefs.hasCity && distanceKm(fix.latitude, fix.longitude, prefs.cityLat, prefs.cityLon) < 45
        var name = if (nearCity) prefs.city else UNNAMED
        if (!nearCity && Geocoder.isPresent()) {
            @Suppress("DEPRECATION")
            runCatching {
                Geocoder(context, Locale.getDefault()).getFromLocation(fix.latitude, fix.longitude, 1)
                    ?.firstOrNull()?.let { a -> (a.locality ?: a.subAdminArea ?: a.adminArea)?.let { name = it } }
            }
        }
        prefs.deviceFix = Triple(fix.latitude, fix.longitude, name)
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * 111.2
        val dx = (lon2 - lon1) * 111.2 * cos(Math.toRadians((lat1 + lat2) / 2))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** Fetches when the cache is older than [maxAgeMs] or was made for another place/unit. Returns true on new data. */
    fun refresh(context: Context, maxAgeMs: Long): Boolean {
        val prefs = Prefs(context)
        val place = target(context) ?: return false
        val key = "%.3f,%.3f,%s".format(Locale.US, place.lat, place.lon, if (prefs.fahrenheit) "F" else "C")
        val age = System.currentTimeMillis() - prefs.weatherAt
        if (prefs.weatherJson != null && key == prefs.weatherKey && age in 0 until maxAgeMs) return false
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,relative_humidity_2m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code,is_day,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max" +
            "&timezone=auto&forecast_days=7" + if (prefs.fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""
        val json = http(url)
        val now = System.currentTimeMillis()
        val w = parse(json, place.name, now)
        prefs.weatherJson = json
        prefs.weatherPlace = place.name
        prefs.weatherAt = now
        prefs.weatherKey = key
        cached = json to w
        Log.i(TAG, "Open-Meteo ok: ${w.place} ${deg(w.temp)} feels ${deg(w.feels)} code=${w.code} " +
            "hours=${w.allHours.size} days=${w.days.size} zone=${w.zone}")
        return true
    }

    private val COORDS_RX = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*$""")

    fun search(query: String): List<Place> {
        val trimmed = query.trim()
        COORDS_RX.matchEntire(trimmed)?.let { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lon = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                val label = "%.2f, %.2f".format(Locale.US, lat, lon)
                return listOf(Place(label, "Custom coordinates", lat, lon))
            }
        }
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name=" +
            URLEncoder.encode(trimmed, "UTF-8")
        val arr = JSONObject(http(url)).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val detail = listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
            Place(o.getString("name"), detail, o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    private fun http(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 12_000
        c.setRequestProperty("User-Agent", "nightshore-widgets (https://github.com/MahmoudUwk/nightshore)")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode} from ${URL(url).host}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun parse(json: String, place: String, fetchedAt: Long): Weather {
        val o = JSONObject(json)
        val zone = ZoneId.of(o.getString("timezone"))
        fun ms(local: String) = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()
        val cur = o.getJSONObject("current")
        val h = o.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        val hours = (0 until ht.length()).map { i ->
            Hour(
                at = ms(ht.getString(i)),
                temp = h.getJSONArray("temperature_2m").optDouble(i, 0.0),
                pop = h.getJSONArray("precipitation_probability").optInt(i, 0),
                code = h.getJSONArray("weather_code").optInt(i, 3),
                isDay = h.getJSONArray("is_day").optInt(i, 1) == 1,
                wind = h.getJSONArray("wind_speed_10m").optDouble(i, 0.0),
            )
        }
        val d = o.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val days = (0 until dt.length()).map { i ->
            Day(
                date = LocalDate.parse(dt.getString(i)),
                code = d.getJSONArray("weather_code").optInt(i, 3),
                hi = d.getJSONArray("temperature_2m_max").optDouble(i, 0.0),
                lo = d.getJSONArray("temperature_2m_min").optDouble(i, 0.0),
                sunrise = ms(d.getJSONArray("sunrise").getString(i)),
                sunset = ms(d.getJSONArray("sunset").getString(i)),
                pop = d.getJSONArray("precipitation_probability_max").optInt(i, 0),
            )
        }
        return Weather(
            place = place,
            fetchedAt = fetchedAt,
            zone = zone,
            temp = cur.getDouble("temperature_2m"),
            feels = cur.getDouble("apparent_temperature"),
            code = cur.getInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            wind = cur.optDouble("wind_speed_10m", 0.0),
            humidity = cur.optInt("relative_humidity_2m", 0),
            windUnit = o.optJSONObject("current_units")?.optString("wind_speed_10m", "km/h") ?: "km/h",
            allHours = hours,
            days = days,
        )
    }
}

/** Moon age as a 0..1 phase (0 new, 0.5 full) plus the lit fraction and its everyday name. */
class Moon(val phase: Double) {
    val lit: Double get() = (1 - cos(2 * Math.PI * phase)) / 2
    val name: String
        get() = when {
            phase < 0.03 || phase > 0.97 -> "New moon"
            phase < 0.22 -> "Waxing crescent"
            phase < 0.28 -> "First quarter"
            phase < 0.47 -> "Waxing gibbous"
            phase < 0.53 -> "Full moon"
            phase < 0.72 -> "Waning gibbous"
            phase < 0.78 -> "Last quarter"
            else -> "Waning crescent"
        }

    companion object {
        /** Phase from the Sun-Moon elongation with the main periodic terms (Meeus ch. 48); good to about 1%. */
        fun at(ms: Long): Moon {
            val t = (ms / 86_400_000.0 + 2440587.5 - 2451545.0) / 36525.0
            fun rad(deg: Double) = Math.toRadians(deg % 360.0)
            val d = rad(297.8501921 + 445267.1114034 * t)
            val m = rad(357.5291092 + 35999.0502909 * t)
            val mp = rad(134.9633964 + 477198.8675055 * t)
            val i = 180.0 - Math.toDegrees(d) - 6.289 * kotlin.math.sin(mp) + 2.100 * kotlin.math.sin(m) -
                1.274 * kotlin.math.sin(2 * d - mp) - 0.658 * kotlin.math.sin(2 * d) -
                0.214 * kotlin.math.sin(2 * mp) - 0.110 * kotlin.math.sin(d)
            val elongation = ((180.0 - i) % 360.0 + 360.0) % 360.0
            return Moon(elongation / 360.0)
        }
    }
}
