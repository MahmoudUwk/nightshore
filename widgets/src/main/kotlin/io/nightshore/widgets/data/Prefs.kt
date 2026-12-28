package io.nightshore.widgets.data

import android.content.Context
import android.content.SharedPreferences

enum class Style(val label: String) { TRANSPARENT("Transparent"), GLASS("Frosted glass"), OUTLINE("Outline") }

enum class Kind(val label: String) {
    WEATHER("Weather"), AGENDA("Agenda"), HERO("Dashboard"), CLOCK("Clock"), NEWS("AI briefing"), PULSE("System Pulse"), MATCHES("Matches"), BIG("Big games"), TODO("To-do")
}

enum class Detail(val label: String) { SPARK("12-hour sparkline"), ARC("Daylight arc") }

/** Every user setting lives here; widgets re-read them on each render. */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.applicationContext.getSharedPreferences("nightshore", Context.MODE_PRIVATE)

    fun style(kind: Kind): Style =
        runCatching { Style.valueOf(sp.getString("style_${kind.name}", null) ?: "") }
            .getOrDefault(if (kind == Kind.CLOCK) Style.TRANSPARENT else Style.GLASS)

    fun setStyle(kind: Kind, style: Style) = sp.edit().putString("style_${kind.name}", style.name).apply()

    private val app = context.applicationContext

    /** Frosted-glass fill opacity in percent. Until someone chooses one, it follows how bright the wallpaper is. */
    var glassAlpha: Int
        get() = if (glassAuto) Backdrop.density(Backdrop.light(app)) else sp.getInt("glass_alpha", 52).coerceIn(45, 95)
        set(v) = sp.edit().putInt("glass_alpha", v.coerceIn(45, 95)).apply()

    /** Setting it to true gives up the chosen opacity. */
    var glassAuto: Boolean
        get() = !sp.contains("glass_alpha")
        set(v) { if (v) sp.edit().remove("glass_alpha").apply() else glassAlpha = glassAlpha }

    var detail: Detail
        get() = runCatching { Detail.valueOf(sp.getString("detail", null) ?: "") }.getOrDefault(Detail.SPARK)
        set(v) = sp.edit().putString("detail", v.name).apply()

    var fahrenheit: Boolean
        get() = sp.getBoolean("fahrenheit", false)
        set(v) = sp.edit().putBoolean("fahrenheit", v).apply()

    /** Follow the phone's coarse location when one is known; otherwise the chosen city. */
    var autoLocation: Boolean
        get() = sp.getBoolean("auto_location", true)
        set(v) = sp.edit().putBoolean("auto_location", v).apply()

    var city: String
        get() = sp.getString("city", "") ?: ""
        set(v) = sp.edit().putString("city", v).apply()

    val hasCity: Boolean
        get() = sp.contains("city_lat") && sp.contains("city_lon") && city.isNotBlank()

    var cityLat: Double
        get() = sp.getFloat("city_lat", 0f).toDouble()
        set(v) = sp.edit().putFloat("city_lat", v.toFloat()).apply()

    var cityLon: Double
        get() = sp.getFloat("city_lon", 0f).toDouble()
        set(v) = sp.edit().putFloat("city_lon", v.toFloat()).apply()

    /** Last coarse fix seen while the app was allowed to read it. */
    var deviceFix: Triple<Double, Double, String>?
        get() = if (sp.contains("dev_lat"))
            Triple(sp.getFloat("dev_lat", 0f).toDouble(), sp.getFloat("dev_lon", 0f).toDouble(), sp.getString("dev_name", "")!!)
        else null
        set(v) {
            if (v == null) sp.edit().remove("dev_lat").remove("dev_lon").remove("dev_name").apply()
            else sp.edit().putFloat("dev_lat", v.first.toFloat()).putFloat("dev_lon", v.second.toFloat())
                .putString("dev_name", v.third).apply()
        }

    var hiddenCalendars: Set<Long>
        get() = sp.getStringSet("hidden_calendars", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("hidden_calendars", v.map { it.toString() }.toSet()).apply()

    /** Primary display time zone: "" = follow phone, [ZONE_WEATHER] = follow weather city, else an IANA zone id. */
    var primaryZone: String
        get() = sp.getString("primary_zone", "") ?: ""
        set(v) = sp.edit().putString("primary_zone", v).apply()

    /** IANA zone id for the clock widget's second line, or "" for none. */
    var secondZone: String
        get() = sp.getString("second_zone", "") ?: ""
        set(v) = sp.edit().putString("second_zone", v).apply()

    /** Whether the compact forecast row shows hours (true) or days; flipped by tapping the row. */
    var hourlyRow: Boolean
        get() = sp.getBoolean("hourly_row", false)
        set(v) = sp.edit().putBoolean("hourly_row", v).apply()

    /** Take colours from the system palette (the Wallpaper & style choice) instead of the original ice blue. */
    var matchSystem: Boolean
        get() = sp.getBoolean("match_system", true)
        set(v) = sp.edit().putBoolean("match_system", v).apply()

    /** Subtle native AnimatedVectorDrawable overlays on home-screen widgets (off by default to save Launcher CPU/GPU). */
    var widgetMotion: Boolean
        get() = sp.getBoolean("widget_motion", false)
        set(v) = sp.edit().putBoolean("widget_motion", v).apply()

    /** Slow rain, snow, stars, sun and aurora behind the weather, with still pauses in between. */
    var skyScenes: Boolean
        get() = sp.getBoolean("sky_scenes", true)
        set(v) = sp.edit().putBoolean("sky_scenes", v).apply()

    /** Opt-in screen-on-only live updates for the System Pulse widget (off by default). */
    var pulseLive: Boolean
        get() = sp.getBoolean("pulse_live", false)
        set(v) = sp.edit().putBoolean("pulse_live", v).apply()

    var weatherJson: String?
        get() = sp.getString("weather_json", null)
        set(v) = sp.edit().putString("weather_json", v).apply()

    var weatherPlace: String
        get() = sp.getString("weather_place", city) ?: city
        set(v) = sp.edit().putString("weather_place", v).apply()

    var weatherAt: Long
        get() = sp.getLong("weather_at", 0L)
        set(v) = sp.edit().putLong("weather_at", v).apply()

    /** Location + unit the cached forecast was fetched for; a change forces a refetch. */
    var weatherKey: String
        get() = sp.getString("weather_key", "") ?: ""
        set(v) = sp.edit().putString("weather_key", v).apply()

    companion object {
        const val ZONE_WEATHER = "WEATHER"
    }
}
