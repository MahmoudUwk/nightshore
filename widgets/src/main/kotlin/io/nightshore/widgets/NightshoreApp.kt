package io.nightshore.widgets

import android.app.Application
import android.content.ComponentCallbacks
import android.content.res.Configuration
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.widget.Refresher

/**
 * Keeps widgets in step with the system color palette. The `:wallpaper` process returns early so
 * custom video playback never pins Compose/Skia RAM.
 */
class NightshoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (getProcessName().endsWith(":wallpaper")) return
        Ink.load(this)
        if (Prefs(this).sp.getInt("seed_drawn", 0) != Ink.seed) Refresher.redrawAsync(this)
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                if (Ink.load(this@NightshoreApp)) Refresher.redrawAsync(this@NightshoreApp)
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }
}
