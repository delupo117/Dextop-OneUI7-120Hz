package moe.n4tsu.dextop

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.widget.TextView

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

internal class PerformanceHud(
    context: Context,
    private val inputMode: () -> String
) : TextView(context), Choreographer.FrameCallback {
    private var frames = 0
    private var windowStarted = SystemClock.elapsedRealtime()
    @Volatile private var measuredFps = 0.0
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private var poller: ScheduledExecutorService? = null

    @Volatile private var cachedBatteryPercent = 0
    @Volatile private var cachedPower = "-- W"
    @Volatile private var cachedTemp = "-- °C"
    @Volatile private var cachedUsedMemoryMb = 0L

    init {
        setTextColor(Color.WHITE)
        textSize = 12f
        gravity = Gravity.START
        setPadding(20, 12, 20, 12)
        background = GradientDrawable().apply {
            setColor(Color.argb(190, 20, 20, 24))
            cornerRadius = 18f
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        windowStarted = SystemClock.elapsedRealtime()
        frames = 0
        startTelemetryPoller()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(this)
        stopTelemetryPoller()
        super.onDetachedFromWindow()
    }

    private fun startTelemetryPoller() {
        stopTelemetryPoller()
        val executor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "DextopPerfHud").apply { isDaemon = true }
        }
        executor.scheduleWithFixedDelay({
            runCatching {
                val runtime = Runtime.getRuntime()
                cachedUsedMemoryMb = (runtime.totalMemory() - runtime.freeMemory()) / 1048576
                cachedBatteryPercent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    .coerceIn(0, 100)
                val currentMicroamps = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                val voltageMillivolts = context.registerReceiver(null, batteryFilter)
                    ?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
                val watts = kotlin.math.abs(currentMicroamps.toDouble()) * voltageMillivolts / 1_000_000_000.0
                cachedPower = if (currentMicroamps != Int.MIN_VALUE && voltageMillivolts > 0) {
                    "%.2f W".format(watts)
                } else {
                    "-- W"
                }
                cachedTemp = CpuTemperature.formatted()
            }
        }, 0L, 1000L, TimeUnit.MILLISECONDS)
        poller = executor
    }

    private fun stopTelemetryPoller() {
        poller?.shutdownNow()
        poller = null
    }

    override fun doFrame(frameTimeNanos: Long) {
        frames++
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - windowStarted
        if (elapsed >= 1000) {
            measuredFps = frames * 1000.0 / elapsed
            frames = 0
            windowStarted = now
            val localizedInputMode = when (val mode = inputMode()) {
                "mouse" -> NativeStrings.text("nativeInputMouse")
                "touch" -> NativeStrings.text("nativeInputTouch")
                "trackpad" -> NativeStrings.text("nativeInputTrackpad")
                "idle" -> NativeStrings.text("nativeInputIdle")
                else -> mode
            }
            text = NativeStrings.text("nativePerformanceHudFormat").format(
                measuredFps,
                cachedUsedMemoryMb,
                cachedBatteryPercent,
                cachedPower,
                localizedInputMode,
                cachedTemp
            )
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun fps(): Double = measuredFps
}
