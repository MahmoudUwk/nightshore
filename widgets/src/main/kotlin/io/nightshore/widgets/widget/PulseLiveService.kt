package io.nightshore.widgets.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.nightshore.widgets.R
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.PulseRepo
import io.nightshore.widgets.data.TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight, opt-in foreground service that keeps the System Pulse widget fresh every 5 s while
 * the screen is ON. Pauses completely on SCREEN_OFF (zero wake-ups, zero network, zero wakelocks),
 * skips redraws when values haven't changed, and stops automatically if the widget is removed.
 */
class PulseLiveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickJob: Job? = null
    private var lastFingerprint = ""
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopTicker()
                Intent.ACTION_SCREEN_ON -> startTicker()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
        )
        receiverRegistered = true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive) startTicker()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).pulseLive = false
            scope.launch { Refresher.redrawPulse(applicationContext) }
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                val hasWidget = runCatching {
                    GlanceAppWidgetManager(applicationContext).getGlanceIds(PulseWidget::class.java).isNotEmpty()
                }.getOrDefault(false)
                if (!hasWidget || !Prefs(applicationContext).pulseLive) {
                    Prefs(applicationContext).pulseLive = false
                    stopSelf()
                    return@launch
                }
                val snap = PulseRepo.sample(applicationContext, recordHistory = true)
                val fp = "${snap.batteryPct}|${snap.isCharging}|${snap.batteryStatus}|${snap.cpuPct}|" +
                    "${snap.ramPct}|${(snap.tempC * 10).toInt()}|${(snap.powerW * 10).toInt()}|${snap.sampledAt / 60_000L}"
                if (fp != lastFingerprint) {
                    lastFingerprint = fp
                    Refresher.redrawPulse(applicationContext)
                }
                delay(INTERVAL_MS)
            }
        }
    }

    private fun stopTicker() {
        tickJob?.cancel()
        tickJob = null
    }

    override fun onDestroy() {
        stopTicker()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Pulse live updates", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Quiet status while System Pulse updates on screen."
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    private fun buildNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this,
            0,
            Intent(this, PulseLiveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_mono)
            .setContentTitle("Pulse live updates")
            .setContentText("Every 5 s while screen is on")
            .setOngoing(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .addAction(Notification.Action.Builder(null, "Stop", stopPi).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pulse_live"
        private const val NOTIF_ID = 4102
        private const val ACTION_STOP = "io.nightshore.widgets.action.STOP_PULSE_LIVE"
        private const val INTERVAL_MS = 5_000L

        fun start(ctx: Context) {
            val app = ctx.applicationContext
            runCatching {
                app.startForegroundService(Intent(app, PulseLiveService::class.java))
            }.onFailure {
                Log.w(TAG, "couldn't start PulseLiveService: ${it.message}")
            }
        }

        fun stop(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { app.stopService(Intent(app, PulseLiveService::class.java)) }
        }

        fun setEnabled(ctx: Context, enabled: Boolean) {
            Prefs(ctx).pulseLive = enabled
            if (enabled) start(ctx) else stop(ctx)
        }

        fun toggle(ctx: Context): Boolean {
            val next = !Prefs(ctx).pulseLive
            setEnabled(ctx, next)
            return next
        }
    }
}
