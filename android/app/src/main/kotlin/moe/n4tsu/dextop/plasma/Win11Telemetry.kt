package moe.n4tsu.dextop.plasma

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Build
import android.view.Display
import android.hardware.display.DisplayManager
import moe.n4tsu.dextop.CpuTemperature
import moe.n4tsu.dextop.PrivilegedAccess
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zero-Idle telemetry collector for the native Windows 11 Task Manager clone.
 *
 * Strictly governed by `anti-cagada`:
 * - NO background threads, services, or timers live inside this object.
 * - Callers invoke [sample] only while the Task Manager window is composed & visible.
 * - NO `dumpsys` is ever executed in a polling loop (only lightweight procfs/sysfs + `ps`).
 */
internal class Win11Telemetry(private val context: Context) {
    private val privileged = PrivilegedAccess("Win11TaskMgr")
    private val pm: PackageManager = context.packageManager
    private val am: ActivityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private var prevCpuTotal: Long = 0L
    private var prevCpuIdle: Long = 0L
    private var gpuPathsDiscovered = false
    private var gpuBusyPath: String? = null
    private var gpuFreqPath: String? = null
    private val appMetaCache = HashMap<String, Pair<String, Drawable?>>()

    val privilegeMode: String
        get() = when {
            privileged.isRootAvailable() -> "Root (su)"
            privileged.isAvailable() -> "Shizuku"
            else -> "Limited"
        }

    fun isPrivileged(): Boolean = privileged.isAvailable()

    /** Single-batch sample of CPU, clusters, GPU (Xclipse 920 / s5e9925), RAM, temp, power and processes. */
    fun sample(includeProcesses: Boolean = true): TelemetrySnapshot {
        val tempC = runCatching { CpuTemperature.readCelsius() }.getOrNull()
        val batteryFallback = readBatteryFallback()

        if (!privileged.isAvailable()) {
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val totalKb = memInfo.totalMem / 1024L
            val availKb = memInfo.availMem / 1024L
            val usedKb = (totalKb - availKb).coerceAtLeast(0L)
            return TelemetrySnapshot(
                privilegeMode = "Limited",
                cpuPercent = 0f,
                cpuLittleMhz = 0,
                cpuMidMhz = 0,
                cpuPrimeMhz = 0,
                gpuPercent = null,
                gpuMhz = null,
                memTotalKb = totalKb,
                memUsedKb = usedKb,
                memCachedKb = 0L,
                swapTotalKb = 0L,
                swapUsedKb = 0L,
                cpuTempC = tempC,
                batteryPercent = batteryFallback.percent,
                batteryWatts = batteryFallback.watts,
                batteryCharging = batteryFallback.charging,
                processes = emptyList(),
                processCount = 0,
            )
        }

        if (!gpuPathsDiscovered) {
            discoverGpuPaths()
        }

        val cmd = buildString {
            append("echo __STAT__; head -n 1 /proc/stat; ")
            append("echo __FREQ__; ")
            append("cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq 2>/dev/null || echo 0; ")
            append("cat /sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq 2>/dev/null || echo 0; ")
            append("cat /sys/devices/system/cpu/cpu7/cpufreq/scaling_cur_freq 2>/dev/null || echo 0; ")
            append("echo __MEM__; grep -E '^(MemTotal|MemAvailable|Cached|SwapTotal|SwapFree):' /proc/meminfo; ")
            append("echo __GPU__; ")
            if (gpuBusyPath != null) append("cat '$gpuBusyPath' 2>/dev/null || echo NA; ") else append("echo NA; ")
            if (gpuFreqPath != null) append("cat '$gpuFreqPath' 2>/dev/null || echo NA; ") else append("echo NA; ")
            append("echo __BAT__; ")
            append("cat /sys/class/power_supply/battery/voltage_now 2>/dev/null || echo 0; ")
            append("cat /sys/class/power_supply/battery/current_now 2>/dev/null || echo 0; ")
            if (includeProcesses) {
                append("echo __PS__; ps -eo pid,uid,pcpu,rss,comm 2>/dev/null")
            }
        }

        val result = privileged.executeShell(cmd)
        val sections = parseSections(result.output)

        val cpuPercent = parseCpuPercent(sections["__STAT__"].orEmpty())
        val freqs = sections["__FREQ__"].orEmpty().lines().mapNotNull { it.trim().toLongOrNull() }
        val littleMhz = ((freqs.getOrNull(0) ?: 0L) / 1000L).toInt()
        val midMhz = ((freqs.getOrNull(1) ?: 0L) / 1000L).toInt()
        val primeMhz = ((freqs.getOrNull(2) ?: 0L) / 1000L).toInt()

        val memMap = parseMemInfo(sections["__MEM__"].orEmpty())
        val memTotalKb = memMap["MemTotal"] ?: 0L
        val memAvailKb = memMap["MemAvailable"] ?: 0L
        val memCachedKb = memMap["Cached"] ?: 0L
        val swapTotalKb = memMap["SwapTotal"] ?: 0L
        val swapFreeKb = memMap["SwapFree"] ?: 0L

        val gpuLines = sections["__GPU__"].orEmpty().lines().map { it.trim() }
        val gpuPct = parseGpuBusy(gpuLines.getOrNull(0))
        val gpuMhz = parseGpuFreqMhz(gpuLines.getOrNull(1))

        val batLines = sections["__BAT__"].orEmpty().lines().mapNotNull { it.trim().toLongOrNull() }
        val sysWatts = computeWatts(batLines.getOrNull(0) ?: 0L, batLines.getOrNull(1) ?: 0L)

        val processes = if (includeProcesses) parseProcesses(sections["__PS__"].orEmpty()) else emptyList()

        return TelemetrySnapshot(
            privilegeMode = privilegeMode,
            cpuPercent = cpuPercent,
            cpuLittleMhz = littleMhz,
            cpuMidMhz = midMhz,
            cpuPrimeMhz = primeMhz,
            gpuPercent = gpuPct,
            gpuMhz = gpuMhz,
            memTotalKb = memTotalKb,
            memUsedKb = (memTotalKb - memAvailKb).coerceAtLeast(0L),
            memCachedKb = memCachedKb,
            swapTotalKb = swapTotalKb,
            swapUsedKb = (swapTotalKb - swapFreeKb).coerceAtLeast(0L),
            cpuTempC = tempC,
            batteryPercent = batteryFallback.percent,
            batteryWatts = sysWatts ?: batteryFallback.watts,
            batteryCharging = batteryFallback.charging,
            processes = processes,
            processCount = processes.size,
        )
    }

    /** Ends a running Android app (`am force-stop`) or kills a native process (`kill -9`). */
    fun endTask(pid: Int, packageName: String?): Boolean {
        if (!privileged.isAvailable()) return false
        val res = if (!packageName.isNullOrBlank() && packageName.contains('.') && !packageName.startsWith('/')) {
            val escaped = packageName.replace("'", "'\"'\"'")
            privileged.executeShell("am force-stop '$escaped' || kill -9 $pid")
        } else {
            privileged.executeShell("kill -9 $pid")
        }
        return res.succeeded
    }

    /** Reads Android BOOT_COMPLETED receivers for the `Startup apps` tab. */
    fun startupApps(): List<StartupAppInfo> {
        val intent = Intent(Intent.ACTION_BOOT_COMPLETED)
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
            }
        }.getOrDefault(emptyList())

        val seen = HashSet<String>()
        val list = ArrayList<StartupAppInfo>()
        for (ri in receivers) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem && (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
            val state = runCatching { pm.getApplicationEnabledSetting(pkg) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            val enabled = state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER &&
                appInfo.enabled
            list.add(StartupAppInfo(packageName = pkg, label = label, icon = icon, enabled = enabled, isSystem = isSystem))
        }
        return list.sortedWith(compareByDescending<StartupAppInfo> { it.enabled }.thenBy { it.label.lowercase() })
    }

    /** On-demand diagnostic for Settings > Gaming / 120Hz. Never run in a loop. */
    fun readDp120Status(): String {
        val sb = StringBuilder()
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val displays = dm?.displays.orEmpty()
        sb.appendLine("Displays (${displays.size}):")
        for (d in displays) {
            val mode = d.mode
            val label = if (d.displayId == Display.DEFAULT_DISPLAY) "Internal" else "External #${d.displayId}"
            sb.appendLine("  • $label: ${mode.physicalWidth}x${mode.physicalHeight} @ ${mode.refreshRate.roundToInt()} Hz")
        }
        if (!privileged.isAvailable()) {
            sb.appendLine()
            sb.append("Privilege: Limited (connect Root or Shizuku for dp120_ctl & uclamp)")
            return sb.toString().trim()
        }
        val shell = """
            echo "[s23fe_suite.state]"
            cat /dev/s23fe_suite.state 2>/dev/null || echo "(not present)"
            echo "[dp120_ctl]"
            if command -v dp120_ctl >/dev/null 2>&1; then
                dp120_ctl status 2>&1
            elif [ -x /system/bin/dp120_ctl ]; then
                /system/bin/dp120_ctl status 2>&1
            else
                echo "(dp120_ctl not found in PATH)"
            fi
            echo "[top-app uclamp.min]"
            cat /dev/cpuctl/top-app/cpu.uclamp.min 2>/dev/null || echo "(unavailable)"
        """.trimIndent()
        val res = privileged.executeShell(shell)
        sb.appendLine()
        sb.append(if (res.output.isNotBlank()) res.output else "(no output)")
        return sb.toString().trim()
    }

    fun readKernelVersion(): String {
        val osVersion = System.getProperty("os.version")
        if (!privileged.isAvailable()) return osVersion ?: "—"
        val res = privileged.executeShell("uname -r")
        return res.output.takeIf { res.succeeded && it.isNotBlank() } ?: osVersion ?: "—"
    }

    private fun discoverGpuPaths() {
        gpuPathsDiscovered = true
        val probe = """
            for p in /sys/devices/platform/*.sgpu/gpu_busy /sys/devices/platform/*.sgpu/utilisation /sys/class/devfreq/*sgpu*/load /sys/class/devfreq/*gpu*/load; do
                if [ -r "${'$'}p" ]; then echo "BUSY:${'$'}p"; break; fi
            done
            for p in /sys/class/devfreq/*sgpu*/cur_freq /sys/class/devfreq/*gpu*/cur_freq /sys/devices/platform/*.sgpu/cur_freq; do
                if [ -r "${'$'}p" ]; then echo "FREQ:${'$'}p"; break; fi
            done
        """.trimIndent()
        val res = privileged.executeShell(probe)
        for (line in res.output.lines()) {
            when {
                line.startsWith("BUSY:") -> gpuBusyPath = line.removePrefix("BUSY:").trim().takeIf { it.isNotEmpty() }
                line.startsWith("FREQ:") -> gpuFreqPath = line.removePrefix("FREQ:").trim().takeIf { it.isNotEmpty() }
            }
        }
    }

    private fun parseSections(output: String): Map<String, String> {
        val result = HashMap<String, StringBuilder>()
        var current: String? = null
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("__") && trimmed.endsWith("__") && trimmed.length <= 12) {
                current = trimmed
                result.getOrPut(trimmed) { StringBuilder() }
                continue
            }
            val key = current ?: continue
            result[key]?.append(line)?.append('\n')
        }
        return result.mapValues { it.value.toString().trim() }
    }

    private fun parseCpuPercent(statLine: String): Float {
        val tokens = statLine.trim().split(Regex("\\s+"))
        if (tokens.size < 5 || tokens[0] != "cpu") return 0f
        val values = tokens.drop(1).mapNotNull { it.toLongOrNull() }
        if (values.size < 4) return 0f
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()
        val dTotal = total - prevCpuTotal
        val dIdle = idle - prevCpuIdle
        val pct = if (prevCpuTotal > 0L && dTotal > 0L) {
            ((dTotal - dIdle).toFloat() / dTotal.toFloat() * 100f).coerceIn(0f, 100f)
        } else {
            0f
        }
        prevCpuTotal = total
        prevCpuIdle = idle
        return pct
    }

    private fun parseMemInfo(raw: String): Map<String, Long> {
        val map = HashMap<String, Long>()
        for (line in raw.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            val kb = line.substring(colon + 1).trim().substringBefore(' ').toLongOrNull() ?: continue
            map[key] = kb
        }
        return map
    }

    private fun parseGpuBusy(raw: String?): Float? {
        if (raw.isNullOrBlank() || raw == "NA") return null
        val cleaned = raw.substringBefore('@').substringBefore('%').trim()
        return cleaned.toFloatOrNull()?.coerceIn(0f, 100f)
    }

    private fun parseGpuFreqMhz(raw: String?): Int? {
        if (raw.isNullOrBlank() || raw == "NA") return null
        val num = raw.trim().toLongOrNull() ?: return null
        return when {
            num >= 10_000_000L -> (num / 1_000_000L).toInt() // Hz -> MHz
            num >= 10_000L -> (num / 1_000L).toInt() // kHz -> MHz
            else -> num.toInt() // already MHz
        }
    }

    private fun computeWatts(voltageRaw: Long, currentRaw: Long): Float? {
        if (voltageRaw <= 0L || currentRaw == 0L) return null
        val volts = if (voltageRaw > 10_000L) voltageRaw / 1_000_000.0 else voltageRaw / 1_000.0
        val absI = abs(currentRaw).toDouble()
        // Samsung S23 FE exposes µA (~100_000..6_000_000) or mA (~100..6_000).
        val amps = if (absI > 10_000.0) absI / 1_000_000.0 else absI / 1_000.0
        return (volts * amps).toFloat()
    }

    private fun parseProcesses(raw: String): List<ProcessRow> {
        val rows = ArrayList<ProcessRow>()
        val lines = raw.lineSequence().drop(1)
        for (line in lines) {
            val parts = line.trim().split(Regex("\\s+"), limit = 5)
            if (parts.size < 5) continue
            val pid = parts[0].toIntOrNull() ?: continue
            val uid = parts[1].toIntOrNull() ?: 0
            val cpu = parts[2].toFloatOrNull() ?: 0f
            val rssKb = parts[3].toLongOrNull() ?: 0L
            val comm = parts[4].trim()
            if (comm.isEmpty()) continue
            val isUserApp = uid >= 10_000 && comm.contains('.')
            val pkg = if (isUserApp) comm.substringBefore(':') else null
            val meta = pkg?.let { resolveAppMeta(it) }
            rows.add(
                ProcessRow(
                    pid = pid,
                    uid = uid,
                    name = meta?.first ?: comm,
                    command = comm,
                    packageName = pkg,
                    icon = meta?.second,
                    cpuPercent = cpu.coerceIn(0f, 800f),
                    rssKb = rssKb,
                    isApp = isUserApp,
                ),
            )
        }
        return rows.sortedWith(compareByDescending<ProcessRow> { it.cpuPercent }.thenByDescending { it.rssKb })
    }

    private fun resolveAppMeta(pkg: String): Pair<String, Drawable?> {
        appMetaCache[pkg]?.let { return it }
        val pair = runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            val label = pm.getApplicationLabel(info).toString()
            val icon = pm.getApplicationIcon(info)
            label to icon
        }.getOrDefault(pkg to null)
        appMetaCache[pkg] = pair
        return pair
    }

    private data class BatteryFallback(val percent: Int, val watts: Float?, val charging: Boolean)

    private fun readBatteryFallback(): BatteryFallback {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else 100
        val mv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val ua = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val watts = computeWatts(mv.toLong() * 1000L, ua.toLong())
        return BatteryFallback(pct, watts, charging)
    }

    data class ProcessRow(
        val pid: Int,
        val uid: Int,
        val name: String,
        val command: String,
        val packageName: String?,
        val icon: Drawable?,
        val cpuPercent: Float,
        val rssKb: Long,
        val isApp: Boolean,
    )

    data class StartupAppInfo(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val enabled: Boolean,
        val isSystem: Boolean,
    )

    data class TelemetrySnapshot(
        val privilegeMode: String,
        val cpuPercent: Float,
        val cpuLittleMhz: Int,
        val cpuMidMhz: Int,
        val cpuPrimeMhz: Int,
        val gpuPercent: Float?,
        val gpuMhz: Int?,
        val memTotalKb: Long,
        val memUsedKb: Long,
        val memCachedKb: Long,
        val swapTotalKb: Long,
        val swapUsedKb: Long,
        val cpuTempC: Double?,
        val batteryPercent: Int,
        val batteryWatts: Float?,
        val batteryCharging: Boolean,
        val processes: List<ProcessRow>,
        val processCount: Int,
    )
}
