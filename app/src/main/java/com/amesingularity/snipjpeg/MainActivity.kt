package com.amesingularity.snipjpeg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.amesingularity.snipjpeg.ui.nav.SnipNavHost
import com.amesingularity.snipjpeg.ui.theme.SnipJPEGTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnipJPEGTheme {
                SnipNavHost()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // ColorOS 17では、DecorViewの添付時に予測戻るの進捗イベントが届かない場合があり、
        // レイアウト属性を再適用してColorOS固有の状態をクリアする。
        window.decorView.post {
            if (!isDestroyed && window.decorView.isAttachedToWindow) {
                windowManager.updateViewLayout(window.decorView, window.attributes)
            }
        }
    }
}