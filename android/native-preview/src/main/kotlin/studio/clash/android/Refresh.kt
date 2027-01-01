package studio.clash.android

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Window
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal data class ScreenMode(val width: Int, val height: Int, val hz: Float)

internal fun refreshTarget(current: ScreenMode, modes: List<ScreenMode>): Float =
    modes.asSequence().filter { it.width == current.width && it.height == current.height }
        .map { it.hz }.filter { it.isFinite() && it > 60.5f }.maxOrNull() ?: 0f

// Some vendor builds advertise an API level without exposing the optional view API.
private inline fun <T> displayCall(fallback:T, action:()->T):T =
    try { action() } catch (_:LinkageError) { fallback } catch (_:RuntimeException) { fallback }

// Only vote for modes at the current resolution. Do not change system settings.
@Composable
internal fun refreshPreference(window: Window, enabled: Boolean): Float {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var peak by remember { mutableFloatStateOf(0f) }
    DisposableEffect(window, view, lifecycle, enabled) {
        val manager = view.context.getSystemService(DisplayManager::class.java)
        val original = window.attributes.preferredRefreshRate
        val viewDefault = if (Build.VERSION.SDK_INT >= 35) displayCall<Float?>(null) { view.requestedFrameRate } else null
        fun applyRate(hz: Float, high: Boolean = false) {
            if (Build.VERSION.SDK_INT >= 35 && viewDefault!=null) displayCall(Unit) {
                val vote = if (high) android.view.View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else viewDefault
                if (view.requestedFrameRate != vote) view.requestedFrameRate = vote
            }
            val attrs = window.attributes
            if (attrs.preferredRefreshRate != hz) {
                attrs.preferredRefreshRate = hz
                displayCall(Unit) { window.attributes = attrs }
            }
        }
        fun update() {
            val display = view.display
            if (display == null || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                applyRate(original)
                return
            }
            fun android.view.Display.Mode.screen() = ScreenMode(physicalWidth, physicalHeight, refreshRate)
            peak = displayCall(0f) { refreshTarget(display.mode.screen(), display.supportedModes.map { it.screen() }) }
            val high = enabled && peak > 0f
            applyRate(if (high) peak else original, high)
        }
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = update()
            override fun onDisplayChanged(displayId: Int) = update()
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer)
        manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        update()
        onDispose {
            manager.unregisterDisplayListener(listener)
            lifecycle.removeObserver(observer)
            applyRate(original)
        }
    }
    return peak
}
