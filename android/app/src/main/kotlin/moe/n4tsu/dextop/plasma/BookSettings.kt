@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.n4tsu.dextop.plasma

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.InputDevice
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** A search field in Book's pill style (kept `internal` for compatibility). */
@Composable
internal fun SearchPill(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        placeholder = { Text(placeholder, fontSize = 13.sp) },
        leadingIcon = { Sym("search", colors.onSurfaceVariant, 18.dp) },
        trailingIcon = if (value.isNotEmpty()) ({ BookIconButton("close", { onChange("") }) }) else null,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHighest,
            unfocusedContainerColor = colors.surfaceContainerHighest,
            focusedIndicatorColor = colors.primary,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** A navigation entry of a left pane (kept `internal` for compatibility). */
@Composable
internal fun NavCard(symbol: String, title: String, summary: String?, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var hovered by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    selected -> Color(0x1EFFFFFF)
                    hovered -> colors.surfaceContainerHighest
                    else -> Color.Transparent
                },
            )
            .pointerButtons(onHover = { hovered = it })
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.width(3.dp).height(16.dp).clip(CircleShape)
                .background(if (selected) colors.primary else Color.Transparent),
        )
        Sym(symbol, if (selected) colors.primary else colors.onSurfaceVariant, 20.dp, filled = selected)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary != null) Text(
                summary,
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Windows 11 Settings clone for Dextop Book.
 * Compatible with legacy page IDs (`style`, `taskbar`, `statusbar`, `desktop`, `widgets`, `windows`, `experimental`).
 */
internal class BookSettingsContent(
    private val context: Context,
    private val host: BookHost,
    private val widgets: BookAppWidgets,
    private val removeWidget: (Int) -> Unit,
    private val linuxInstalled: () -> Boolean,
) {
    private val telemetry = Win11Telemetry(context)

    private var _page by mutableStateOf("system")
    var page: String
        get() = _page
        set(value) { _page = resolvePage(value) }

    private var query by mutableStateOf("")
    private var appSearch by mutableStateOf("")
    private var gamePkgSearch by mutableStateOf("")
    private var dp120Output by mutableStateOf<String?>(null)
    private var kernelVersion by mutableStateOf<String?>(null)
    private var tick by mutableIntStateOf(0)

    /** The store changed (from the desktop or here). */
    fun changed() { tick++ }

    private fun resolvePage(raw: String): String = when (raw.lowercase()) {
        "style", "taskbar", "widgets", "personalize" -> "personalize"
        "statusbar", "desktop", "system", "display" -> "system"
        "bluetooth", "devices" -> "devices"
        "apps" -> "apps"
        "windows", "gaming", "120hz" -> "gaming"
        "experimental", "about" -> "about"
        else -> "system"
    }

    private class Page(val id: String, val symbol: String, val title: String, val tint: Color)

    private val pages
        get() = listOf(
            Page("system", "computer", "System", Color(0xFF4CC2FF)),
            Page("devices", "bluetooth", "Bluetooth & devices", Color(0xFF5EA0EF)),
            Page("personalize", "palette", "Personalize", Color(0xFFFF8C69)),
            Page("apps", "apps", "Apps", Color(0xFF60CDFF)),
            Page("gaming", "sports_esports", "Gaming / 120Hz", Color(0xFF6CCB5F)),
            Page("about", "info", "About", Color(0xFFB0BEC5)),
        )

    private val searchIndex
        get() = listOf(
            "system" to "Display Scale Resolution",
            "system" to "Refresh Rate 120Hz",
            "system" to "Default Launcher Home",
            "system" to "Status Bar Live Activity Battery",
            "system" to "Desktop Icons",
            "devices" to "Mouse Pointer",
            "devices" to "DualSense Gamepad 054c:0ce6",
            "devices" to "USB Hub DisplayPort Alt-Mode",
            "devices" to "Bluetooth",
            "personalize" to "Theme Dark Light Liquid Glass",
            "personalize" to "Transparency Blur effects",
            "personalize" to "Accent color",
            "personalize" to "Wallpaper Background",
            "personalize" to "Taskbar Center Left Auto-hide",
            "personalize" to "Widgets",
            "apps" to "Installed apps Pin",
            "gaming" to "Game Focus Mode",
            "gaming" to "dp120_ctl Telemetry uclamp",
            "gaming" to "Virtual Desktops Animations",
            "about" to "Exynos 2200 One UI 7 Kernel Root Shizuku",
        )

    private val settings get() = host.settings()
    private fun apply(next: PlasmaSettings) { host.applySettings(next); tick++ }

    @Composable
    fun Content() {
        @Suppress("UNUSED_EXPRESSION") tick
        val dark = BookStore.visualThemeMode(context) != "fluent_light"
        val accent = Color(BookStore.accentColorArgb(context))
        val sidebarBg = if (dark) Color(0xFF1E1E1E) else Color(0xFFF3F3F3)
        val mainBg = if (dark) Color(0xFF191919) else Color(0xFFF9F9F9)
        val cardBg = if (dark) Color(0xFF2B2B2B) else Color(0xFFFFFFFF)
        val borderCol = if (dark) Color(0x18FFFFFF) else Color(0x14000000)
        val onSurface = if (dark) Color(0xFFF3F3F3) else Color(0xFF1A1A1A)
        val onMuted = if (dark) Color(0xFFB5B5B5) else Color(0xFF5C5C5C)

        Row(Modifier.fillMaxSize().background(mainBg)) {
            // Left Win11 Settings Sidebar
            Column(
                Modifier.width(276.dp).fillMaxHeight().background(sidebarBg).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Local account header (matches screen_2.webp)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(if (dark) Color(0xFF3A3A3A) else Color(0xFFDADADA)),
                        contentAlignment = Alignment.Center,
                    ) { Sym("person", onSurface, 26.dp) }
                    Column {
                        Text("This PC", color = onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Local Account", color = onMuted, fontSize = 12.sp)
                    }
                }

                SearchPill(query, { query = it }, "Find a setting")
                Spacer(Modifier.height(2.dp))

                LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(pages, key = { it.id }) { p ->
                        val selected = query.isEmpty() && _page == p.id
                        Row(
                            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (selected) Color(0x1CFFFFFF) else Color.Transparent)
                                .clickable { _page = p.id; query = "" }
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.width(3.dp).height(16.dp).clip(CircleShape)
                                    .background(if (selected) accent else Color.Transparent),
                            )
                            Sym(p.symbol, p.tint, 20.dp, filled = selected)
                            Text(
                                p.title,
                                color = onSurface,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Right content pane
            Box(Modifier.weight(1f).fillMaxHeight().background(mainBg)) {
                AnimatedContent(
                    if (query.isNotEmpty()) "search" else _page,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "settingsPage",
                ) { shown ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (shown == "search") {
                            SearchResults(cardBg, borderCol, onSurface, onMuted, accent)
                        } else {
                            val title = pages.firstOrNull { it.id == shown }?.title.orEmpty()
                            Text(title, color = onSurface, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                            when (shown) {
                                "system" -> SystemPage(dark, cardBg, borderCol, onSurface, onMuted, accent)
                                "devices" -> DevicesPage(cardBg, borderCol, onSurface, onMuted, accent)
                                "personalize" -> PersonalizePage(dark, cardBg, borderCol, onSurface, onMuted, accent)
                                "apps" -> AppsPage(cardBg, borderCol, onSurface, onMuted, accent)
                                "gaming" -> GamingPage(cardBg, borderCol, onSurface, onMuted, accent)
                                else -> AboutPage(cardBg, borderCol, onSurface, onMuted, accent)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SearchResults(cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val needle = query.trim().lowercase()
        val hits = searchIndex.filter { (_, label) -> label.lowercase().contains(needle) } +
            pages.filter { it.title.lowercase().contains(needle) }.map { it.id to it.title }
        Text("Search results", color = onSurface, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
        if (hits.isEmpty()) {
            Text("No matching settings", color = onMuted, fontSize = 14.sp)
            return
        }
        hits.distinct().forEach { (id, label) ->
            val p = pages.first { it.id == id }
            Win11Card(label, p.title, p.symbol, cardBg, borderCol, onSurface, onMuted, onClick = { _page = id; query = "" }) {
                Sym("chevron_right", onMuted, 18.dp)
            }
        }
    }

    @Composable
    private fun Win11Section(title: String, onSurface: Color) {
        Text(title, color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    }

    @Composable
    private fun Win11Card(
        title: String,
        summary: String?,
        symbol: String,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
        onClick: (() -> Unit)? = null,
        trailing: @Composable () -> Unit = {},
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Sym(symbol, onSurface, 22.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (!summary.isNullOrBlank()) Text(summary, color = onMuted, fontSize = 12.sp)
            }
            trailing()
        }
    }

    @Composable
    private fun Win11SwitchCard(
        title: String,
        summary: String?,
        symbol: String,
        checked: Boolean,
        cardBg: Color,
        borderCol: Color,
        onSurface: Color,
        onMuted: Color,
        accent: Color,
        onChange: (Boolean) -> Unit,
    ) {
        Win11Card(title, summary, symbol, cardBg, borderCol, onSurface, onMuted, onClick = { onChange(!checked) }) {
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Color(0xFF101010)),
            )
        }
    }

    @Composable
    private fun SystemPage(dark: Boolean, cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val preview = remember(dark) { BookTheme.wallpaper(640, 360, dark) }
        val dm = remember { context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager }
        val displays = remember(tick) { dm?.displays.orEmpty() }
        val extDisplay = displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY } ?: displays.firstOrNull()
        val hz = extDisplay?.mode?.refreshRate?.roundToInt() ?: 0

        // Hero device banner (screen_2.webp)
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Image(
                preview.asImageBitmap(),
                null,
                Modifier.width(156.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).border(2.dp, Color(0xFF0A0A0A), RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop,
            )
            Column {
                Text("This PC", color = onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("${Build.MANUFACTURER} ${Build.MODEL}", color = onMuted, fontSize = 13.sp)
                Text("Active display: ${extDisplay?.mode?.physicalWidth ?: 0}×${extDisplay?.mode?.physicalHeight ?: 0} @ ${hz}Hz", color = accent, fontSize = 12.sp)
            }
        }

        Win11Section("Display", onSurface)
        val scale = BookStore.displayScale(context)
        val scales = listOf(0 to "Auto", 100 to "100%", 125 to "125%", 150 to "150%", 175 to "175%", 200 to "200%")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Scale", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                scales.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = scale == value,
                        onClick = {
                            BookStore.setDisplayScale(context, value)
                            tick++
                            moe.n4tsu.dextop.MirrorService.displayScaleChanged()
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, scales.size),
                    ) { Text(label, fontSize = 12.sp) }
                }
            }
            Text("Change the size of text, windows, and interface on the external display.", color = onMuted, fontSize = 12.sp)
        }

        Win11Card("Refresh rate", "Current output: $hz Hz · Managed by DP 120Hz module on supported hubs", "speed", cardBg, borderCol, onSurface, onMuted, onClick = { _page = "gaming" }) {
            Sym("chevron_right", onMuted, 18.dp)
        }
        Win11Card("Default Launcher", "Choose Dextop as the default home screen", "home", cardBg, borderCol, onSurface, onMuted, onClick = { host.setDefaultLauncher() }) {
            Sym("chevron_right", onMuted, 18.dp)
        }

        Win11Section("Taskbar & Status", onSurface)
        Win11SwitchCard("Show desktop icons", "Display shortcuts on the desktop grid", "grid_view",
            BookStore.flag(context, BookStore.DESKTOP_ICONS, true), cardBg, borderCol, onSurface, onMuted, accent) {
            BookStore.setFlag(context, BookStore.DESKTOP_ICONS, it); tick++
        }
        Win11SwitchCard("Battery percentage", "Show percentage next to the tray battery icon", "battery_full",
            settings.trayBatteryPercent, cardBg, borderCol, onSurface, onMuted, accent) {
            apply(settings.copy(trayBatteryPercent = it))
        }
        Win11SwitchCard("Notification icons", "Show notification badges next to the clock", "notifications",
            BookStore.flag(context, BookStore.NOTIFICATION_ICONS, true), cardBg, borderCol, onSurface, onMuted, accent) {
            BookStore.setFlag(context, BookStore.NOTIFICATION_ICONS, it); tick++
        }
    }

    @Composable
    private fun DevicesPage(cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val im = remember { context.getSystemService(Context.INPUT_SERVICE) as? InputManager }
        val inputDevices: List<InputDevice> = remember(tick) {
            im?.inputDeviceIds?.toList()?.mapNotNull { id -> im.getInputDevice(id) }.orEmpty()
        }
        val dualSenseConnected = inputDevices.any {
            (it.vendorId == 0x054C && it.productId == 0x0CE6) || it.name.contains("DualSense", ignoreCase = true) || it.name.contains("Wireless Controller", ignoreCase = true)
        }
        val mice = inputDevices.filter { (it.sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE && !it.isVirtual }
        val um = remember { context.getSystemService(Context.USB_SERVICE) as? UsbManager }
        val usbDevices = remember(tick) { um?.deviceList?.values?.toList().orEmpty() }

        Win11Section("Controllers & Input", onSurface)
        Win11Card(
            "DualSense / Gamepad",
            if (dualSenseConnected) "Connected (054c:0ce6 / HID detected)" else "No DualSense controller detected",
            "sports_esports", cardBg, borderCol, onSurface, onMuted,
        ) {
            Text(if (dualSenseConnected) "Active" else "Idle", color = if (dualSenseConnected) Color(0xFF6CCB5F) else onMuted, fontSize = 12.sp)
        }
        Win11Card(
            "Mouse & Pointer",
            if (mice.isEmpty()) "No physical mouse detected" else "${mice.size} connected: ${mice.joinToString { it.name }}",
            "mouse", cardBg, borderCol, onSurface, onMuted,
            onClick = { host.openSystemSettings(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
        ) { Sym("chevron_right", onMuted, 18.dp) }

        Win11Section("USB Hub & DisplayPort (Read-Only)", onSurface)
        if (usbDevices.isEmpty()) {
            Win11Card("No USB devices attached", "Connect a USB-C hub (PD / DP Alt-Mode / HID) to inspect", "usb", cardBg, borderCol, onSurface, onMuted)
        } else {
            usbDevices.forEach { d ->
                val id = String.format("%04x:%04x", d.vendorId, d.productId)
                Win11Card(
                    d.productName ?: "USB Device ($id)",
                    "VID:PID $id · Interfaces: ${d.interfaceCount} (isolated read-only)",
                    "usb", cardBg, borderCol, onSurface, onMuted,
                )
            }
        }

        Win11Section("Bluetooth", onSurface)
        Win11Card("Bluetooth settings", "Pair keyboards, mice, headsets, and DualSense", "bluetooth", cardBg, borderCol, onSurface, onMuted,
            onClick = { host.openSystemSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
            Sym("chevron_right", onMuted, 18.dp)
        }
    }

    @Composable
    private fun PersonalizePage(dark: Boolean, cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val currentMode = BookStore.visualThemeMode(context)
        val preview = remember(dark) { BookTheme.wallpaper(640, 360, dark) }

        Win11Section("Colors & Theme", onSurface)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Choose your mode", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            val modes = listOf("fluent_dark" to "Dark", "fluent_light" to "Light", "liquid_glass" to "Liquid Glass (Preview)")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { idx, (value, label) ->
                    SegmentedButton(
                        selected = currentMode == value,
                        onClick = {
                            BookStore.setVisualThemeMode(context, value)
                            apply(settings.copy(colorScheme = if (value == "fluent_light") "light" else "dark"))
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    ) { Text(label, fontSize = 12.sp) }
                }
            }
        }

        Win11SwitchCard(
            "Transparency Blur effects",
            "Windows and surfaces appear blurred translucent (disable for max 120Hz headroom)",
            "blur_on",
            BookStore.flag(context, BookStore.TRANSPARENCY_BLUR, true),
            cardBg, borderCol, onSurface, onMuted, accent,
        ) { BookStore.setFlag(context, BookStore.TRANSPARENCY_BLUR, it); tick++ }

        // 8x3 Accent Color Palette (matches screen_4.webp)
        val palette = listOf(
            0xFFFFB900, 0xFFFF8C00, 0xFFF7630C, 0xFFCA5010, 0xFFDA3B01, 0xFFEF6950, 0xFFD13438, 0xFFFF4343,
            0xFFE74856, 0xFFE81123, 0xFFEA005E, 0xFFC30052, 0xFFE3008C, 0xFFBF0077, 0xFFC239B3, 0xFF9A0089,
            0xFF60CDFF, 0xFF0078D4, 0xFF8E8CD8, 0xFF6B69D6, 0xFF8764B8, 0xFF744DA9, 0xFFB146C2, 0xFF881798,
        ).map { it.toInt() }
        val selectedArgb = BookStore.accentColorArgb(context)

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(Color(selectedArgb)))
                Text("Accent color", color = onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                palette.chunked(8).forEach { rowColors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowColors.forEach { argb ->
                            val isSelected = argb == selectedArgb
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(4.dp)).background(Color(argb))
                                    .border(if (isSelected) 2.dp else 0.dp, Color.White, RoundedCornerShape(4.dp))
                                    .clickable { BookStore.setAccentColorArgb(context, argb); tick++ },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) Sym("check", Color.White, 16.dp)
                            }
                        }
                    }
                }
            }
        }

        Win11Section("Background & Taskbar", onSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WallpaperChoice(Modifier.weight(1f), "Windows 11 Bloom", preview, settings.wallpaper != "system") {
                apply(settings.copy(wallpaper = "plasma"))
            }
            WallpaperChoice(Modifier.weight(1f), "Phone Wallpaper", null, settings.wallpaper == "system") {
                apply(settings.copy(wallpaper = "system"))
            }
        }
        Win11SwitchCard("Center taskbar icons", "Turn off to align Start and pinned apps to the left", "dock_to_bottom",
            BookStore.flag(context, BookStore.TASKBAR_CENTERED, true), cardBg, borderCol, onSurface, onMuted, accent) {
            BookStore.setFlag(context, BookStore.TASKBAR_CENTERED, it); tick++
        }
        Win11SwitchCard("Always show taskbar", "When off, taskbar auto-hides behind overlapping windows", "vertical_align_bottom",
            BookStore.flag(context, BookStore.ALWAYS_SHOW_TASKBAR, true), cardBg, borderCol, onSurface, onMuted, accent) {
            BookStore.setFlag(context, BookStore.ALWAYS_SHOW_TASKBAR, it); tick++
        }
        Win11Card("Desktop Widgets", "Add or remove Android app widgets", "widgets", cardBg, borderCol, onSurface, onMuted,
            onClick = { host.openWidgetGallery() }) { Sym("chevron_right", onMuted, 18.dp) }
    }

    @Composable
    private fun AppsPage(cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val apps = remember(tick) { host.apps().sortedBy { it.label.lowercase() } }
        val needle = appSearch.trim().lowercase()
        val shown = apps.filter { needle.isEmpty() || it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle) }
        SearchPill(appSearch, { appSearch = it }, "Search installed apps (${apps.size})")
        Win11Card("Startup apps", "Inspect apps with boot receivers in Task Manager", "bolt", cardBg, borderCol, onSurface, onMuted,
            onClick = { host.openTaskManager("startup") }) { Sym("chevron_right", onMuted, 18.dp) }
        shown.take(60).forEach { app ->
            val pinned = host.isPinned(app.packageName)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DrawableIcon(app.icon, 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(app.label, color = onSurface, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(app.packageName, color = onMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (pinned) "Unpin" else "Pin",
                    color = accent, fontSize = 12.sp,
                    modifier = Modifier.clickable { host.setPinned(app.packageName, !pinned); tick++ }.padding(horizontal = 6.dp),
                )
                Text(
                    "Open",
                    color = onSurface, fontSize = 12.sp,
                    modifier = Modifier.clickable { host.launch(app.packageName) }.padding(horizontal = 6.dp),
                )
                Text(
                    "Info",
                    color = onMuted, fontSize = 12.sp,
                    modifier = Modifier.clickable { host.appInfo(app.packageName) }.padding(horizontal = 6.dp),
                )
            }
        }
    }

    @Composable
    private fun GamingPage(cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val focusEnabled = BookStore.flag(context, BookStore.GAME_FOCUS_ENABLED, true)
        val focusPkgs = BookStore.gameFocusPackages(context)
        val installed = remember(tick) { host.apps().sortedBy { it.label.lowercase() } }

        Win11Section("Game Focus Mode", onSurface)
        Win11SwitchCard(
            "Auto Game Focus Mode",
            "Automatically reduces shell overhead (blur/animations) when a focused browser or game window is active",
            "sports_esports", focusEnabled, cardBg, borderCol, onSurface, onMuted, accent,
        ) { BookStore.setFlag(context, BookStore.GAME_FOCUS_ENABLED, it); tick++ }

        SearchPill(gamePkgSearch, { gamePkgSearch = it }, "Filter apps to add/remove from Game Focus Mode")
        val needle = gamePkgSearch.trim().lowercase()
        val activeList = focusPkgs.sorted().filter { needle.isEmpty() || it.lowercase().contains(needle) }
        activeList.forEach { pkg ->
            val app = installed.firstOrNull { it.packageName == pkg }
            Win11Card(app?.label ?: pkg, pkg, "check_circle", cardBg, borderCol, onSurface, onMuted) {
                Text(
                    "Remove", color = Color(0xFFFF6B6B), fontSize = 12.sp,
                    modifier = Modifier.clickable {
                        BookStore.setGameFocusPackages(context, focusPkgs - pkg)
                        tick++
                    },
                )
            }
        }
        if (needle.isNotEmpty()) {
            installed.filter { it.packageName !in focusPkgs && (it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle)) }
                .take(8).forEach { app ->
                    Win11Card(app.label, app.packageName, "add_circle", cardBg, borderCol, onSurface, onMuted) {
                        Text(
                            "Add", color = accent, fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                BookStore.setGameFocusPackages(context, focusPkgs + app.packageName)
                                tick++
                            },
                        )
                    }
                }
        }

        Win11Section("DP 120Hz & Kernel Telemetry (On-Demand)", onSurface)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(cardBg).border(1.dp, borderCol, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("dp120_ctl / s23fe_suite.state / uclamp", color = onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(
                    "Refresh", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        dp120Output = "Reading..."
                        host.background { dp120Output = telemetry.readDp120Status() }
                    },
                )
            }
            Text(
                dp120Output ?: "Click Refresh to read live DisplayPort 120Hz state (zero background polling).",
                color = onMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
            )
        }

        Win11Section("Window Behavior", onSurface)
        Win11SwitchCard("Hot corner", "Top-left corner opens the overview", "open_with", settings.hotCorner, cardBg, borderCol, onSurface, onMuted, accent) {
            apply(settings.copy(hotCorner = it))
        }
        Win11Card("Virtual desktops", "${settings.virtualDesktops} desktops configured", "select_all", cardBg, borderCol, onSurface, onMuted) {
            Row {
                BookIconButton("remove", { apply(settings.copy(virtualDesktops = (settings.virtualDesktops - 1).coerceAtLeast(1))) })
                BookIconButton("add", { apply(settings.copy(virtualDesktops = (settings.virtualDesktops + 1).coerceAtMost(6))) })
            }
        }
        Win11SwitchCard("Window animations", "Disable for zero-latency snap/switch", "air", settings.animationSpeed > 0f, cardBg, borderCol, onSurface, onMuted, accent) {
            apply(settings.copy(animationSpeed = if (it) 1f else 0f))
        }
    }

    @Composable
    private fun AboutPage(cardBg: Color, borderCol: Color, onSurface: Color, onMuted: Color, accent: Color) {
        val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "—" }
        val priv = remember(tick) { telemetry.privilegeMode }
        Win11Card("Device", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})", "smartphone", cardBg, borderCol, onSurface, onMuted)
        Win11Card("SoC / Hardware", "${Build.HARDWARE} · Exynos 2200 (s5e9925)", "memory", cardBg, borderCol, onSurface, onMuted)
        Win11Card("Android Version", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · One UI 7", "android", cardBg, borderCol, onSurface, onMuted)
        Win11Card("Dextop Win11 Shell", version, "description", cardBg, borderCol, onSurface, onMuted)
        Win11Card("Privilege Backend", priv, "admin_panel_settings", cardBg, borderCol, onSurface, onMuted) {
            Text(priv, color = if (priv == "Limited") Color(0xFFFFB74D) else accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Win11Card("Kernel", kernelVersion ?: "Tap to read `uname -r`", "terminal", cardBg, borderCol, onSurface, onMuted,
            onClick = { host.background { kernelVersion = telemetry.readKernelVersion() } }) {
            Sym("refresh", onMuted, 18.dp)
        }
        if (linuxInstalled()) {
            Win11SwitchCard("Linux Desktop folder", "Experimental: show Linux ~/Desktop on desktop", "folder",
                BookStore.flag(context, BookStore.LINUX_DESKTOP_FOLDER, false), cardBg, borderCol, onSurface, onMuted, accent) {
                BookStore.setFlag(context, BookStore.LINUX_DESKTOP_FOLDER, it); tick++
            }
        }
    }

    @Composable
    private fun WallpaperChoice(modifier: Modifier, title: String, preview: android.graphics.Bitmap?, selected: Boolean, onClick: () -> Unit) {
        val colors = MaterialTheme.colorScheme
        Column(modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(10.dp))
                    .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else Color(0x22FFFFFF), RoundedCornerShape(10.dp))
                    .background(colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (preview != null) Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Sym("smartphone", colors.onSurfaceVariant, 42.dp)
                if (selected) Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape).background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) { Sym("check", colors.onPrimary, 16.dp) }
            }
            Text(title, color = colors.onSurface, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
        }
    }
}

/**
 * Book's widget picker, a window of Book itself: Android app widgets by app on the left, their
 * previews on the right. A widget is added with a click, or dragged straight onto the desktop.
 */
internal class BookWidgetPicker(
    private val widgets: BookAppWidgets,
    private val add: (AppWidgetProviderInfo) -> Unit,
    private val drag: BookDragSource,
) {
    private var app by mutableStateOf<String?>(null)
    private var query by mutableStateOf("")

    @Composable
    fun Content() {
        val colors = MaterialTheme.colorScheme
        val providers = remember { widgets.providers().sortedBy { widgets.appLabel(it).lowercase() } }
        val apps = remember(providers) { providers.groupBy { it.provider.packageName } }
        Row(Modifier.fillMaxSize().background(colors.surfaceContainerLow)) {
            Column(Modifier.width(320.dp).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchPill(query, { query = it }, tr("uiSearchWidgets"))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        NavCard("star", tr("uiAll"), trf("ui0Widgets", providers.size), app == null) { app = null }
                    }
                    items(apps.keys.toList(), key = { it }) { pkg ->
                        val first = apps.getValue(pkg).first()
                        AppNav(widgets.appIcon(first), widgets.appLabel(first), apps.getValue(pkg).size, app == pkg) { app = pkg }
                    }
                }
            }
            val shown = providers.filter {
                (app == null || it.provider.packageName == app) &&
                    (query.isBlank() || widgets.label(it).contains(query, true) || widgets.appLabel(it).contains(query, true))
            }
            Box(
                Modifier.weight(1f).fillMaxHeight().padding(top = 16.dp, end = 16.dp, bottom = 16.dp)
                    .clip(RoundedCornerShape(24.dp)).background(colors.surface),
            ) {
                if (shown.isEmpty()) Text(
                    tr("uiNoWidgetsFound"), color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
                LazyVerticalGrid(
                    GridCells.Adaptive(220.dp), Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.provider.flattenToString() }) { info -> WidgetCard(info) }
                }
            }
        }
    }

    @Composable
    private fun AppNav(icon: android.graphics.drawable.Drawable?, label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(if (selected) colors.secondaryContainer else colors.surfaceContainerHigh)
                .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DrawableIcon(icon, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(trf("ui0Widgets", count), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun WidgetCard(info: AppWidgetProviderInfo) {
        val colors = MaterialTheme.colorScheme
        val preview = remember(info) { widgets.preview(info) }
        var hovered by remember { mutableStateOf(false) }
        Column(
            Modifier.clip(RoundedCornerShape(24.dp))
                .background(if (hovered) colors.surfaceContainerHighest else colors.surfaceContainerHigh)
                .pointerButtons(onHover = { hovered = it })
                .then(drag.modifier(BookDragItem.NewWidget(info, preview)) { add(info) })
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                DrawableIcon(preview, 140.dp, modifier = Modifier.clip(RoundedCornerShape(16.dp)))
            }
            Text(
                widgets.label(info), style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp),
            )
            Text(widgets.appLabel(info), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}
