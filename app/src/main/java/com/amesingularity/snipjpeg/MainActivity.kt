package com.amesingularity.snipjpeg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.amesingularity.snipjpeg.ui.screen.StartScreen
import com.amesingularity.snipjpeg.ui.theme.SnipJPEGTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnipJPEGTheme {
                StartScreen()
            }
        }
    }
}
