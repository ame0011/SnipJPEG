package com.amesingularity.snipjpeg.ui.screen

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amesingularity.snipjpeg.jni.NativeBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.io.File

/**
 * 切り抜き必要メモリが端末予算を超過した時の確認状態。
 * 非 null の間 StartScreen がダイアログを表示し、エディタへの遷移を保留する。
 */
data class LargeImageWarning(
    val path: String,          // 保留中のキャッシュパス（確認時にエディタへ送る）
    val displayName: String?,  // 元のファイル名（エディタ表示用、取得できなければ null）
    val width: Int,
    val height: Int,
    val estimatedMB: Int,      // ネイティブ側の係数メモリ推定値（MB）
)

/**
 * 画像読み込み成功時の単発イベントペイロード（ナビゲーション用）。
 * [displayName] は選択 Uri の DISPLAY_NAME から得た元のファイル名
 * （取得できなければ null）。
 */
data class ReadyImage(
    val path: String,
    val displayName: String?,
)

/**
 * 起動画面の VM：画像選択 → キャッシュコピー → ヘッダ読み込み → エディタへのナビゲーション。
 */
class StartViewModel(app: Application) : AndroidViewModel(app) {

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /** 切り抜き必要メモリが端末予算を超過した時の確認状態（null = 確認不要）。 */
    private val _confirmLoad = MutableStateFlow<LargeImageWarning?>(null)
    val confirmLoad: StateFlow<LargeImageWarning?> = _confirmLoad.asStateFlow()

    fun consumeError() {
        _errorMessage.value = null
    }

    /** 読み込み成功時のキャッシュ内パス＋元のファイル名を送る単発イベント（ナビゲーション用）。 */
    private val _imageReady = Channel<ReadyImage>(Channel.BUFFERED)
    val imageReady = _imageReady.receiveAsFlow()

    /** 画像選択後のコピー・ヘッダ読み込み中か（UI のローディング表示用）。 */
    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    /** 現在実行中の画像選択処理（新しい選択でキャンセルして直列化する）。 */
    private var pickJob: Job? = null

    /** 選択ごとの通し番号（古い処理の完了で最新のローディング表示を消さないため）。 */
    private var pickSeq = 0L

    /** 選択された Uri をキャッシュへコピーし、ヘッダ情報を確認してエディタへ移行する。 */
    fun onImagePicked(uri: Uri) {
        Log.i(TAG, "picked: $uri")
        val prev = pickJob
        prev?.cancel()
        val seq = ++pickSeq
        _isProcessing.value = true
        // 新しい選択が入ったら保留中の巨大画像確認は破棄する（キャッシュも破棄）
        _confirmLoad.value?.let { deleteCached(it.path) }
        _confirmLoad.value = null
        pickJob = viewModelScope.launch {
            try {
                // 前の処理が完全に止まるまで待ち、コピー・キャッシュ削除が並行しないようにする
                // （このジョブ自体がキャンセルされても待機は完遂し、後続との直列性を保つ）
                withContext(NonCancellable) { prev?.join() }
                ensureActive()

                var copiedPath: String? = null
                var handedOff = false
                try {
                    // 古い選択や前回異常終了で残ったソースキャッシュを一掃してからコピーする
                    withContext(Dispatchers.IO) { purgeSources() }
                    ensureActive()

                    // 元のファイル名（DISPLAY_NAME）：エディタ／プレビューのトップバー表示用。
                    // 取得できなければ null（画面側ではサブタイトル非表示）。
                    val displayName = withContext(Dispatchers.IO) { queryDisplayName(uri) }

                    val copiedOk = withContext(Dispatchers.IO) {
                        copiedPath = copyToCache(uri)
                        copiedPath != null
                    }
                    if (!copiedOk) {
                        Log.e(TAG, "copyToCache failed for $uri")
                        _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_open)
                        return@launch
                    }
                    val copied = copiedPath ?: return@launch

                    val info = withContext(Dispatchers.IO) { NativeBridge.readInfo(copied) }
                    if (info == null) {
                        Log.e(TAG, "readInfo failed for $copied")
                        _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_not_jpeg)
                        return@launch
                    }
                    // ロスレス JPEG（SOF3 等）は DCT 係数コピーによるロスレス切り抜き不可のため入力時点ではじく
                    if (info[6] == 1) {
                        Log.w(TAG, "lossless JPEG rejected: $copied")
                        _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_lossless)
                        return@launch
                    }
                    // MCU（切り抜きの最小単位）より小さい画像は確定矩形のクランプ上限が負となり
                    // 例外となるため入力時点ではじく
                    if (info[0] < info[2] || info[1] < info[3]) {
                        Log.w(TAG, "sub-MCU image rejected: $copied ${info[0]}x${info[1]} mcu=${info[2]}x${info[3]}")
                        _errorMessage.value = appString(com.amesingularity.snipjpeg.R.string.error_too_small)
                        return@launch
                    }
                    // 巨大画像：切り抜き必要メモリの推定値が端末予算を超える場合、
                    // 遷移を保留して確認ダイアログを出し、続行か中止かをユーザーに選ばせる
                    val budgetMB = withContext(Dispatchers.IO) { memoryBudgetMB() }
                    ensureActive()
                    if (info[7].toLong() > budgetMB) {
                        Log.w(TAG, "large image needs confirmation: $copied ${info[0]}x${info[1]} ~${info[7]}MB")
                        _confirmLoad.value =
                            LargeImageWarning(copied, displayName, info[0], info[1], info[7])
                        handedOff = true
                        return@launch
                    }
                    Log.i(TAG, "source ready: $copied info=${info.joinToString()}")
                    _imageReady.send(ReadyImage(copied, displayName))
                    handedOff = true
                } finally {
                    // エディタへ引き継がなかったコピーは失敗・キャンセル時に残留させない
                    if (!handedOff) copiedPath?.let { deleteCached(it) }
                }
            } finally {
                // 最新の選択処理が完了・警告表示・失敗・キャンセルのいずれで終わっても表示を戻す
                if (seq == pickSeq) _isProcessing.value = false
            }
        }
    }

    /** ダイアログ確認時：保留中のソースをエディタへ送る（予算超過でも強引に読み込む）。 */
    fun confirmLargeLoad() {
        val warning = _confirmLoad.value ?: return
        _confirmLoad.value = null
        if (_imageReady.trySend(ReadyImage(warning.path, warning.displayName)).isFailure) {
            deleteCached(warning.path)
        }
    }

    /** ダイアログ中止時：保留中のソースとキャッシュコピーを破棄する。 */
    fun cancelLargeLoad() {
        val warning = _confirmLoad.value ?: return
        _confirmLoad.value = null
        viewModelScope.launch(Dispatchers.IO) { deleteCached(warning.path) }
    }

    override fun onCleared() {
        _confirmLoad.value?.let { deleteCached(it.path) }
        _confirmLoad.value = null
        super.onCleared()
    }

    /** 選択 Uri から元のファイル名（DISPLAY_NAME）を照会する。失敗・取得不能時は null。 */
    private fun queryDisplayName(uri: Uri): String? = try {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w(TAG, "queryDisplayName failed for $uri", t)
        null
    }

    /** 選択 Uri をキャッシュへコピーする。途中キャンセル・失敗時は書きかけファイルを削除する。 */
    private suspend fun copyToCache(uri: Uri): String? {
        val app = getApplication<Application>()
        val dst = File(app.cacheDir, SOURCE_PREFIX + System.currentTimeMillis() + ".jpg")
        var success = false
        try {
            val input = app.contentResolver.openInputStream(uri)
            if (input == null) {
                Log.e(TAG, "openInputStream returned null for $uri")
                return null
            }
            input.use { ins ->
                dst.outputStream().use { out ->
                    val buf = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = ins.read(buf)
                        if (n < 0) break
                        if (n > 0) out.write(buf, 0, n)
                    }
                }
            }
            success = true
            return dst.absolutePath
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "copyToCache error", t)
            return null
        } finally {
            if (!success) dst.delete()
        }
    }

    /** ソースキャッシュ（src_*）をすべて削除する（前回選択・異常終了の残留を含む）。 */
    private fun purgeSources() {
        getApplication<Application>().cacheDir
            .listFiles { f -> f.name.startsWith(SOURCE_PREFIX) }
            ?.forEach { it.delete() }
    }

    /** キャッシュファイルを削除する（失敗しても処理は継続する）。 */
    private fun deleteCached(path: String) {
        val f = File(path)
        if (f.exists() && !f.delete()) {
            Log.w(TAG, "failed to delete cache file: $path")
        }
    }

    private fun appString(@androidx.annotation.StringRes id: Int): String =
        getApplication<Application>().getString(id)

    /** 切り抜きメモリ予算（MB）：端末総 RAM の固定割合（totalMem / MEMORY_BUDGET_DIVISOR）。 */
    private fun memoryBudgetMB(): Long {
        val am = getApplication<Application>()
            .getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalBytes = if (mi.totalMem > 0L) mi.totalMem else FALLBACK_TOTAL_MEM_BYTES
        return totalBytes / MEMORY_BUDGET_DIVISOR / (1024L * 1024L)
    }

    companion object {
        private const val TAG = "SnipJPEG-StartVM"

        /** ソースキャッシュファイルの接頭辞（purgeSources が古いコピーの削除に使う）。 */
        private const val SOURCE_PREFIX = "src_"

        /** キャッシュコピーのバッファサイズ（キャンセル応答性のためチャンクごとに確認する）。 */
        private const val COPY_BUFFER_SIZE = 64 * 1024

        /** 切り抜きメモリ予算 = 端末総 RAM ÷ この値。 */
        private const val MEMORY_BUDGET_DIVISOR = 4

        /** totalMem が取得できない場合のフォールバック総 RAM（512MB、保守的）。 */
        private const val FALLBACK_TOTAL_MEM_BYTES = 512L * 1024L * 1024L
    }
}