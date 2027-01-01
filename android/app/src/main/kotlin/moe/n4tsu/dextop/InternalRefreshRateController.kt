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
            sessionJournal.rememberSystem(key, read("system", key))
            sessionJournal.rememberGlobal(key, read("global", key))
            privilegedAccess.execute("settings", "put", "system", key, "120.0")
            privilegedAccess.execute("settings", "put", "global", key, "120.0")
        }
        sessionJournal.rememberSecure(SECURE_KEY, read("secure", SECURE_KEY))
        privilegedAccess.execute("settings", "put", "secure", SECURE_KEY, "2")
    }

    fun restore() {
        sessionJournal.restoreSystemKeys(KEYS)
        sessionJournal.restoreGlobalKeys(KEYS)
        sessionJournal.restoreSecureKeys(listOf(SECURE_KEY))
    }

    fun keepCurrentValue() {
        sessionJournal.discardSystemKeys(KEYS)
        sessionJournal.discardGlobalKeys(KEYS)
        sessionJournal.discardSecureKeys(listOf(SECURE_KEY))
    }

    fun isEnabledAndSupported(): Boolean =
        settings.supportsInternal120Hz() && settings.forceInternal120HzEnabled()

    private fun read(namespace: String, key: String): String? = privilegedAccess
        .execute("settings", "get", namespace, key)
        .takeIf { it.succeeded }
        ?.output
        ?.trim()
        ?.takeUnless { it.isBlank() || it == "null" }

    companion object {
        private val KEYS = listOf("min_refresh_rate", "peak_refresh_rate")
        private const val SECURE_KEY = "refresh_rate_mode"
    }
}
