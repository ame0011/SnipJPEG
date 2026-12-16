package com.amesingularity.snipjpeg.ui.screen

import android.app.ActivityManager
import android.app.Application
import android.content.Context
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
 * 切り抜き必要メモリが端末予算を超過した時の確認状態。
 * 非 null の間 StartScreen がダイアログを表示し、エディタへの遷移を保留する。
 */
data class LargeImageWarning(
    val path: String,      // 保留中のキャッシュパス（確認時にエディタへ送る）
    val width: Int,
    val height: Int,
    val estimatedMB: Int,  // ネイティブ側の係数メモリ推定値（MB）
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
            if (info[7].toLong() > budgetMB) {
                Log.w(TAG, "large image needs confirmation: $copied ${info[0]}x${info[1]} ~${info[7]}MB")
                _confirmLoad.value = LargeImageWarning(copied, info[0], info[1], info[7])
                return@launch
            }
            Log.i(TAG, "source ready: $copied info=${info.joinToString()}")
            _imageReady.trySend(copied)
        }
    }

    /** ダイアログ確認時：保留中のソースをエディタへ送る（予算超過でも強引に読み込む）。 */
    fun confirmLargeLoad() {
        val warning = _confirmLoad.value ?: return
        _confirmLoad.value = null
        _imageReady.trySend(warning.path)
    }

    /** ダイアログ中止時：保留中のソースとキャッシュコピーを破棄する。 */
    fun cancelLargeLoad() {
        val warning = _confirmLoad.value ?: return
        _confirmLoad.value = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) { File(warning.path).delete() }
        }
    }

    private fun copyToCache(uri: Uri): String? {
        val app = getApplication<Application>()
        val dst = File(app.cacheDir, SOURCE_PREFIX + System.currentTimeMillis() + ".jpg")
        return try {
            val input = app.contentResolver.openInputStream(uri)
            if (input == null) {
                Log.e(TAG, "openInputStream returned null for $uri")
                return null
            }
            input.use { ins -> dst.outputStream().use { ins.copyTo(it) } }
            purgeOldSources(dst)
            dst.absolutePath
        } catch (t: Throwable) {
            Log.e(TAG, "copyToCache error", t)
            null
        }
    }

    /** 現在のソース以外の古いコピーを削除する（エディタは同時1ソースのみ保持するため蓄積防止）。 */
    private fun purgeOldSources(keep: File) {
        getApplication<Application>().cacheDir
            .listFiles { f -> f.name.startsWith(SOURCE_PREFIX) && f != keep }
            ?.forEach { it.delete() }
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

        /** ソースキャッシュファイルの接頭辞（purgeOldSources が古いコピーの削除に使う）。 */
        private const val SOURCE_PREFIX = "src_"

        /** 切り抜きメモリ予算 = 端末総 RAM ÷ この値。 */
        private const val MEMORY_BUDGET_DIVISOR = 4

        /** totalMem が取得できない場合のフォールバック総 RAM（512MB、保守的）。 */
        private const val FALLBACK_TOTAL_MEM_BYTES = 512L * 1024L * 1024L
    }
}