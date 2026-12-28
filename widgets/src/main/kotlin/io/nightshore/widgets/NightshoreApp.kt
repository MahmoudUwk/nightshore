package io.nightshore.widgets

import android.app.Application
import android.content.ComponentCallbacks
import androidx.work.Configuration
import androidx.work.RunnableScheduler
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.widget.Refresher

/**
 * Keeps widgets in step with the system color palette. The `:wallpaper` process returns early so
 * custom video playback never pins Compose/Skia RAM.
 */
class NightshoreApp : Application(), Configuration.Provider {
    /**
     * Timed work is left to Android's job scheduler alone. WorkManager also keeps timers of its own while the process is
     * around, but whatever they start in a cached process is refused the network by newer versions of Android.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setRunnableScheduler(object : RunnableScheduler {
            override fun scheduleWithDelay(delayInMillis: Long, runnable: Runnable) = Unit
            override fun cancel(runnable: Runnable) = Unit
        }).build()

    override fun onCreate() {
        super.onCreate()
        if (getProcessName().endsWith(":wallpaper")) return
        Ink.load(this)
        if (Prefs(this).sp.getInt("seed_drawn", 0) != Ink.seed) Refresher.redrawAsync(this)
        // While the app is alive, Glass follows a new wallpaper at once; otherwise with the next refresh.
        android.app.WallpaperManager.getInstance(this).addOnColorsChangedListener({ _, which ->
            if (which and android.app.WallpaperManager.FLAG_SYSTEM != 0) {
                io.nightshore.widgets.data.Backdrop.forget()
                if (Prefs(this).glassAuto) Refresher.redrawAsync(this)
            }
        }, android.os.Handler(android.os.Looper.getMainLooper()))
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
                if (Ink.load(this@NightshoreApp)) Refresher.redrawAsync(this@NightshoreApp)
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }
}
