package moe.n4tsu.dextop

import android.view.InputEvent

internal class InputDispatcher(
    private val privilegedAccess: PrivilegedAccess,
    private val observer: ((InputEvent, Int, Boolean, Throwable?) -> Unit)? = null
) {
    private val service by lazy {
        privilegedAccess.service("input", "android.hardware.input.IInputManager")
    }
    private val injectMethod by lazy {
        Class.forName("android.hardware.input.IInputManager")
            .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }
    private val setDisplayMethod by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    fun send(event: InputEvent, displayId: Int, waitForResult: Boolean = false): Boolean {
        var accepted = false
        var failure: Throwable? = null
        try {
            setDisplayMethod.invoke(event, displayId)
            // Default to async (0) to avoid blocking Binder IPC on every mouse/key/touch event.
            // Diagnostic callers can still pass waitForResult = true explicitly.
            val mode = if (waitForResult) INJECT_WAIT_FOR_RESULT else INJECT_ASYNC
            accepted = injectMethod.invoke(service, event, mode) as Boolean
        } catch (error: Throwable) {
            failure = error
        }
        observer?.let { cb -> runCatching { cb.invoke(event, displayId, accepted, failure) } }
        return accepted
    }

    private companion object {
        const val INJECT_ASYNC = 0
        const val INJECT_WAIT_FOR_RESULT = 1
    }
}
