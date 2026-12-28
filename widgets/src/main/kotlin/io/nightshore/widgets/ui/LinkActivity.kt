package io.nightshore.widgets.ui

import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.util.Log
import io.nightshore.widgets.data.TAG

/**
 * Invisible hop between a widget tap and standard Android system intents. Nightshore never depends on
 * or hardcodes any specific third-party app package.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val seg = intent.data?.pathSegments.orEmpty()
        runCatching {
            when (seg.firstOrNull()) {
                "event" -> openEvent(seg[1].toLong(), seg[2].toLong(), seg[3].toLong())
                "add" -> addEvent()
                "story" -> openStory(this, intent.data?.getQueryParameter("u").orEmpty())
                "alarms" -> startFirst(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            }
        }.onFailure { Log.w(TAG, "link failed: ${intent.data}", it) }
        finish()
    }

    private fun openEvent(id: Long, begin: Long, end: Long) {
        val view = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
        startFirst(view, Intent(this, MainActivity::class.java))
    }

    private fun addEvent() {
        val hour = 3_600_000L
        val start = (System.currentTimeMillis() / hour + 1) * hour
        startFirst(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + hour),
            Intent(this, MainActivity::class.java),
        )
    }

    private fun startFirst(vararg candidates: Intent) {
        for (i in candidates) {
            val ok = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) return
        }
        Log.w(TAG, "nothing could handle ${intent.data}")
    }

    companion object {
        fun intent(ctx: Context, path: String): Intent =
            Intent(ctx, LinkActivity::class.java).setData(Uri.parse("nightshore://link/$path"))
    }
}
