package io.nightshore.widgets.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import org.json.JSONArray
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class CoreFreq(val index: Int, val curKHz: Long, val minKHz: Long, val maxKHz: Long) {
    /** Normalized frequency ratio 0..1 across this core's operating range. */
    val ratio: Float
        get() = if (maxKHz > minKHz) ((curKHz - minKHz).toFloat() / (maxKHz - minKHz).toFloat()).coerceIn(0f, 1f)
        else if (maxKHz > 0L) (curKHz.toFloat() / maxKHz.toFloat()).coerceIn(0f, 1f)
        else 0f

    val ghz: Float get() = curKHz / 1_000_000f
}

class RamDetail(
    val appsGb: Float,
    val cacheGb: Float,
    val kernelGb: Float,
    val availGb: Float,
    val swapUsedGb: Float,
    val swapTotalGb: Float,
)

class PulseSnapshot(
    val sampledAt: Long,
    val batteryPct: Int,
    val batteryStatus: String,
    val pluggedLabel: String,
    val isCharging: Boolean,
    val tempC: Float,
    val thermalLabel: String,
    val thermalLevel: Int, // 0 = cool, 1 = normal, 2 = warm, 3 = hot
    val voltageV: Float,
    val powerW: Float,
    val cpuPct: Int,
    val peakGhz: Float,
    val cores: List<CoreFreq>,
    val ramPct: Int,
    val ramUsedGb: Float,
    val ramTotalGb: Float,
    val ramDetail: RamDetail,
    val cpuHistory: List<Int>,
)

/**
 * Lightweight, permission-free live telemetry reader for Battery, Temperature, Power, RAM, and CPU.
 * Uses Android's standard BatteryManager + ActivityManager plus per-core cpufreq scaling nodes (which remain
 * readable inside GrapheneOS / Android 16's app sandbox even when /proc/stat is SELinux-restricted).
 */
object PulseRepo {
    private const val PREF_CPU_HIST = "pulse_cpu_hist"
    private const val MAX_HIST = 20

    private class CoreMeta(val index: Int, val curFile: File, val minKHz: Long, val maxKHz: Long)

    @Volatile private var last: PulseSnapshot? = null
    @Volatile private var savedAt = 0L
    private val coreMeta: List<CoreMeta> by lazy { discoverCores() }

    fun sample(ctx: Context, recordHistory: Boolean = true, includeRamDetail: Boolean = false): PulseSnapshot {
        val now = System.currentTimeMillis()
        val app = ctx.applicationContext

        // ── Battery, temperature, voltage, power
        val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt().coerceIn(0, 100) else 0

        val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val pluggedInt = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pluggedLabel = when (pluggedInt) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "Dock"
            else -> ""
        }
        val isPlugged = pluggedInt != 0
        val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING || isPlugged
        val batteryStatus = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> if (isPlugged) "Charged" else "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> if (isPlugged) "Plugged" else "Not charging"
            else -> "Battery"
        }

        val tempRaw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempRaw / 10f
        val voltMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageV = if (voltMv > 100) voltMv / 1000f else voltMv.toFloat()

        val bm = app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrent = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val currentAmps = when {
            rawCurrent == Int.MIN_VALUE || rawCurrent == 0 -> 0f
            abs(rawCurrent) >= 10_000 -> abs(rawCurrent) / 1_000_000f // microamperes (Pixel / standard)
            else -> abs(rawCurrent) / 1_000f // milliamperes fallback
        }
        val powerW = (currentAmps * voltageV).coerceIn(0f, 120f)

        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val sysThermal = if (Build.VERSION.SDK_INT >= 29) runCatching { pm?.currentThermalStatus ?: 0 }.getOrDefault(0) else 0
        val thermalLevel = when {
            tempC >= 40f || sysThermal >= PowerManager.THERMAL_STATUS_SEVERE -> 3
            tempC >= 35f || sysThermal >= PowerManager.THERMAL_STATUS_MODERATE -> 2
            tempC >= 30f || sysThermal >= PowerManager.THERMAL_STATUS_LIGHT -> 1
            else -> 0
        }
        val thermalLabel = when (thermalLevel) {
            3 -> "Hot"
            2 -> "Warm"
            1 -> "Normal"
            else -> "Cool"
        }

        // ── CPU per-core frequency scaling
        val cores = readCores()
        val cpuPct = computeCpuPct(cores)
        val peakGhz = cores.maxOfOrNull { it.ghz } ?: 0f

        // ── RAM + optional /proc/meminfo breakdown (only parsed when expanded in-app)
        val (ramPct, ramUsedGb, ramTotalGb) = readRam(app)
        val ramDetail = if (includeRamDetail) readRamDetail(ramUsedGb, ramTotalGb)
        else RamDetail(0f, 0f, 0f, (ramTotalGb - ramUsedGb).coerceAtLeast(0f), 0f, 0f)

        // ── Persisted micro-history for widget sparklines
        // Kept in memory and saved now and then in a file of its own: a live widget adds to it every few seconds.
        val sp = app.getSharedPreferences("pulse", Context.MODE_PRIVATE)
        val hist = (last?.cpuHistory ?: loadHistory(sp)).toMutableList()
        if (recordHistory) {
            hist += cpuPct
            while (hist.size > MAX_HIST) hist.removeAt(0)
            if (now - savedAt !in 0 until 5 * 60_000L) {
                savedAt = now
                sp.edit().putString(PREF_CPU_HIST, JSONArray(hist).toString()).apply()
            }
        }

        return PulseSnapshot(
            sampledAt = now,
            batteryPct = batteryPct,
            batteryStatus = batteryStatus,
            pluggedLabel = pluggedLabel,
            isCharging = isCharging,
            tempC = tempC,
            thermalLabel = thermalLabel,
            thermalLevel = thermalLevel,
            voltageV = voltageV,
            powerW = powerW,
            cpuPct = cpuPct,
            peakGhz = peakGhz,
            cores = cores,
            ramPct = ramPct,
            ramUsedGb = ramUsedGb,
            ramTotalGb = ramTotalGb,
            ramDetail = ramDetail,
            cpuHistory = hist,
        ).also { last = it }
    }

    /** For drawing: what was measured a moment ago is not measured again, and does not count twice in the history. */
    fun fresh(ctx: Context): PulseSnapshot = last?.takeIf { System.currentTimeMillis() - it.sampledAt in 0 until 3_000L } ?: sample(ctx, recordHistory = true)

    fun latest(ctx: Context): PulseSnapshot = last ?: sample(ctx, recordHistory = true)

    private fun discoverCores(): List<CoreMeta> {
        val count = Runtime.getRuntime().availableProcessors().coerceIn(1, 16)
        val out = ArrayList<CoreMeta>(count)
        for (i in 0 until count) {
            val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
            val curFile = File("$base/scaling_cur_freq")
            val cur = readLong(curFile) ?: continue
            val max = readLong(File("$base/cpuinfo_max_freq")) ?: readLong(File("$base/scaling_max_freq")) ?: cur.coerceAtLeast(1L)
            val min = readLong(File("$base/cpuinfo_min_freq")) ?: readLong(File("$base/scaling_min_freq")) ?: 0L
            out += CoreMeta(i, curFile, min.coerceAtMost(max), max.coerceAtLeast(1L))
        }
        return out
    }

    private fun readCores(): List<CoreFreq> {
        val meta = coreMeta
        val out = ArrayList<CoreFreq>(meta.size)
        for (m in meta) {
            val cur = readLong(m.curFile) ?: continue
            out += CoreFreq(m.index, cur, m.minKHz, m.maxKHz)
        }
        return out
    }

    private fun computeCpuPct(cores: List<CoreFreq>): Int {
        if (cores.isEmpty()) return 0
        var curSum = 0.0
        var maxSum = 0.0
        var spanCur = 0.0
        var spanMax = 0.0
        for (c in cores) {
            curSum += c.curKHz.toDouble()
            maxSum += c.maxKHz.toDouble()
            val span = (c.maxKHz - c.minKHz).coerceAtLeast(1L).toDouble()
            spanCur += (c.curKHz - c.minKHz).coerceAtLeast(0L).toDouble()
            spanMax += span
        }
        val rawFrac = if (maxSum > 0.0) curSum / maxSum else 0.0
        val activeFrac = if (spanMax > 0.0) spanCur / spanMax else rawFrac
        // Blend weighted active scaling (responsive to burst load) with baseline clock ratio.
        return ((activeFrac * 0.80 + rawFrac * 0.20) * 100.0).roundToInt().coerceIn(1, 100)
    }

    private fun readRam(ctx: Context): Triple<Int, Float, Float> {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem > 0L) {
                val used = (mi.totalMem - mi.availMem).coerceAtLeast(0L)
                val pct = (used * 100.0 / mi.totalMem).roundToInt().coerceIn(0, 100)
                val gb = 1024.0 * 1024.0 * 1024.0
                return Triple(pct, (used / gb).toFloat(), (mi.totalMem / gb).toFloat())
            }
        }
        // Fallback: /proc/meminfo
        var totalKb = 0L
        var availKb = 0L
        try {
            File("/proc/meminfo").forEachLine { line ->
                if (line.startsWith("MemTotal:")) totalKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
                else if (line.startsWith("MemAvailable:")) availKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
            }
        } catch (_: Exception) {
        }
        if (totalKb > 0L) {
            val usedKb = (totalKb - availKb).coerceAtLeast(0L)
            val pct = (usedKb * 100.0 / totalKb).roundToInt().coerceIn(0, 100)
            val gb = 1024.0 * 1024.0
            return Triple(pct, (usedKb / gb).toFloat(), (totalKb / gb).toFloat())
        }
        return Triple(0, 0f, 0f)
    }

    private fun readRamDetail(usedGb: Float, totalGb: Float): RamDetail {
        val map = HashMap<String, Long>(24)
        try {
            File("/proc/meminfo").forEachLine { line ->
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon)
                    val value = line.substring(colon + 1).trim().takeWhile { it.isDigit() }.toLongOrNull()
                    if (value != null) map[key] = value
                }
            }
        } catch (_: Exception) {
        }
        val gb = 1024f * 1024f
        fun kb(k: String) = (map[k] ?: 0L) / gb
        val apps = kb("AnonPages").takeIf { it > 0f } ?: (usedGb * 0.55f)
        val cache = (kb("Cached") + kb("Buffers")).takeIf { it > 0f } ?: (usedGb * 0.30f)
        val kernel = kb("Slab") + kb("PageTables") + kb("KernelStack")
        val avail = kb("MemAvailable").takeIf { it > 0f } ?: (totalGb - usedGb).coerceAtLeast(0f)
        val swapTotal = kb("SwapTotal")
        val swapUsed = (swapTotal - kb("SwapFree")).coerceAtLeast(0f)
        return RamDetail(apps, cache, kernel, avail, swapUsed, swapTotal)
    }

    private fun readLong(file: File): Long? =
        try { file.readText().trim().toLongOrNull() } catch (_: Exception) { null }

    private fun loadHistory(sp: android.content.SharedPreferences): List<Int> {
        val raw = sp.getString(PREF_CPU_HIST, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getInt(it) }
        }.getOrDefault(emptyList())
    }

    fun formatTemp(tempC: Float, fahrenheit: Boolean): String =
        if (fahrenheit) String.format("%.1f\u00B0F", tempC * 9f / 5f + 32f)
        else String.format("%.1f\u00B0C", tempC)

    fun formatPower(powerW: Float): String =
        if (powerW < 0.05f) "0.0W" else String.format("%.1fW", powerW)
}
