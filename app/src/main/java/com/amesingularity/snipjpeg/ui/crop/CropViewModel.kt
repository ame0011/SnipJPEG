package com.amesingularity.snipjpeg.ui.crop

import android.app.Application
import android.content.ContentValues
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amesingularity.snipjpeg.jni.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 画像選択 → ソースコピー → クロップ編集 → ロスレス切り抜き保存 の状態を保持する。
 */
class CropViewModel(app: Application) : AndroidViewModel(app) {

    data class SourceImage(
        val path: String,      // キャッシュ内のソースファイル（ネイティブ入力）
        val width: Int,
        val height: Int,
        val imcuW: Int,        // iMCU サイズ（px、スナップ単位）
        val imcuH: Int,
        val progressive: Boolean,
        val orientation: Int,  // EXIF orientation (1..8)
    )

    sealed interface UiState {
        data object Start : UiState
        data class Editor(val source: SourceImage, val crop: Rect) : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Start)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun consumeError() {
        _errorMessage.value = null
    }

    /** 選択された Uri をキャッシュへコピーし、ヘッダ信息を読み込んでエディタへ。 */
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
            val source = SourceImage(
                path = copied,
                width = info[0],
                height = info[1],
                imcuW = info[2],
                imcuH = info[3],
                progressive = info[4] == 1,
                orientation = info[5],
            )
            _uiState.value = UiState.Editor(
                source = source,
                crop = Rect(0, 0, source.width, source.height),
            )
        }
    }

    /** ソースピクセル空間の crop 矩形（iMCU スナップ＋クランプ済みで保存）。 */
    fun setCrop(rect: Rect) {
        val cur = _uiState.value as? UiState.Editor ?: return
        _uiState.value = cur.copy(crop = snapAndClamp(cur.source, rect))
    }

    fun resetCrop() {
        val cur = _uiState.value as? UiState.Editor ?: return
        _uiState.value = cur.copy(crop = Rect(0, 0, cur.source.width, cur.source.height))
    }

    fun backToStart() {
        _uiState.value = UiState.Start
    }

    /** ロスレス切り抜きを実行し、ギャラリーへ保存して content URI を返す。失敗時 null。 */
    suspend fun applyCrop(): Uri? {
        val cur = _uiState.value as? UiState.Editor ?: return null
        return withContext(Dispatchers.IO) {
            val out = File(getApplication<Application>().cacheDir, "crop_${System.currentTimeMillis()}.jpg")
            val rc = NativeBridge.crop(
                cur.source.path,
                out.path,
                cur.crop.left,
                cur.crop.top,
                cur.crop.width(),
                cur.crop.height(),
            )
            if (rc != 0) return@withContext null
            insertToGallery(out)
        }
    }

    private fun snapAndClamp(src: SourceImage, r: Rect): Rect {
        val mw = src.imcuW
        val mh = src.imcuH
        var l = Math.floorDiv(r.left, mw) * mw
        var t = Math.floorDiv(r.top, mh) * mh
        var rr = Math.floorDiv(r.right, mw) * mw
        var b = Math.floorDiv(r.bottom, mh) * mh
        // 最低 1 iMCU
        if (rr - l < mw) rr = l + mw
        if (b - t < mh) b = t + mh
        l = l.coerceIn(0, src.width - mw)
        t = t.coerceIn(0, src.height - mh)
        rr = rr.coerceIn(l + mw, src.width)
        b = b.coerceIn(t + mh, src.height)
        return Rect(l, t, rr, b)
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

    private fun insertToGallery(file: File): Uri? = runCatching {
        val cr = getApplication<Application>().contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "crop_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SnipJPEG")
        }
        val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching null
        cr.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
        uri
    }.getOrNull()

    private fun appString(@androidx.annotation.StringRes id: Int): String =
        getApplication<Application>().getString(id)

    companion object {
        private const val TAG = "SnipJPEG-VM"
    }
}
