package com.fullreader.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fullreader.app.ui.FullReaderApp
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.theme.FullReaderTheme

class MainActivity : ComponentActivity() {

    /**
     * Installed by the reader while "音量键翻页" is on. Returns true when the
     * key was consumed as a page turn.
     *
     * Volume keys have to be intercepted at the activity — Compose never sees
     * them, because the system volume UI claims them first. We swallow the
     * matching ACTION_UP as well, otherwise the volume panel still flashes on
     * screen after a page turn.
     */
    var volumeKeyHandler: ((forward: Boolean) -> Boolean)? = null

    private var swallowVolumeUpFor: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FullReaderTheme {
                val viewModel: MainViewModel = viewModel()
                FullReaderApp(viewModel)
            }
        }
    }

    // androidx marks ComponentActivity.dispatchKeyEvent @RestrictedApi to stop
    // other libraries calling it; overriding it in one's own activity — and
    // delegating to super for everything not handled — is the supported way to
    // see hardware keys, which Compose never receives.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isVolume = code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP
        if (isVolume) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    val handler = volumeKeyHandler
                    if (handler != null && handler(code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
                        swallowVolumeUpFor = code
                        return true
                    }
                }
                KeyEvent.ACTION_UP -> if (swallowVolumeUpFor == code) {
                    swallowVolumeUpFor = null
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        volumeKeyHandler = null
        super.onDestroy()
    }
}
