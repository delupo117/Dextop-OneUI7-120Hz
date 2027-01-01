@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package moe.n4tsu.dextop.plasma

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

/**
 * Dextop Book: the compositor laid out like a Pixel laptop and built from Material 3 Expressive
 * (Jetpack Compose material3): the time and status along the top with a live activity, a
 * full-width taskbar, the launcher above it, shortcuts and widgets on the desktop, and windows
 * as rounded tonal surfaces. Colours are the device's dynamic Material You scheme.
 */
internal class BookShell(
    service: Context,
    displayId: Int,
    displayWidth: Int,
    displayHeight: Int,
    densityDpi: Int,
    host: PlasmaShell.Host,
    fullscreenAppDisplays: Boolean = false,
    passiveShellFocus: Boolean = false,
    maxRateAppDisplays: Boolean = false,
    applicationOverlay: Boolean = false,
    privateAppDisplays: Boolean = false,
) : CompositedWindowShell(
    service, displayId, displayWidth, displayHeight, densityDpi, host,
    fullscreenAppDisplays, passiveShellFocus, maxRateAppDisplays,
    applicationOverlay, privateAppDisplays, autoMode = false, book = true,
)

internal object FluentTokens {
    val MicaBase = Color(0xFF202020)
    val SurfaceCard = Color(0xFF2B2B2B)
    val SurfaceElevated = Color(0xFF323232)
    val TaskbarBase = Color(0xFF1C1C1C)
    val BorderHairline = Color(0x14FFFFFF)
    val BorderSpecular = Color(0x33FFFFFF)
    val AccentPrimary = Color(0xFF60CDFF)
    val AccentBrand = Color(0xFF0078D4)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextDisabled = Color(0xFF717171)
    val CloseHoverRed = Color(0xFFC42B1C)
    val TaskbarTranslucent = Color(0xCC1C1C1C)
    val MicaTranslucent = Color(0xD9202020)
    val FooterTranslucent = Color(0xB31C1C1C)
    val LiquidGlassBase = Color(0xB81E242E)
    val LiquidGlassCard = Color(0xA62A3342)
}

internal object BookTheme {
    fun dark(context: Context, settings: PlasmaSettings): Boolean = when (BookStore.visualThemeMode(context)) {
        "fluent_light" -> false
        "fluent_dark", "liquid_glass" -> true
        else -> when (settings.colorScheme) {
            "light" -> false
            "dark" -> true
            else -> context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }

    fun isLiquidGlass(context: Context): Boolean = BookStore.visualThemeMode(context) == "liquid_glass"

    /** Border hairline color: crisp 8% white in Fluent, 20% specular highlight in Liquid Glass. */
    fun borderColor(context: Context, dark: Boolean = true): Color = when {
        isLiquidGlass(context) -> FluentTokens.BorderSpecular
        dark -> FluentTokens.BorderHairline
        else -> Color(0x1F000000)
    }

    /** Fluent Dark (default), Fluent Light, or preparatory Liquid Glass ColorScheme. */
    fun scheme(context: Context, dark: Boolean): ColorScheme {
        val accent = Color(BookStore.accentColorArgb(context))
        val mode = BookStore.visualThemeMode(context)
        if (mode == "liquid_glass") {
            return darkColorScheme(
                primary = accent,
                onPrimary = Color(0xFF001420),
                primaryContainer = FluentTokens.AccentBrand,
                onPrimaryContainer = Color.White,
                secondary = accent,
                background = Color(0xA6141922),
                onBackground = Color.White,
                surface = Color(0xA6141922),
                onSurface = Color.White,
                surfaceContainerLow = Color(0xB31B212B),
                surfaceContainer = FluentTokens.LiquidGlassBase,
                surfaceContainerHigh = FluentTokens.LiquidGlassCard,
                surfaceContainerHighest = Color(0xC2354154),
                onSurfaceVariant = Color(0xFFD0D8E4),
                outline = Color(0x40FFFFFF),
                outlineVariant = FluentTokens.BorderSpecular,
                error = FluentTokens.CloseHoverRed,
            )
        }
        if (dark) {
            return darkColorScheme(
                primary = accent,
                onPrimary = Color(0xFF001420),
                primaryContainer = FluentTokens.AccentBrand,
                onPrimaryContainer = Color.White,
                secondary = accent,
                background = FluentTokens.TaskbarBase,
                onBackground = FluentTokens.TextPrimary,
                surface = FluentTokens.TaskbarBase,
                onSurface = FluentTokens.TextPrimary,
                surfaceContainerLow = FluentTokens.TaskbarBase,
                surfaceContainer = FluentTokens.MicaBase,
                surfaceContainerHigh = FluentTokens.SurfaceCard,
                surfaceContainerHighest = FluentTokens.SurfaceElevated,
                onSurfaceVariant = FluentTokens.TextSecondary,
                outline = FluentTokens.TextDisabled,
                outlineVariant = FluentTokens.BorderHairline,
                error = FluentTokens.CloseHoverRed,
            )
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dynamicLightColorScheme(context).copy(primary = accent)
        } else lightColorScheme(primary = accent)
    }

    /** The same scheme in the roles the compositor's own views (windows, menus, applets) draw with. */
    fun palette(context: Context, settings: PlasmaSettings): PlasmaPalette {
        val dark = dark(context, settings)
        val c = scheme(context, dark)
        return PlasmaPalette(
            dark = dark,
            windowBackground = c.surfaceContainer.toArgbInt(),
            viewBackground = c.surface.toArgbInt(),
            headerActive = c.surfaceContainerHigh.toArgbInt(),
            headerInactive = c.surfaceContainer.toArgbInt(),
            text = c.onSurface.toArgbInt(),
            inactiveText = c.onSurfaceVariant.toArgbInt(),
            disabledText = c.outline.toArgbInt(),
            accent = c.primary.toArgbInt(),
            accentText = c.onPrimary.toArgbInt(),
            negative = c.error.toArgbInt(),
            positive = if (dark) 0xFF6CCB5F.toInt() else 0xFF146C2E.toInt(),
            neutral = c.tertiary.toArgbInt(),
            panel = if (dark) 0xCC1C1C1C.toInt() else c.surfaceContainerHigh.toArgbInt(),
            popup = if (dark) 0xD9202020.toInt() else c.surfaceContainer.toArgbInt(),
            separator = c.outlineVariant.toArgbInt(),
            hover = PlasmaTheme.withAlpha(c.onSurface.toArgbInt(), 0x14),
            pressed = PlasmaTheme.withAlpha(c.primary.toArgbInt(), 0x29),
            frameOutline = c.outlineVariant.toArgbInt(),
            shadow = 0x8C000000.toInt(),
        )
    }

    private fun Color.toArgbInt() = toArgb()

    /** Smooth procedural Windows 11 Bloom wallpaper (delegated to Win11Icons). */
    fun wallpaper(width: Int, height: Int, dark: Boolean): Bitmap {
        Win11Icons.loadWallpaperBitmap(BookContext.app, dark, width, height)?.let { return it }
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
            if (dark) intArrayOf(0xFF070F24.toInt(), 0xFF091B42.toInt(), 0xFF040A1A.toInt())
            else intArrayOf(0xFFCDE2FA.toInt(), 0xFFE6EFFA.toInt(), 0xFFB8D4F8.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return bitmap
    }
}

/** Compose needs a lifecycle and saved state; the compositor's overlay has no activity to lend them. */
internal class BookOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

