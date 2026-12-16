package com.amesingularity.snipjpeg.ui.crop

import android.app.Application
import android.content.ContentValues
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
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
 * エディタ表示に必要なソース画像情報（キャッシュ内パス＋ヘッダ信息）。
 */
data class SourceImage(
    val path: String,      // キャッシュ内のソースファイル（ネイティブ入力）
    val width: Int,
    val height: Int,
    val imcuW: Int,        // iMCU サイズ（px、スナップ単位）
    val imcuH: Int,
    val progressive: Boolean,
    val orientation: Int,  // EXIF orientation (1..8)
)

/**
 * クロップエディタの VM：ソース読み込みとロスレス切り抜きの保存／共有。
 * crop 矩形は UI 側（rememberSaveable）が保持し、プロセス死後も復元する。
 */
class CropEditorViewModel(app: Application) : AndroidViewModel(app) {

    sealed interface UiState {
        data object Loading : UiState
        data class Ready(val source: SourceImage) : UiState
        data class Error(val message: String) : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var loadedPath: String? = null

    /** キャッシュ内ファイルからヘッダ信息を読み、エディタ表示可能な状態にする。 */
    fun load(sourcePath: String) {
        if (loadedPath == sourcePath) return
        loadedPath = sourcePath
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { NativeBridge.readInfo(sourcePath) }
            if (info == null) {
                Log.e(TAG, "readInfo failed for $sourcePath")
                _uiState.value = UiState.Error(
                    appString(com.amesingularity.snipjpeg.R.string.error_open),
                )
                return@launch
            }
            Log.i(TAG, "source ready: $sourcePath info=${info.joinToString()}")
            _uiState.value = UiState.Ready(
                SourceImage(
                    path = sourcePath,
                    width = info[0],
                    height = info[1],
                    imcuW = info[2],
                    imcuH = info[3],
                    progressive = info[4] == 1,
                    orientation = info[5],
                ),
            )
        }
    }

    /** ロスレス切り抜きをギャラリーへ保存し content URI を返す。失敗時 null。 */
    suspend fun saveCrop(source: SourceImage, crop: Rect): Uri? {
        val file = cropToCache(source, crop) ?: return null
        return withContext(Dispatchers.IO) { insertToGallery(file) }
    }

    /** ロスレス切り抜きを共有用 content URI 化する（ギャラリー保存はしない）。失敗時 null。 */
    suspend fun cropForShare(source: SourceImage, crop: Rect): Uri? {
        val file = cropToCache(source, crop) ?: return null
        val app = getApplication<Application>()
        return runCatching {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        }.getOrNull()
    }

    /** ロスレス切り抜きをキャッシュ内へ書き出す（毎回上書き）。成功時ファイル、失敗時 null。 */
    private suspend fun cropToCache(source: SourceImage, crop: Rect): File? =
        withContext(Dispatchers.IO) {
            val app = getApplication<Application>()
            // FileProvider の root は「ファイルの親ディレクトリ」でなければならないため専用サブディレクトリを使う
            val dir = File(app.cacheDir, CROP_DIR_NAME)
            dir.mkdirs()
            val out = File(dir, CROP_FILE_NAME)
            val rc = NativeBridge.crop(
                source.path,
                out.path,
                crop.left,
                crop.top,
                crop.width(),
                crop.height(),
            )
            if (rc != 0) null else out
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
        try {
            // 出力ストリームへ書き込む。失敗・null ストリーム時は中途エントリを削除して null 扱いにする
            cr.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
                ?: error("openOutputStream returned null")
            uri
        } catch (t: Throwable) {
            cr.delete(uri, null, null)
            throw t
        }
    }.getOrNull()

    private fun appString(@androidx.annotation.StringRes id: Int): String =
        getApplication<Application>().getString(id)

    companion object {
        private const val TAG = "SnipJPEG-EditorVM"

        /** ロスレス切り抜き出力のサブディレクトリ名（FileProvider はこのディレクトリのみ公開）。 */
        private const val CROP_DIR_NAME = "crop"

        /** ロスレス切り抜き出力の固定名（キャッシュ蓄積を防ぐため毎回上書き）。 */
        private const val CROP_FILE_NAME = "crop_output.jpg"
    }
}

/**
 * 指定矩形を iMCU 境界にスナップし、画像内へクランプする（最低 1 iMCU）。
 * ドラッグ中の生矩形 → 確定矩形の純粋変換。
 */
internal fun snapAndClamp(src: SourceImage, r: Rect): Rect {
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