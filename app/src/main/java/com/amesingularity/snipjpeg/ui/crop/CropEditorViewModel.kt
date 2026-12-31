package com.amesingularity.snipjpeg.ui.crop

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amesingularity.snipjpeg.jni.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** MediaStoreへの保存操作をテストから差し替えられるようにする。 */
internal interface GalleryStore {
    fun insert(uri: Uri, values: ContentValues): Uri?
    fun openOutputStream(uri: Uri): OutputStream?
    fun update(uri: Uri, values: ContentValues): Int
    fun delete(uri: Uri)
}

/**
 * エディタ表示に必要なソース画像情報（キャッシュ内パス＋ヘッダ情報）。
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
    private var loadGeneration = 0

    /** キャッシュ内ファイルからヘッダ情報を読み、エディタ表示可能な状態にする。 */
    fun load(sourcePath: String) {
        load(sourcePath) { NativeBridge.readInfo(it) }
    }

    /** 読み込み結果が古い要求のもので上書きされないよう、最新の世代だけを適用する。 */
    internal fun load(
        sourcePath: String,
        infoReader: suspend (String) -> IntArray?,
    ): Job? {
        // 成功済み・読み込み中の同一パスは再実行しない
        if (loadedPath == sourcePath) return null
        loadedPath = sourcePath
        val generation = ++loadGeneration
        _uiState.value = UiState.Loading
        return viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { infoReader(sourcePath) }
            if (generation != loadGeneration) return@launch

            if (info == null) {
                // 失敗時は同じパスでの再試行を許可する（Error のまま固定しない）
                loadedPath = null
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
    suspend fun saveCrop(source: SourceImage, crop: Rect, keepMetadata: Boolean): Uri? {
        val file = cropToCache(source, crop, keepMetadata) ?: return null
        return try {
            withContext(Dispatchers.IO) { insertToGallery(file) }
        } finally {
            // ギャラリーへ複製済みのため作業用キャッシュは残さない
            file.delete()
        }
    }

    /** ロスレス切り抜きを共有用 content URI 化する（ギャラリー保存はしない）。失敗時 null。 */
    suspend fun cropForShare(source: SourceImage, crop: Rect, keepMetadata: Boolean): Uri? {
        val file = cropToCache(source, crop, keepMetadata) ?: return null
        val app = getApplication<Application>()
        return try {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        } catch (t: Throwable) {
            Log.e(TAG, "getUriForFile failed", t)
            file.delete()
            null
        }
    }

    /**
     * ロスレス切り抜きをキャッシュ内へ書き出す。共有中の chooser が読む前に上書きしないよう
     * 毎回ユニーク名で作成し、古いキャッシュは一定数だけ残して掃除する。成功時ファイル、失敗時 null。
     */
    private suspend fun cropToCache(source: SourceImage, crop: Rect, keepMetadata: Boolean): File? =
        withContext(Dispatchers.IO) {
            val app = getApplication<Application>()
            // FileProvider の root は「ファイルの親ディレクトリ」でなければならないため専用サブディレクトリを使う
            val dir = File(app.cacheDir, CROP_DIR_NAME)
            if (!dir.isDirectory && !dir.mkdirs()) {
                Log.e(TAG, "failed to create crop cache dir: $dir")
                return@withContext null
            }
            val out = try {
                File.createTempFile(CROP_FILE_PREFIX, CROP_FILE_SUFFIX, dir)
            } catch (t: Throwable) {
                Log.e(TAG, "failed to create crop cache file", t)
                return@withContext null
            }
            val rc = NativeBridge.crop(
                source.path,
                out.path,
                crop.left,
                crop.top,
                crop.width(),
                crop.height(),
                keepMetadata,
            )
            if (rc != 0) {
                out.delete()
                null
            } else {
                pruneOldCrops(out)
                out
            }
        }

    /** 最新の [keep] を含め [MAX_CACHED_CROPS] 個だけ残し、古い切り抜きキャッシュを削除する。 */
    private fun pruneOldCrops(keep: File) {
        val dir = keep.parentFile ?: return
        val old = dir.listFiles { f ->
            f.isFile && f != keep && f.name.startsWith(CROP_FILE_PREFIX)
        }?.sortedByDescending { it.lastModified() } ?: return
        old.drop(MAX_CACHED_CROPS - 1).forEach { it.delete() }
    }

    /**
     * キャッシュ内の JPEG をギャラリーへ登録する。
     *
     * API 29+ は Scoped Storage の手順（RELATIVE_PATH + IS_PENDING）で書き込む。
     * API 28 以下は RELATIVE_PATH が存在しないため、公開 Pictures 配下の実パスを
     * DATA に指定して MediaProvider に登録する（呼び出し前に WRITE_EXTERNAL_STORAGE
     * の実行時許可が必要）。
     */
    private fun insertToGallery(file: File): Uri? =
        insertToGallery(
            file,
            ContentResolverGalleryStore(getApplication<Application>().contentResolver),
            Build.VERSION.SDK_INT,
        )

    @Suppress("DEPRECATION")
    internal fun insertToGallery(
        file: File,
        store: GalleryStore,
        sdkInt: Int,
    ): Uri? = runCatching {
        val app = getApplication<Application>()
        val displayName = "crop_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (sdkInt >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_DIR)
                // 書き込み途中のエントリをギャラリーから見せない（完了時に解除する）
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    LEGACY_DIR_NAME,
                )
                if (!dir.isDirectory && !dir.mkdirs()) {
                    error("failed to create $dir")
                }
                put(MediaStore.Images.Media.DATA, File(dir, displayName).absolutePath)
            }
        }
        val uri = store.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching null
        try {
            // 出力ストリームへ書き込む。失敗・null ストリーム時は中途エントリを削除して null 扱いにする
            store.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
                ?: error("openOutputStream returned null")
            if (sdkInt >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                val updated = store.update(uri, done)
                if (updated != 1) error("IS_PENDING update failed: $updated")
            }
            uri
        } catch (t: Throwable) {
            store.delete(uri)
            throw t
        }
    }.getOrNull()

    private fun appString(@androidx.annotation.StringRes id: Int): String =
        getApplication<Application>().getString(id)

    companion object {
        private const val TAG = "SnipJPEG-EditorVM"

        /** ロスレス切り抜き出力のサブディレクトリ名（FileProvider はこのディレクトリのみ公開）。 */
        private const val CROP_DIR_NAME = "crop"

        /** 切り抜きキャッシュのファイル名接頭辞（古いファイルの一括掃除に使用）。 */
        private const val CROP_FILE_PREFIX = "crop_"

        /** 切り抜きキャッシュのファイル名接尾辞。 */
        private const val CROP_FILE_SUFFIX = ".jpg"

        /** 共有用に残す切り抜きキャッシュの最大個数（開いている chooser の読み出し猶予を確保しつつ蓄積を防ぐ）。 */
        private const val MAX_CACHED_CROPS = 8

        /** API 29+ の保存先（Pictures 配下）。 */
        private const val RELATIVE_DIR = "Pictures/SnipJPEG"

        /** API 28 以下の保存先ディレクトリ名（Pictures 配下）。 */
        private const val LEGACY_DIR_NAME = "SnipJPEG"
    }
}

internal class ContentResolverGalleryStore(
    private val cr: ContentResolver,
) : GalleryStore {
    override fun insert(uri: Uri, values: ContentValues): Uri? =
        cr.insert(uri, values)

    override fun openOutputStream(uri: Uri): OutputStream? = cr.openOutputStream(uri)

    override fun update(uri: Uri, values: ContentValues): Int =
        cr.update(uri, values, null, null)

    override fun delete(uri: Uri) {
        cr.delete(uri, null, null)
    }
}

/** 値を最も近い iMCU 境界（mcu の倍数）へ丸める。 */
private fun alignNearest(v: Int, mcu: Int): Int =
    Math.floorDiv(v + mcu / 2, mcu) * mcu

/**
 * 指定矩形を iMCU 境界にスナップし、画像内へクランプする（最低 1 iMCU）。
 * ドラッグ中の生矩形 → 確定矩形の純粋変換（冪等）。
 *
 * - 左上は iMCU 境界へ丸め、iMCU 整列を保ったまま画像内へクランプする
 *   （transupp のクロップ開始点は iMCU 整列が必須）。
 * - 右・下も iMCU 境界へ丸めるが、画像端（src.width / height）を上限に
 *   クランプして端数の iMCU 帯まで選択できるようにする。
 *   端数帯を許容しても左上が整列していれば transupp は出力サイズを
 *   そのまま採用するため、表示矩形と出力画像が一致する。
 */
internal fun snapAndClamp(src: SourceImage, r: Rect): Rect {
    val c = snapAndClampCoords(src, r.left, r.top, r.right, r.bottom)
    return Rect(c[0], c[1], c[2], c[3])
}

/** [snapAndClamp] の純粋計算部。座標 (left, top, right, bottom) → [left, top, right, bottom]。 */
internal fun snapAndClampCoords(
    src: SourceImage,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): IntArray {
    val mw = src.imcuW
    val mh = src.imcuH
    var l = alignNearest(left, mw)
    var t = alignNearest(top, mh)
    // 右・下が画像端に達している場合は端数の iMCU 帯も含めて画像端まで選択する
    // （端数が iMCU の半分未満でも画像端を切り落とさず、再スナップしても不変にする）
    var rr = if (right >= src.width) src.width else alignNearest(right, mw)
    var b = if (bottom >= src.height) src.height else alignNearest(bottom, mh)
    // 最低 1 iMCU
    if (rr - l < mw) rr = l + mw
    if (b - t < mh) b = t + mh
    // 左上は iMCU 整列を保ったまま画像内へクランプ（画像は 1 iMCU 以上を保証）
    val maxL = Math.floorDiv(src.width - mw, mw) * mw
    val maxT = Math.floorDiv(src.height - mh, mh) * mh
    l = l.coerceIn(0, maxL)
    t = t.coerceIn(0, maxT)
    // 右・下は画像端まで許容（端数 iMCU 帯）し、最低 1 iMCU を保証
    rr = rr.coerceIn(l + mw, src.width)
    b = b.coerceIn(t + mh, src.height)
    return intArrayOf(l, t, rr, b)
}