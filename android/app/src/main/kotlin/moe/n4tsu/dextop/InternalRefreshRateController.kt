package moe.n4tsu.dextop

import android.content.Context

/** Restores overrides written by releases that used to pin the phone panel to 120 Hz. */
internal class InternalRefreshRateController(
    private val context: Context,
    private val sessionJournal: SessionJournal
) {
    private val privilegedAccess = PrivilegedAccess("DextopRefreshRate")
    private val settings = DisplayEnvironmentSettings(context)

    fun applyIfEnabled() {
        if (!isEnabledAndSupported() || !privilegedAccess.isAvailable()) return
        KEYS.forEach { key ->
            privilegedAccess.execute("settings", "put", "system", key, "120.0")
            privilegedAccess.execute("settings", "put", "global", key, "120.0")
        }
        privilegedAccess.execute("settings", "put", "secure", "refresh_rate_mode", "2")
    }

    fun restore() {
        sessionJournal.restoreSystemKeys(KEYS)
    }

    fun keepCurrentValue() {
        Unit
    }

    fun isEnabledAndSupported(): Boolean =
        settings.supportsInternal120Hz() && settings.forceInternal120HzEnabled()

    private fun read(key: String): String? = privilegedAccess
        .execute("settings", "get", "system", key)
        .takeIf { it.succeeded }
        ?.output
        ?.trim()
        ?.takeUnless { it.isBlank() || it == "null" }

    companion object {
        private val KEYS = listOf("min_refresh_rate", "peak_refresh_rate")
    }
}
