# Bug Audit Report — Gardenal

Branch: `antigravity-win11-120hz`  
Escopo: `InternalRefreshRateController.kt`, `SessionJournal.kt`, `DisplayMirrorBackend.kt`, callers de `InputDispatcher.send` em `MirrorService.kt`, `CpuTemperature.kt`, `DeviceDiagnostics.kt`.  
Nota: Nenhum arquivo `.kt` foi modificado nesta auditoria.

---

## 1. `InternalRefreshRateController.kt` & `SessionJournal.kt`

### BUG-01 — `restore()` assimétrico: não restaura `secure/refresh_rate_mode` nem `global/{min,peak}_refresh_rate`, e nunca salva snapshots prévios
- **Arquivo:Linha:**
  - `android/app/src/main/kotlin/moe/n4tsu/dextop/InternalRefreshRateController.kt:13-28`
  - `android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt:52-78, 122`
- **Severidade:** **CRÍTICO**
- **Causa raiz:**
  1. `applyIfEnabled()` grava em 3 namespaces (`system`, `global` e `secure/refresh_rate_mode = "2"`) **sem ler nem persistir** os valores anteriores no `SessionJournal`. O helper `read()` (linhas 33–38) é código morto (nunca chamado).
  2. `restore()` chama apenas `sessionJournal.restoreSystemKeys(KEYS)`, que suporta **apenas** o namespace `system`.
  3. `SessionJournal` **não suporta** `secure` keys (não existem `rememberSecure`, `restoreSecureKeys`, `discardSecureKeys`) nem `restoreGlobalKeys`.
  4. `keepCurrentValue()` (linhas 26–28) é um no-op (`Unit`), então não descarta snapshots pendentes.
  5. Resultado no One UI 7: após sair do Dextop, `secure/refresh_rate_mode=2` e `global/{min,peak}_refresh_rate=120.0` ficam permanentemente travados.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt
@@ -57,6 +57,14 @@ internal class SessionJournal(private val context: Context) {
             .commit()) { moe.n4tsu.dextop.InlineStrings.format(moe.n4tsu.dextop.localText("uiUnableToPersistTheOriginalValueOf0"), key) }
     }
 
+    fun rememberSecure(key: String, value: String?) {
+        if (preferences.contains("secure_present_$key")) return
+        check(preferences.edit()
+            .putBoolean("secure_present_$key", value != null)
+            .putString("secure_value_$key", value.orEmpty())
+            .commit()) { moe.n4tsu.dextop.InlineStrings.format(moe.n4tsu.dextop.localText("uiUnableToPersistTheOriginalValueOf0"), key) }
+    }
+
     fun restoreSystemKeys(keys: Collection<String>) {
+        restoreNamespaceKeys("system", "system", keys)
+    }
+
+    fun restoreGlobalKeys(keys: Collection<String>) {
+        restoreNamespaceKeys("global", "global", keys)
+    }
+
+    fun restoreSecureKeys(keys: Collection<String>) {
+        restoreNamespaceKeys("secure", "secure", keys)
+    }
+
+    private fun restoreNamespaceKeys(namespace: String, prefix: String, keys: Collection<String>) {
         val privilegedAccess = PrivilegedAccess("DextopSessionRecovery")
         keys.forEach { key ->
-            if (!preferences.contains("system_present_$key")) return@forEach
+            if (!preferences.contains("${prefix}_present_$key")) return@forEach
             check(privilegedAccess.isAvailable()) { NativeStrings.text("nativeShizukuUnavailable") }
-            val present = preferences.getBoolean("system_present_$key", false)
+            val present = preferences.getBoolean("${prefix}_present_$key", false)
             val result = if (present) {
                 privilegedAccess.execute(
-                    "settings", "put", "system", key,
-                    preferences.getString("system_value_$key", "").orEmpty()
+                    "settings", "put", namespace, key,
+                    preferences.getString("${prefix}_value_$key", "").orEmpty()
                 )
             } else {
-                privilegedAccess.execute("settings", "delete", "system", key)
+                privilegedAccess.execute("settings", "delete", namespace, key)
             }
             check(result.succeeded) {
                 moe.n4tsu.dextop.InlineStrings.format(moe.n4tsu.dextop.localText("uiUnableToRestore01"), key, result.error.ifBlank { result.output })
             }
         }
     }
```
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/InternalRefreshRateController.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/InternalRefreshRateController.kt
@@ -13,18 +13,27 @@ internal class InternalRefreshRateController(
     fun applyIfEnabled() {
         if (!isEnabledAndSupported() || !privilegedAccess.isAvailable()) return
         KEYS.forEach { key ->
+            sessionJournal.rememberSystem(key, read("system", key))
+            sessionJournal.rememberGlobal(key, read("global", key))
             privilegedAccess.execute("settings", "put", "system", key, "120.0")
             privilegedAccess.execute("settings", "put", "global", key, "120.0")
         }
+        sessionJournal.rememberSecure(SECURE_KEY, read("secure", SECURE_KEY))
-        privilegedAccess.execute("settings", "put", "secure", "refresh_rate_mode", "2")
+        privilegedAccess.execute("settings", "put", "secure", SECURE_KEY, "2")
     }
 
     fun restore() {
         sessionJournal.restoreSystemKeys(KEYS)
+        sessionJournal.restoreGlobalKeys(KEYS)
+        sessionJournal.restoreSecureKeys(listOf(SECURE_KEY))
     }
 
     fun keepCurrentValue() {
-        Unit
+        sessionJournal.discardSystemKeys(KEYS)
+        // Também adicionar discardGlobalKeys(KEYS) e discardSecureKeys(listOf(SECURE_KEY))
     }
 
-    private fun read(key: String): String? = privilegedAccess
-        .execute("settings", "get", "system", key)
+    private fun read(namespace: String, key: String): String? = privilegedAccess
+        .execute("settings", "get", namespace, key)
         .takeIf { it.succeeded }
         ?.output
         ?.trim()
         ?.takeUnless { it.isBlank() || it == "null" }
 
     companion object {
         private val KEYS = listOf("min_refresh_rate", "peak_refresh_rate")
+        private const val SECURE_KEY = "refresh_rate_mode"
     }
```

### BUG-02 — `restoreSystemKeys` aborta `restoreSystemSettings()` antes de restaurar `overlay_display_devices` e wallpaper
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt:122-132`
- **Severidade:** **MÉDIO**
- **Causa raiz:** Se `restoreSystemKeys(...)` na linha 122 lançar `IllegalStateException` (por exemplo, Shizuku temporariamente indisponível ao recuperar sessão), `overlay_display_devices` (linhas 123–131) e `restoreWallpaperDimensions()` (linha 132) nunca são executados, deixando o display overlay preso.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/SessionJournal.kt
@@ -119,7 +119,12 @@ internal class SessionJournal(private val context: Context) {
                 }
             }
         }
-        restoreSystemKeys(listOf("min_refresh_rate", "peak_refresh_rate"))
+        runCatching {
+            restoreSystemKeys(listOf("min_refresh_rate", "peak_refresh_rate"))
+            restoreGlobalKeys(listOf("min_refresh_rate", "peak_refresh_rate"))
+            restoreSecureKeys(listOf("refresh_rate_mode"))
+        }.onFailure {
+            Log.e("DextopSessionJournal", "refresh rate restoration failed", it)
+        }
         val overlay = if (preferences.getBoolean("overlay_was_null", false)) null
```

---

## 2. `DisplayMirrorBackend.kt`

### BUG-03 — Leak nativo de `SurfaceControl` se `mirrorDisplay` retornar `false` ou `attachLayer` lançar
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt:245-266`
- **Severidade:** **ALTO**
- **Causa raiz:** Em `WindowManagerMirrorBackend.attach()` (linhas 245–253), se `mirrorDisplay` retornar `false` (`check(mirrored)` lança) ou `attachLayer(layer, request)` lançar (ex.: `request.host == null`), `layer.release()` nunca é chamado. O mesmo ocorre em `SurfaceControlMirrorBackend.attach()` (linhas 261–266).
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
@@ -244,12 +244,17 @@ private class WindowManagerMirrorBackend(private val privilegedAccess: Privilege
     }.isSuccess
     override fun attach(request: MirrorAttachRequest): MirrorAttachment {
         val layer = SurfaceControl::class.java.getConstructor().newInstance()
-        val service = privilegedAccess.service("window", "android.view.IWindowManager")
-        val mirrored = Class.forName("android.view.IWindowManager")
-            .getMethod("mirrorDisplay", Int::class.javaPrimitiveType, SurfaceControl::class.java)
-            .invoke(service, request.displayId, layer) as Boolean
-        check(mirrored) { moe.n4tsu.dextop.localText("uiIWindowManagerRejectedMirror") }
-        return attachLayer(layer, request)
+        return runCatching {
+            val service = privilegedAccess.service("window", "android.view.IWindowManager")
+            val mirrored = Class.forName("android.view.IWindowManager")
+                .getMethod("mirrorDisplay", Int::class.javaPrimitiveType, SurfaceControl::class.java)
+                .invoke(service, request.displayId, layer) as Boolean
+            check(mirrored) { moe.n4tsu.dextop.localText("uiIWindowManagerRejectedMirror") }
+            attachLayer(layer, request)
+        }.getOrElse { error ->
+            layer.release()
+            throw error
+        }
     }
 }
@@ -262,7 +267,10 @@ private class SurfaceControlMirrorBackend : MirrorAttachBackend {
         val layer = SurfaceControl::class.java
         .getDeclaredMethod("mirrorDisplay", Int::class.javaPrimitiveType)
             .apply { isAccessible = true }.invoke(null, request.displayId) as SurfaceControl
-        return attachLayer(layer, request)
+        return runCatching { attachLayer(layer, request) }.getOrElse { error ->
+            layer.release()
+            throw error
+        }
     }
 }
```

### BUG-04 — Leak de `VirtualDisplay` + `Surface` + `SurfaceControl` em `attachCropped()`
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt:378`
- **Severidade:** **ALTO**
- **Causa raiz:** `val placement = attachLayer(layer, request)` fica fora do bloco `runCatching`. Se `attachLayer` falhar, `recording`, `surface` e `layer` vazam.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
@@ -375,7 +375,12 @@ private class VirtualDisplayMirrorBackend(
             layer.release()
             throw error
         }
-        val placement = attachLayer(layer, request)
+        val placement = runCatching { attachLayer(layer, request) }.getOrElse { error ->
+            runCatching { recording.release() }
+            surface.release()
+            layer.release()
+            throw error
+        }
         return object : MirrorAttachment {
```

### BUG-05 — Estado inconsistente em `ManagedVirtualDisplay.update()` quando `setSurface` falha
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt:851-868`
- **Severidade:** **ALTO**
- **Causa raiz:** `outputWidth`, `outputHeight`, `contentWidth`, `contentHeight` e `contentDensity` são atualizados **antes** da chamada reflexiva `setSurface.invoke(...)`. Se `setSurface` lançar, `runCatching { ... }.getOrDefault(false)` engole o erro e deixa o cache de dimensões dessincronizado com o `VirtualDisplay` real.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
@@ -848,12 +848,6 @@ private class ManagedVirtualDisplay(
                 }
             }.toTypedArray()
             resize.invoke(service, *resizeArgs)
-            outputWidth = nextWidth
-            outputHeight = nextHeight
         }
-        contentWidth = request.contentWidth
-        contentHeight = request.contentHeight
-        if (densityChanged) contentDensity = request.contentDensity
         setSurface.let { operation ->
             val args = operation.parameterTypes.mapIndexed { index, type ->
                 when {
@@ -864,6 +858,11 @@ private class ManagedVirtualDisplay(
             }.toTypedArray()
             operation.invoke(service, *args)
         }
+        outputWidth = nextWidth
+        outputHeight = nextHeight
+        contentWidth = request.contentWidth
+        contentHeight = request.contentHeight
+        if (densityChanged) contentDensity = request.contentDensity
         true
     }.getOrDefault(false)
```

### BUG-06 — `ManagedVirtualDisplay.release()` não é thread-safe
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt:818, 870-874`
- **Severidade:** **MÉDIO**
- **Causa raiz:** `private var released = false` sem sincronização/`AtomicBoolean` permite duplo `releaseVirtualDisplay` se UI e teardown/disconnect chamarem `release()` concorrentemente.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
@@ -815,7 +815,7 @@ private class ManagedVirtualDisplay(
     initialContentHeight: Int,
     initialContentDensity: Int
 ) : MirrorAttachment {
-    private var released = false
+    private val released = java.util.concurrent.atomic.AtomicBoolean(false)
@@ -868,8 +868,7 @@ private class ManagedVirtualDisplay(
     }.getOrDefault(false)
 
     override fun release() {
-        if (released) return
-        released = true
+        if (!released.compareAndSet(false, true)) return
         releaseOperation.invoke(service, callback)
     }
 }
```

### BUG-07 — `clearRequestPreserving` trata `""` como especificação válida
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt:122-134`
- **Severidade:** **MÉDIO**
- **Causa raiz:** `"".split(';')` retorna `listOf("")`; se `preserveSpecs` contiver `""`, ele é preservado. Além disso, não filtra blanks antes de comparar.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DisplayMirrorBackend.kt
@@ -122,7 +122,7 @@ internal class DisplayMirrorBackend(
     fun clearRequestPreserving(preserveSpecs: Set<String>) {
         val current = Settings.Global.getString(resolver, DISPLAY_SPECIFICATION).orEmpty()
         val preserveQuota = preserveSpecs.associateWith { 1 }.toMutableMap()
-        val preserved = current.split(';').filter { entry ->
+        val preserved = current.split(';').filter { it.isNotBlank() }.filter { entry ->
             val remaining = preserveQuota[entry] ?: return@filter false
             if (remaining <= 0) return@filter false
             preserveQuota[entry] = remaining - 1
```

---

## 3. Callers de `InputDispatcher.send` em `MirrorService.kt`

Assinatura atual em `InputDispatcher.kt:20`: `fun send(event: InputEvent, displayId: Int, waitForResult: Boolean = true): Boolean`.

| Linha | Função | Recomendação `waitForResult` | Motivo / Bug extra |
|---:|---|---|---|
| `2585` | `sendCarPinchPointer` | **`false`** (pelo menos em `ACTION_MOVE`) | Gesto contínuo de alta frequência; `true` trava a thread a cada frame. Já usa `finally { event.recycle() }`. |
| `2604` | `sendCarPanPointer` | **`false`** (pelo menos em `ACTION_MOVE`) | Idem: pan contínuo. Já usa `finally { event.recycle() }`. |
| `6869` | `down` (BlackBerry back) | **manter `true`** | Já roda em `laptopInputExecutor` (off-thread) e `up` depende da entrega de `down`. |
| `6870` | `up` (BlackBerry back) | **manter `true`** | Já roda em `laptopInputExecutor` (off-thread). |
| `11484` | `forwardCapturedMouseButtonsAndWheel` | **`false`** para move/scroll; **`true`** opcional para botões | **BUG (MÉDIO):** `event.recycle()` na linha `11485` está **fora de `finally`** — vaza `MotionEvent` se `check(...)` lançar. |
| `11897` | `rightClick` (loop de 4 eventos) | **`false`** (ou mover loop para `laptopInputExecutor`) | 4 IPCs síncronos seguidos na main thread. **BUG (MÉDIO):** `event.recycle()` na linha `11898` está **fora de `finally`**. |
| `12044` | `injectDeckKeyDirectToApp` | **já é `false`** | Correto (em `laptopKeyExecutor`). |
| `12057` | `forwardKeyEvent` | **`false`** (se na UI thread) | Evita deadlock com accessibility key callback (documentado na linha 12040). Manter `true` só se houver fallback síncrono real. |
| `12072` | `forwardMouseEvent` | **`false`** | Movimento/hover de mouse a 120Hz não deve bloquear UI thread. **BUG (MÉDIO):** `event.recycle()` na linha `12076` está **fora de `finally`**. |
| `12113` | `injectTouch` | **`false`** | Evita jank/ANR em drags na UI thread. **BUG (MÉDIO):** `event.recycle()` na linha `12114` está **fora de `finally`**. |
| `12221` | `injectDirectTouch` | **`false`** (em `ACTION_MOVE` ou todo o stream) | `WAIT_FOR_RESULT` no touch direto quebra fluidez 120Hz. Já usa `finally { event.recycle() }`. |
| `12274` | `cancelInjectedDirectTouch` | **`false`** | Cancelamento best-effort; não deve travar teardown/boundary. Já usa `finally { recycle() }`. |

### BUG-08 — Leak de `MotionEvent` por `event.recycle()` fora de `finally` em 4 callers
- **Arquivo:Linha:** `MirrorService.kt:11484-11485`, `11897-11898`, `12072-12076`, `12113-12114`
- **Severidade:** **MÉDIO**
- **Causa raiz:** `check(inputDispatcher.send(event, targetDisplayId))` lança `IllegalStateException` quando o dispatch falha, pulando `event.recycle()`.
- **Patch exato sugerido (padrão para os 4 pontos):**
```diff
-            check(inputDispatcher.send(event, targetDisplayId))
-            event.recycle()
+            try {
+                check(inputDispatcher.send(event, targetDisplayId, waitForResult = false))
+            } finally {
+                event.recycle()
+            }
```

---

## 4. `CpuTemperature.kt` & `DeviceDiagnostics.kt`

### BUG-09 — I/O síncrono de sysfs na main thread sem cache + falha de unidade/locale
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/CpuTemperature.kt:8-27`
- **Severidade:** **ALTO** (I/O na main thread via `MainActivity.kt:723` e `PerformanceHud.kt:80`) / **MÉDIO** (escala e locale)
- **Causa raiz:**
  1. `readCelsius()` lista e abre **todos** os `/sys/class/thermal/thermal_zone*/{type,temp}` a cada chamada, sem cache nem throttle. Em Exynos 2200 isso causa jank em chamadas repetidas na main thread.
  2. `if (raw > 1000) raw / 1000.0 else raw` (linha 21) não trata `raw == 1000.0` (1 °C em miligraus).
  3. `"%.1f °C".format(it)` (linha 27) usa o `Locale` default do dispositivo (vírgula em `pt-BR`).
  4. Filtro `type.startsWith("cpu") || type.startsWith("cpullc")` (linha 17) pode omitir zonas térmicas de CPU no Exynos 2200 que usam nomes como `BIG`, `MID`, `LITTLE`, `soc`.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/CpuTemperature.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/CpuTemperature.kt
@@ -1,14 +1,22 @@
 package moe.n4tsu.dextop
 
 import java.io.File
+import java.util.Locale
 
 internal object CpuTemperature {
     private val excludedTypeMarkers = listOf("trip", "bcl", "limit", "threshold", "alarm", "critical")
+    @Volatile private var cachedAtMs = 0L
+    @Volatile private var cachedValue: Double? = null
+    private const val CACHE_TTL_MS = 1000L
 
     fun readCelsius(): Double? {
+        val now = android.os.SystemClock.elapsedRealtime()
+        if (now - cachedAtMs < CACHE_TTL_MS) return cachedValue
         val zones = File("/sys/class/thermal").listFiles { file ->
             file.name.startsWith("thermal_zone")
         }.orEmpty()
@@ -18,12 +26,15 @@ internal object CpuTemperature {
             if (excludedTypeMarkers.any(type::contains)) return@mapNotNull null
             val raw = runCatching { File(zone, "temp").readText().trim().toDouble() }.getOrNull()
                 ?: return@mapNotNull null
-            val celsius = if (raw > 1000) raw / 1000.0 else raw
+            val celsius = if (raw >= 1000.0) raw / 1000.0 else raw
             celsius.takeIf { it in -20.0..150.0 }
         }
-        return candidates.maxOrNull()
+        return candidates.maxOrNull().also {
+            cachedValue = it
+            cachedAtMs = now
+        }
     }
 
-    fun formatted(): String = readCelsius()?.let { "%.1f °C".format(it) } ?: "-- °C"
+    fun formatted(): String = readCelsius()?.let { String.format(Locale.US, "%.1f °C", it) } ?: "-- °C"
 }
```

### BUG-10 — `DeviceDiagnostics.metrics()` sem null-safety em `getSystemService`, sem checar `Int.MIN_VALUE` em `batteryPercent`, e locale dependente
- **Arquivo:Linha:** `android/app/src/main/kotlin/moe/n4tsu/dextop/DeviceDiagnostics.kt:159-184`
- **Severidade:** **MÉDIO** (risco de crash / dado inválido) e **ALTO** (chamado sincronamente na main thread em `MainActivity.kt:723`)
- **Causa raiz:**
  1. `context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)` (linha 161) e `battery.getIntProperty(...)` (linhas 163–165) não usam null-safety.
  2. `batteryPercent` pode retornar `Int.MIN_VALUE` ou negativo em dispositivos sem suporte à propriedade (apenas `currentMicroamps` é validado).
  3. `String.format("%.2f", powerWatts)` (linha 178) depende do `Locale` default.
  4. `report()` (linhas 59, 122, 144) também chama `getSystemService(AccessibilityManager::class.java)`, `getApplicationLabel(...)` e `queryIntentActivities(...)` sem `runCatching` e na main thread.
- **Patch exato sugerido:**
```diff
--- a/android/app/src/main/kotlin/moe/n4tsu/dextop/DeviceDiagnostics.kt
+++ b/android/app/src/main/kotlin/moe/n4tsu/dextop/DeviceDiagnostics.kt
@@ -158,25 +158,26 @@ internal class DeviceDiagnostics(private val context: Context) {
 
     fun metrics(inputMode: String, fps: Double): Map<String, Any> {
         val memory = ActivityManager.MemoryInfo().also {
-            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
+            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it)
         }
         val battery = context.getSystemService(BatteryManager::class.java)
-        val batteryPercent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
-        val currentMicroamps = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
+        val batteryPercent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
+            ?.takeIf { it in 0..100 } ?: -1
+        val currentMicroamps = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
+            ?: Int.MIN_VALUE
         val voltageMillivolts = runCatching {
             context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                 ?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
         }.getOrDefault(0)
         val powerWatts = if (currentMicroamps != Int.MIN_VALUE && voltageMillivolts > 0) {
             kotlin.math.abs(currentMicroamps.toDouble()) * voltageMillivolts / 1_000_000_000.0
         } else 0.0
         val runtime = Runtime.getRuntime()
         return mapOf(
             "memoryMb" to ((runtime.totalMemory() - runtime.freeMemory()) / 1048576),
             "availableMemoryMb" to (memory.availMem / 1048576),
             "batteryPercent" to batteryPercent,
-            "powerWatts" to String.format("%.2f", powerWatts),
+            "powerWatts" to String.format(java.util.Locale.US, "%.2f", powerWatts),
             "cpuTemperature" to CpuTemperature.formatted(),
             "inputMode" to inputMode,
             "refreshRate" to context.display?.refreshRate?.toDouble().orEmpty(),
             "fps" to fps
         )
     }
```
