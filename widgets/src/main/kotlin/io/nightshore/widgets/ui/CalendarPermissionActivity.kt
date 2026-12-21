package io.nightshore.widgets.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.widget.Refresher

/**
 * Translucent one-shot hop that opens Android's native READ_CALENDAR permission dialog directly
 * when a user taps "Calendar access needed" on the Agenda or Dashboard widget.
 */
class CalendarPermissionActivity : ComponentActivity() {
    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Refresher.kick(this, force = false)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            Refresher.kick(this, force = false)
            finish()
            return
        }
        val sp = Prefs(this).sp
        val askedBefore = sp.getBoolean("cal_asked", false)
        if (askedBefore && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            finish()
            return
        }
        sp.edit().putBoolean("cal_asked", true).apply()
        requestPermission.launch(Manifest.permission.READ_CALENDAR)
    }
}
