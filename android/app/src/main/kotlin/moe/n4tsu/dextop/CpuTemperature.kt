package moe.n4tsu.dextop

import android.os.SystemClock
import java.io.File
import java.util.Locale

internal object CpuTemperature {
    private val includedPrefixes = listOf("cpu", "cpullc", "big", "mid", "little", "soc")
    private val excludedTypeMarkers = listOf("trip", "bcl", "limit", "threshold", "alarm", "critical")
    private const val CACHE_TTL_MS = 1000L

    @Volatile private var cachedAtMs = 0L
    @Volatile private var cachedValue: Double? = null

    fun readCelsius(): Double? {
        val now = SystemClock.elapsedRealtime()
        if (cachedAtMs != 0L && now - cachedAtMs < CACHE_TTL_MS) return cachedValue
        val zones = File("/sys/class/thermal").listFiles { file ->
            file.name.startsWith("thermal_zone")
        }.orEmpty()
        val candidates = zones.mapNotNull { zone ->
            val type = runCatching { File(zone, "type").readText().trim().lowercase(Locale.US) }.getOrNull()
                ?: return@mapNotNull null
            // Thermal trip zones expose shutdown/throttling thresholds (often
            // 95–120 °C), not the current sensor temperature.
            if (includedPrefixes.none(type::startsWith)) return@mapNotNull null
            if (excludedTypeMarkers.any(type::contains)) return@mapNotNull null
            val raw = runCatching { File(zone, "temp").readText().trim().toDouble() }.getOrNull()
                ?: return@mapNotNull null
            val celsius = if (raw >= 1000.0) raw / 1000.0 else raw
            celsius.takeIf { it in -20.0..150.0 }
        }
        return candidates.maxOrNull().also {
            cachedValue = it
            cachedAtMs = now
        }
    }

    fun formatted(): String = readCelsius()?.let { String.format(Locale.US, "%.1f °C", it) } ?: "-- °C"
}
