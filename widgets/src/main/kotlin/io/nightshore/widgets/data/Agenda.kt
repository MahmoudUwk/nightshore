package io.nightshore.widgets.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

class Event(
    val id: Long,
    val begin: Long,
    val end: Long,
    val title: String,
    val allDay: Boolean,
    val color: Int,
    val video: Boolean,
    val calendarId: Long,
) {
    fun ongoing(now: Long) = !allDay && begin <= now && now < end
}

class CalendarInfo(val id: Long, val name: String, val account: String, val accountType: String, val color: Int)

class AgendaData(
    val granted: Boolean,
    /** Today's and tomorrow's remaining events, in display order. */
    val events: List<Event>,
    /** First event after tomorrow, shown under the empty state. */
    val later: Event?,
    /** Everything after tomorrow within the week; fills a tall widget once the near events are listed. */
    val upcoming: List<Event> = emptyList(),
) {
    /** The timed event the countdown pill refers to. */
    fun nextUp(now: Long): Event? = events.firstOrNull { !it.allDay && it.end > now }
}

object AgendaRepo {
    private val VIDEO = Regex("teams\\.microsoft\\.com|teams\\.live\\.com|meet\\.google\\.com|zoom\\.us/|webex\\.com/", RegexOption.IGNORE_CASE)

    fun granted(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(context: Context): List<CalendarInfo> {
        if (!granted(context)) return emptyList()
        val out = ArrayList<CalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE,
                    CalendarContract.Calendars.CALENDAR_COLOR,
                ), null, null, CalendarContract.Calendars.ACCOUNT_NAME,
            )?.use { c ->
                while (c.moveToNext()) out += CalendarInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: "", c.getString(3) ?: "", c.getInt(4))
            }
        }.onFailure { Log.w(TAG, "calendar list failed", it) }
        return out
    }

    fun load(context: Context, now: Long = System.currentTimeMillis()): AgendaData {
        if (!granted(context)) return AgendaData(false, emptyList(), null)
        val zone = TimeFmt.displayZone(context)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val soonEnd = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val horizon = today.plusDays(8).atStartOfDay(zone).toInstant().toEpochMilli()
        val hidden = Prefs(context).hiddenCalendars
        val all = ArrayList<Event>()
        runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                // All-day instances are stored at UTC midnight, so reach back a day to catch today's.
                ContentUris.appendId(it, now - 86_400_000L)
                ContentUris.appendId(it, horizon)
            }.build()
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                    CalendarContract.Instances.TITLE, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.DISPLAY_COLOR,
                    CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
                    CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.SELF_ATTENDEE_STATUS,
                    CalendarContract.Instances.STATUS,
                ),
                null, null, CalendarContract.Instances.BEGIN + " ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val calendarId = c.getLong(8)
                    if (calendarId in hidden) continue
                    if (c.getInt(9) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    if (c.getInt(10) == CalendarContract.Events.STATUS_CANCELED) continue
                    val allDay = c.getInt(4) == 1
                    var begin = c.getLong(1)
                    var end = c.getLong(2)
                    if (allDay) {
                        // Re-anchor the UTC date range onto local midnights.
                        begin = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
                        end = Instant.ofEpochMilli(end).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
                    }
                    if (end <= now || begin >= horizon) continue
                    val text = (c.getString(6) ?: "") + " " + (c.getString(7) ?: "")
                    all += Event(
                        id = c.getLong(0), begin = begin, end = end,
                        title = c.getString(3)?.trim().takeUnless { it.isNullOrEmpty() } ?: "(No title)",
                        allDay = allDay, color = c.getInt(5), video = VIDEO.containsMatchIn(text), calendarId = calendarId,
                    )
                }
            }
        }.onFailure { Log.w(TAG, "calendar query failed", it) }
        // Timed events in start order; an all-day event sits at the top of its day.
        all.sortWith(compareBy<Event> { it.begin.coerceAtLeast(startOfDay(now, zone)) }.thenBy { !it.allDay }.thenBy { it.title })
        val soon = all.filter { it.begin < soonEnd }
        val upcoming = all.filter { it.begin >= soonEnd }
        return AgendaData(true, soon, upcoming.firstOrNull(), upcoming)
    }

    private fun startOfDay(ms: Long, zone: ZoneId) =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
}

/** Clock-face formatting shared by every widget: follows the phone's 12/24-hour setting. */
class TimeFmt(context: Context, val zone: ZoneId = ZoneId.systemDefault()) {
    val h24: Boolean = DateFormat.is24HourFormat(context)

    companion object {
        /** Resolves the user's chosen primary time zone: phone default, weather city, or a specific IANA zone. */
        fun displayZone(context: Context, weatherZone: ZoneId? = null): ZoneId = when (val pref = Prefs(context).primaryZone) {
            "" -> ZoneId.systemDefault()
            Prefs.ZONE_WEATHER -> weatherZone ?: WeatherRepo.load(context)?.zone ?: ZoneId.systemDefault()
            else -> runCatching { ZoneId.of(pref) }.getOrDefault(ZoneId.systemDefault())
        }

        /** Non-empty zone ID when the user overrides the system time zone; "" when following the phone. */
        fun overrideZoneId(context: Context, weatherZone: ZoneId? = null): String =
            if (Prefs(context).primaryZone.isEmpty()) "" else displayZone(context, weatherZone).id
    }

    private fun ldt(ms: Long): LocalDateTime = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
    fun date(ms: Long): LocalDate = ldt(ms).toLocalDate()

    /** 16:05 or 4:05 PM */
    fun time(ms: Long): String {
        val t = ldt(ms)
        return if (h24) "%d:%02d".format(t.hour, t.minute) else "${hour12(t.hour)}:%02d ${ampm(t.hour)}".format(t.minute)
    }

    /** 16:05 or 4:05 (no meridiem; for tight labels where context makes it obvious) */
    fun bare(ms: Long): String {
        val t = ldt(ms)
        return if (h24) "%d:%02d".format(t.hour, t.minute) else "${hour12(t.hour)}:%02d".format(t.minute)
    }

    /** Hour tick: 16 or 4p */
    fun hourTick(ms: Long): String {
        val t = ldt(ms)
        return if (h24) "%02d".format(t.hour) else "${hour12(t.hour)}${if (t.hour < 12) "a" else "p"}"
    }

    /** Hour as number and meridiem, for labels that set the two in different sizes: ("4", "PM"), or ("16", "") in 24-hour mode. */
    fun hourParts(ms: Long): Pair<String, String> {
        val t = ldt(ms)
        return if (h24) "%02d".format(t.hour) to "" else "${hour12(t.hour)}" to ampm(t.hour)
    }

    /** Hour row label: 16:00 or 4 PM */
    fun hourLabel(ms: Long): String {
        val t = ldt(ms)
        return if (h24) "%02d:00".format(t.hour) else "${hour12(t.hour)} ${ampm(t.hour)}"
    }

    /** 10:00–10:30 or 10–10:30 AM, 11:30 AM–1 PM */
    fun range(begin: Long, end: Long): String {
        val a = ldt(begin)
        val b = ldt(end)
        if (h24) return "%d:%02d\u2013%d:%02d".format(a.hour, a.minute, b.hour, b.minute)
        fun short(t: LocalDateTime) = if (t.minute == 0) "${hour12(t.hour)}" else "${hour12(t.hour)}:%02d".format(t.minute)
        return if (ampm(a.hour) == ampm(b.hour)) "${short(a)}\u2013${short(b)} ${ampm(b.hour)}"
        else "${short(a)} ${ampm(a.hour)}\u2013${short(b)} ${ampm(b.hour)}"
    }

    fun weekday(ms: Long): String = ldt(ms).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

    /** "" for today, "Tomorrow", else the weekday. */
    fun dayTag(ms: Long, now: Long): String {
        val d = date(ms)
        val today = date(now)
        return when (d) {
            today -> ""
            today.plusDays(1) -> "Tomorrow"
            else -> weekday(ms)
        }
    }

    /** [dayTag], or the date once a weekday would not say which week: "9 Jan". */
    fun dayOrDate(ms: Long, now: Long): String =
        if (date(ms) > date(now).plusDays(6) || date(ms) < date(now).minusDays(6)) ldt(ms).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) else dayTag(ms, now)

    private fun hour12(h: Int) = if (h % 12 == 0) 12 else h % 12
    private fun ampm(h: Int) = if (h < 12) "AM" else "PM"
}

/** "Now", "In 25m", "In 2h 15m", "Tomorrow 9:30 AM" */
fun countdown(e: Event, now: Long, fmt: TimeFmt): String {
    if (e.begin <= now) return "Now"
    val mins = ((e.begin - now + 59_999) / 60_000).toInt()
    return when {
        mins < 60 -> "In ${mins}m"
        mins < 12 * 60 -> {
            val r = (mins + 2) / 5 * 5
            if (r % 60 == 0) "In ${r / 60}h" else "In ${r / 60}h ${r % 60}m"
        }
        else -> (fmt.dayTag(e.begin, now).ifEmpty { "Today" }) + " " + fmt.time(e.begin)
    }
}
