package com.fullreader.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import com.fullreader.app.MainActivity

/**
 * Window-level reading affordances that Compose cannot express on its own:
 * screen timeout, screen brightness, immersive system bars and the volume
 * rocker. All three are scoped to the reader — they must be undone the moment
 * the user leaves it, which is why each one is a [DisposableEffect] that
 * restores the previous value in `onDispose` rather than a one-way setter.
 */

/** Resolve the hosting [Activity] from a Compose context, if there is one. */
fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Keeps the screen awake while reading. Without this the display sleeps mid-page
 * on the default 30s timeout, which is the single most-complained-about thing in
 * a reading app.
 */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, enabled) {
        val window = activity?.window
        if (enabled) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/**
 * Applies a reader-local screen brightness.
 *
 * @param brightness -1f follows the system setting; 0f..1f overrides it for
 *   this window only. The override is deliberately window-scoped (not a global
 *   system write) so it needs no permission and evaporates when the reader
 *   closes. Values are floored at a dim-but-visible level so a stray drag to
 *   zero cannot leave the user staring at a black screen.
 */
@Composable
fun ReaderBrightness(brightness: Float) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, brightness) {
        val window = activity?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null) {
            window.attributes = window.attributes.apply {
                screenBrightness = if (brightness < 0f) {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    brightness.coerceIn(0.02f, 1f)
                }
            }
        }
        onDispose {
            if (window != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }
}

/**
 * Hides the status and navigation bars for a true full-page reading surface.
 *
 * The reader previously reserved permanent status-bar and navigation-bar
 * padding, so "immersive" still gave up two strips of the page. Bars stay
 * swipe-revealable ([WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE])
 * so the user is never trapped.
 */
@Composable
fun ImmersiveReading(enabled: Boolean) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, enabled) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (enabled) {
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
}

/**
 * Matches the system-bar icon colour to the page.
 *
 * The manifest theme hard-codes dark status-bar icons, which vanish against the
 * 夜间 and 纯黑 palettes the moment the toolbars are summoned.
 *
 * @param darkPage true when the reading palette is dark, i.e. the bars need
 *   light icons.
 */
@Composable
fun SystemBarIcons(darkPage: Boolean) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, darkPage) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !darkPage
        controller?.isAppearanceLightNavigationBars = !darkPage
        onDispose {
            if (controller != null && previous != null) {
                controller.isAppearanceLightStatusBars = previous
                controller.isAppearanceLightNavigationBars = previous
            }
        }
    }
}

/**
 * Routes the volume rocker to page turns while the reader is on screen.
 *
 * @param onTurn receives true for "next page". Return true to consume the key;
 *   returning false lets the system volume UI handle it as usual (e.g. when the
 *   reading-aloud service is playing and the user really does want volume).
 */
@Composable
fun VolumeKeyPageTurn(enabled: Boolean, onTurn: (forward: Boolean) -> Boolean) {
    val activity = LocalContext.current.findActivity() as? MainActivity
    val handler = remember(onTurn) { onTurn }
    DisposableEffect(activity, enabled, handler) {
        if (activity != null && enabled) activity.volumeKeyHandler = handler
        onDispose {
            if (activity?.volumeKeyHandler === handler) activity.volumeKeyHandler = null
        }
    }
}
