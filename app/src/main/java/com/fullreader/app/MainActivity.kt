package com.fullreader.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fullreader.app.ui.FullReaderApp
import com.fullreader.app.ui.MainViewModel
import com.fullreader.app.ui.theme.FullReaderTheme

class MainActivity : ComponentActivity() {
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
}
