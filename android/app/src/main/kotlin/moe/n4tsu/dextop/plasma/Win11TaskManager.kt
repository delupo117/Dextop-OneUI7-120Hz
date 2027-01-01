package moe.n4tsu.dextop.plasma

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Native Windows 11 Task Manager clone (`Ctrl+Shift+Esc`).
 *
 * Strict Zero-Idle contract (`anti-cagada`):
 * Polling runs exclusively inside `LaunchedEffect(Unit)` within [Content].
 * Because `BookWindowFrame` unmounts [Content] when closed or minimized,
 * polling stops immediately (0% CPU / 0 wakeups in background).
 */
internal class Win11TaskManagerContent(
    private val context: Context,
    private val host: BookHost,
) {
    private val telemetry = Win11Telemetry(context)

    private var activeTab by mutableStateOf("processes")
    private var query by mutableStateOf("")
    private var sortKey by mutableStateOf(SortKey.CPU)
    private var sortAsc by mutableStateOf(false)
    private var selectedPid by mutableStateOf<Int?>(null)
    private var pendingConfirm by mutableStateOf<Win11Telemetry.ProcessRow?>(null)
    private var paused by mutableStateOf(false)
    private var statusMessage by mutableStateOf<String?>(null)

    private var snapshot by mutableStateOf<Win11Telemetry.TelemetrySnapshot?>(null)
    private var startupList by mutableStateOf<List<Win11Telemetry.StartupAppInfo>>(emptyList())

    private val cpuHistory = mutableStateListOf<Float>()
    private val memHistory = mutableStateListOf<Float>()
    private val gpuHistory = mutableStateListOf<Float>()
    private val powerHistory = mutableStateListOf<Float>()

    private enum class SortKey { NAME, PID, CPU, MEMORY }

    fun selectTab(tab: String) {
        activeTab = when (tab.lowercase()) {
            "performance", "perf" -> "performance"
            "startup", "startup_apps" -> "startup"
            "details" -> "details"
            else -> "processes"
        }
    }

    @Composable
    fun Content() {
        val accent = Color(BookStore.accentColorArgb(context))
        val dark = BookStore.visualThemeMode(context) != "fluent_light"
        val bg = if (dark) Color(0xFF1F1F1F) else Color(0xFFF3F3F3)
        val sidebarBg = if (dark) Color(0xFF1A1A1A) else Color(0xFFEAEAEA)
        val cardBg = if (dark) Color(0xFF2B2B2B) else Color(0xFFFFFFFF)
        val borderCol = if (dark) Color(0x1FFFFFFF) else Color(0x18000000)
        val onSurface = if (dark) Color(0xFFF3F3F3) else Color(0xFF1A1A1A)
        val onMuted = if (dark) Color(0xFFB5B5B5) else Color(0xFF5C5C5C)

        // Zero-Idle polling loop: dies automatically when Task Manager leaves composition.
        LaunchedEffect(Unit) {
            while (isActive) {
                if (!paused) {
                    val needProcs = activeTab == "processes" || activeTab == "details"
                    val next = withContext(Dispatchers.IO) { telemetry.sample(includeProcesses = needProcs) }
                    snapshot = next
                    pushSample(cpuHistory, next.cpuPercent)
                    val memPct = if (next.memTotalKb > 0L) (next.memUsedKb.toFloat() / next.memTotalKb * 100f) else 0f
                    pushSample(memHistory, memPct)
                    pushSample(gpuHistory, next.gpuPercent ?: 0f)
                    pushSample(powerHistory, ((next.batteryWatts ?: 0f) / 25f * 100f).coerceIn(0f, 100f))
                }
                delay(if (activeTab == "performance") 1000L else 1500L)
            }
        }

        LaunchedEffect(activeTab) {
            if (activeTab == "startup" && startupList.isEmpty()) {
                startupList = withContext(Dispatchers.IO) { telemetry.startupApps() }
            }
        }

        val current = snapshot
        Row(Modifier.fillMaxSize().background(bg)) {
            // Left Win11 navigation rail
            Column(
                Modifier.width(196.dp).fillMaxHeight().background(sidebarBg).padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Task Manager",
                    color = onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
                NavRailItem("processes", "grid_view", "Processes", accent, onSurface, onMuted)
                NavRailItem("performance", "monitoring", "Performance", accent, onSurface, onMuted)
                NavRailItem("startup", "bolt", "Startup apps", accent, onSurface, onMuted)
                NavRailItem("details", "list_alt", "Details", accent, onSurface, onMuted)

                Spacer(Modifier.weight(1f))
                val mode = current?.privilegeMode ?: telemetry.privilegeMode
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Column {
                        Text("Backend", color = onMuted, fontSize = 11.sp)
                        Text(
                            mode,
                            color = if (mode == "Limited") Color(0xFFFFB74D) else accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // Main content area
            Column(Modifier.weight(1f).fillMaxHeight().padding(16.dp)) {
                TopBar(current, accent, cardBg, borderCol, onSurface, onMuted)
                if (current?.privilegeMode == "Limited") {
                    Box(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(8.dp)).background(Color(0x33FFB74D))
                            .border(1.dp, Color(0x66FFB74D), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "Limited mode: grant Root (su) or start Shizuku for live CPU/GPU/process telemetry and End task.",
                            color = onSurface,
                            fontSize = 12.sp,
                        )
                    }
                }
                statusMessage?.let { msg ->
                    Text(
                        msg,
                        color = accent,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                when (activeTab) {
                    "performance" -> PerformanceView(current, accent, cardBg, borderCol, onSurface, onMuted)
                    "startup" -> StartupView(accent, cardBg, borderCol, onSurface, onMuted)
                    "details" -> ProcessTable(current, detailsMode = true, accent, cardBg, borderCol, onSurface, onMuted)
                    else -> ProcessTable(current, detailsMode = false, accent, cardBg, borderCol, onSurface, onMuted)
                }
            }
        }

        pendingConfirm?.let { proc ->
            AlertDialog(
                onDismissRequest = { pendingConfirm = null },
                title = { Text("End system process?") },
                text = { Text("${proc.name} (PID ${proc.pid}, UID ${proc.uid}) looks like a system process. Killing it may destabilize Android.") },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC42B1C)),
                        onClick = {
                            pendingConfirm = null
                            runEndTask(proc)
                        },
                    ) { Text("End task", color = Color.White) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingConfirm = null }) { Text("Cancel") }
                },
            )
        }
    }

    @Composable
    private fun NavRailItem(id: String, symbol: String, label: String, accent: Color, onSurface: Color, onMuted: Color) {
        val selected = activeTab == id
        Row(
            Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(6.dp))
                .background(if (selected) Color(0x18FFFFFF) else Color.Transparent)
                .clickable { activeTab = id; statusMessage = null }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.width(3.dp).height(18.dp).clip(CircleShape)
                    .background(if (selected) accent else Color.Transparent),
            )
            Sym(symbol, if (selected) accent else onMuted, 18.dp, filled = selected)
            Text(
                label,
                color = if (selected) onSurface else onMuted,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun TopBar(
        current: Win11Telemetry.TelemetrySnapshot?,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
    ) {
        val title = when (activeTab) {
            "performance" -> "Performance"
            "startup" -> "Startup apps"
            "details" -> "Details"
            else -> "Processes"
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))

            if (activeTab == "processes" || activeTab == "details" || activeTab == "startup") {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Type a name, publisher, or PID", fontSize = 12.sp, color = onMuted) },
                    singleLine = true,
                    modifier = Modifier.width(240.dp).height(46.dp).border(1.dp, borderCol, RoundedCornerShape(6.dp)),
                    shape = RoundedCornerShape(6.dp),
                    leadingIcon = { Sym("search", onMuted, 16.dp) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = cardBg,
                        unfocusedContainerColor = cardBg,
                        focusedIndicatorColor = accent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = onSurface,
                        unfocusedTextColor = onSurface,
                    ),
                )
            }

            if (activeTab == "processes" || activeTab == "details") {
                val target = current?.processes?.firstOrNull { it.pid == selectedPid }
                ActionButton(
                    label = "End task",
                    enabled = target != null && current.privilegeMode != "Limited",
                    accent = Color(0xFFC42B1C),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    onSurface = onSurface,
                ) {
                    if (target != null) {
                        if (target.uid < 10_000) pendingConfirm = target else runEndTask(target)
                    }
                }
            }

            ActionButton(
                label = if (paused) "Resume" else "Pause",
                enabled = true,
                accent = accent,
                cardBg = cardBg,
                borderCol = borderCol,
                onSurface = onSurface,
            ) { paused = !paused }
        }
    }

    @Composable
    private fun ActionButton(
        label: String,
        enabled: Boolean,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onClick: () -> Unit,
    ) {
        Box(
            Modifier.height(34.dp).clip(RoundedCornerShape(6.dp))
                .background(if (enabled) cardBg else cardBg.copy(alpha = 0.5f))
                .border(1.dp, if (enabled) borderCol else Color.Transparent, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (enabled) onSurface else onSurface.copy(alpha = 0.4f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable
    private fun ProcessTable(
        current: Win11Telemetry.TelemetrySnapshot?,
        detailsMode: Boolean,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
    ) {
        val needle = query.trim().lowercase()
        val raw = current?.processes.orEmpty().filter {
            needle.isEmpty() || it.name.lowercase().contains(needle) || it.command.lowercase().contains(needle) || it.pid.toString().contains(needle)
        }
        val sorted = when (sortKey) {
            SortKey.NAME -> if (sortAsc) raw.sortedBy { it.name.lowercase() } else raw.sortedByDescending { it.name.lowercase() }
            SortKey.PID -> if (sortAsc) raw.sortedBy { it.pid } else raw.sortedByDescending { it.pid }
            SortKey.CPU -> if (sortAsc) raw.sortedBy { it.cpuPercent } else raw.sortedByDescending { it.cpuPercent }
            SortKey.MEMORY -> if (sortAsc) raw.sortedBy { it.rssKb } else raw.sortedByDescending { it.rssKb }
        }

        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))) {
            // Header row
            Row(
                Modifier.fillMaxWidth().background(Color(0x14FFFFFF)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SortHeader(if (detailsMode) "Image name" else "Name", SortKey.NAME, Modifier.weight(2.2f), onMuted, accent)
                if (detailsMode) SortHeader("PID", SortKey.PID, Modifier.width(72.dp), onMuted, accent)
                if (detailsMode) Text("UID", color = onMuted, fontSize = 12.sp, modifier = Modifier.width(72.dp))
                SortHeader(
                    String.format(Locale.US, "CPU %.0f%%", current?.cpuPercent ?: 0f),
                    SortKey.CPU,
                    Modifier.width(96.dp),
                    onMuted,
                    accent,
                )
                val memPct = if ((current?.memTotalKb ?: 0L) > 0L) current!!.memUsedKb * 100 / current.memTotalKb else 0
                SortHeader("Memory $memPct%", SortKey.MEMORY, Modifier.width(116.dp), onMuted, accent)
            }

            if (sorted.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (current == null) "Sampling..." else "No matching processes",
                        color = onMuted,
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(sorted, key = { it.pid }) { proc ->
                        val selected = selectedPid == proc.pid
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
                                .clickable { selectedPid = proc.pid }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(2.2f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (proc.icon != null) DrawableIcon(proc.icon, 20.dp)
                                else Sym(if (proc.isApp) "apps" else "memory", onMuted, 18.dp)
                                Text(
                                    if (detailsMode) proc.command else proc.name,
                                    color = onSurface,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (detailsMode) {
                                Text(proc.pid.toString(), color = onMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(72.dp))
                                Text(proc.uid.toString(), color = onMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(72.dp))
                            }
                            Text(
                                String.format(Locale.US, "%.1f%%", proc.cpuPercent),
                                color = if (proc.cpuPercent >= 25f) Color(0xFFFFB74D) else onSurface,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(96.dp),
                            )
                            Text(
                                String.format(Locale.US, "%.1f MB", proc.rssKb / 1024f),
                                color = onSurface,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(116.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SortHeader(label: String, key: SortKey, modifier: Modifier, onMuted: Color, accent: Color) {
        val active = sortKey == key
        val arrow = if (!active) "" else if (sortAsc) " ▲" else " ▼"
        Text(
            "$label$arrow",
            color = if (active) accent else onMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = modifier.clickable {
                if (sortKey == key) sortAsc = !sortAsc else { sortKey = key; sortAsc = false }
            },
        )
    }

    @Composable
    private fun PerformanceView(
        current: Win11Telemetry.TelemetrySnapshot?,
        accent: Color,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricGraphCard(
                    title = "CPU",
                    subtitle = "Exynos 2200 (s5e9925)",
                    value = String.format(Locale.US, "%.1f%%", current?.cpuPercent ?: 0f),
                    samples = cpuHistory,
                    strokeColor = accent,
                    modifier = Modifier.weight(1f),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    onSurface = onSurface,
                    onMuted = onMuted,
                    footer = "L ${current?.cpuLittleMhz ?: 0} · M ${current?.cpuMidMhz ?: 0} · P ${current?.cpuPrimeMhz ?: 0} MHz",
                )
                val memUsedGb = (current?.memUsedKb ?: 0L) / (1024f * 1024f)
                val memTotalGb = (current?.memTotalKb ?: 1L) / (1024f * 1024f)
                val memPct = if ((current?.memTotalKb ?: 0L) > 0L) current!!.memUsedKb * 100f / current.memTotalKb else 0f
                MetricGraphCard(
                    title = "Memory",
                    subtitle = String.format(Locale.US, "%.1f / %.1f GB", memUsedGb, memTotalGb),
                    value = String.format(Locale.US, "%.0f%%", memPct),
                    samples = memHistory,
                    strokeColor = Color(0xFFB388FF),
                    modifier = Modifier.weight(1f),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    onSurface = onSurface,
                    onMuted = onMuted,
                    footer = String.format(Locale.US, "Cached %.1f GB · Swap %.1f GB", (current?.memCachedKb ?: 0L) / 1048576f, (current?.swapUsedKb ?: 0L) / 1048576f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricGraphCard(
                    title = "GPU",
                    subtitle = "AMD Xclipse 920 (sgpu)",
                    value = current?.gpuPercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "N/A",
                    samples = gpuHistory,
                    strokeColor = Color(0xFF4DD0E1),
                    modifier = Modifier.weight(1f),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    onSurface = onSurface,
                    onMuted = onMuted,
                    footer = "Clock: ${current?.gpuMhz?.let { "$it MHz" } ?: "—"}",
                )
                val wattsText = current?.batteryWatts?.let { String.format(Locale.US, "%.2f W", it) } ?: "—"
                val chargeLabel = if (current?.batteryCharging == true) "Charging" else "Discharging"
                MetricGraphCard(
                    title = "Battery & Power",
                    subtitle = "${current?.batteryPercent ?: 100}% · $chargeLabel",
                    value = wattsText,
                    samples = powerHistory,
                    strokeColor = Color(0xFF81C784),
                    modifier = Modifier.weight(1f),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    onSurface = onSurface,
                    onMuted = onMuted,
                    footer = "CPU Temp: ${current?.cpuTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"}",
                )
            }

            // Summary KPI strip
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                KpiItem("Processes", (current?.processCount ?: 0).toString(), onSurface, onMuted)
                KpiItem("CPU Temp", current?.cpuTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—", onSurface, onMuted)
                KpiItem("Prime Core", "${current?.cpuPrimeMhz ?: 0} MHz", onSurface, onMuted)
                KpiItem("Power Draw", current?.batteryWatts?.let { String.format(Locale.US, "%.2f W", it) } ?: "—", onSurface, onMuted)
            }
        }
    }

    @Composable
    private fun MetricGraphCard(
        title: String,
        subtitle: String,
        value: String,
        samples: List<Float>,
        strokeColor: Color,
        modifier: Modifier,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
        footer: String,
    ) {
        Column(
            modifier.clip(RoundedCornerShape(8.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp)).padding(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, color = onMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(value, color = strokeColor, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Canvas(
                Modifier.fillMaxWidth().height(92.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x18000000))
                    .border(1.dp, strokeColor.copy(alpha = 0.35f), RoundedCornerShape(4.dp)),
            ) {
                val w = size.width
                val h = size.height
                val gridColor = strokeColor.copy(alpha = 0.14f)
                for (i in 1..3) {
                    val y = h * i / 4f
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                for (i in 1..5) {
                    val x = w * i / 6f
                    drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
                if (samples.size >= 2) {
                    val step = w / 59f
                    val startOffset = (60 - samples.size).coerceAtLeast(0)
                    val linePath = Path()
                    val fillPath = Path()
                    samples.forEachIndexed { idx, pct ->
                        val x = (startOffset + idx) * step
                        val y = h - (pct.coerceIn(0f, 100f) / 100f) * h
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    val lastX = (startOffset + samples.lastIndex) * step
                    fillPath.lineTo(lastX, h)
                    fillPath.close()
                    drawPath(fillPath, strokeColor.copy(alpha = 0.16f))
                    drawPath(linePath, strokeColor, style = Stroke(width = 2.2f))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(footer, color = onMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }

    @Composable
    private fun KpiItem(label: String, value: String, onSurface: Color, onMuted: Color) {
        Column {
            Text(label, color = onMuted, fontSize = 11.sp)
            Text(value, color = onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
        }
    }

    @Composable
    private fun StartupView(accent: Color, cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color) {
        val needle = query.trim().lowercase()
        val shown = startupList.filter { needle.isEmpty() || it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle) }
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))) {
            Row(Modifier.fillMaxWidth().background(Color(0x14FFFFFF)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text("App", color = onMuted, fontSize = 12.sp, modifier = Modifier.weight(2f))
                Text("Package", color = onMuted, fontSize = 12.sp, modifier = Modifier.weight(1.6f))
                Text("Status", color = onMuted, fontSize = 12.sp, modifier = Modifier.width(88.dp))
                Text("Action", color = onMuted, fontSize = 12.sp, modifier = Modifier.width(80.dp))
            }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No user boot receivers found", color = onMuted, fontSize = 13.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.packageName }) { item ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(2f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DrawableIcon(item.icon, 22.dp)
                                Text(item.label, color = onSurface, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(item.packageName, color = onMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.6f))
                            Text(
                                if (item.enabled) "Enabled" else "Disabled",
                                color = if (item.enabled) Color(0xFF81C784) else onMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.width(88.dp),
                            )
                            Text(
                                "App Info",
                                color = accent,
                                fontSize = 12.sp,
                                modifier = Modifier.width(80.dp).clickable { host.appInfo(item.packageName) },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun runEndTask(proc: Win11Telemetry.ProcessRow) {
        host.background {
            val ok = telemetry.endTask(proc.pid, proc.packageName)
            statusMessage = if (ok) "Ended ${proc.name} (PID ${proc.pid})" else "Failed to end ${proc.name}"
            if (ok && selectedPid == proc.pid) selectedPid = null
        }
    }

    private fun pushSample(list: MutableList<Float>, value: Float) {
        if (list.size >= 60) list.removeAt(0)
        list.add(value.coerceIn(0f, 100f))
    }
}
