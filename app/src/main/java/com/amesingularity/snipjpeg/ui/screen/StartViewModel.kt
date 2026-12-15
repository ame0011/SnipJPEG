package com.amesingularity.snipjpeg.ui.screen

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amesingularity.snipjpeg.jni.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 起動画面の VM：画像選択 → キャッシュコピー → ヘッダ読み込み → エディタへのナビゲーション。
 */
class StartViewModel(app: Application) : AndroidViewModel(app) {

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun consumeError() {
        _errorMessage.value = null
    }

    /** 読み込み成功時のキャッシュ内パスを送る単発イベント（ナビゲーション用）。 */
    private val _imageReady = Channel<String>(Channel.BUFFERED)
    val imageReady = _imageReady.receiveAsFlow()

    /** 選択された Uri をキャッシュへコピーし、ヘッダ信息を確認してエディタへ移行する。 */
    fun onImagePicked(uri: Uri) {
        Log.i(TAG, "picked: $uri")
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) { copyToCache(uri) }
            if (copied == null) {
                Log.e(TAG, "copyToCache failed for $uri")
                _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_open)
                return@launch
            }
            val info = withContext(Dispatchers.IO) { NativeBridge.readInfo(copied) }
            if (info == null) {
                Log.e(TAG, "readInfo failed for $copied")
                _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_not_jpeg)
                return@launch
            }
            Log.i(TAG, "source ready: $copied info=${info.joinToString()}")
            _imageReady.trySend(copied)
        }
    }

    private fun copyToCache(uri: Uri): String? {
        val app = getApplication<Application>()
        val dst = File(app.cacheDir, "src_${System.currentTimeMillis()}.jpg")
        return try {
            val input = app.contentResolver.openInputStream(uri)
            if (input == null) {
                Log.e(TAG, "openInputStream returned null for $uri")
                return null
            }
            input.use { ins -> dst.outputStream().use { ins.copyTo(it) } }
            dst.absolutePath
        } catch (t: Throwable) {
            Log.e(TAG, "copyToCache error", t)
            null
        }
    }

    private fun appString(@androidx.annotation.StringRes id: Int): String =
        getApplication<Application>().getString(id)

    companion object {
        private const val TAG = "SnipJPEG-StartVM"
    }
}