package com.amesingularity.snipjpeg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import com.amesingularity.snipjpeg.ui.crop.CropEditorScreen
import com.amesingularity.snipjpeg.ui.crop.CropViewModel
import com.amesingularity.snipjpeg.ui.screen.StartScreen
import com.amesingularity.snipjpeg.ui.theme.SnipJPEGTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val vm: CropViewModel = ViewModelProvider(this)[CropViewModel::class.java]
        setContent {
            SnipJPEGTheme {
                val state by vm.uiState.collectAsState()
                val error by vm.errorMessage.collectAsState()
                when (val s = state) {
                    CropViewModel.UiState.Start -> StartScreen(
                        onPickImage = { uri -> vm.onImagePicked(uri) },
                        errorMessage = error,
                        onErrorShown = vm::consumeError,
                    )
                    is CropViewModel.UiState.Editor -> CropEditorScreen(vm, s)
                }
            }
        }
    }
}
