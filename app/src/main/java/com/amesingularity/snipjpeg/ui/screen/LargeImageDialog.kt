package com.amesingularity.snipjpeg.ui.screen

import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.OnBackInvokedDefaultInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.amesingularity.snipjpeg.R
import kotlinx.coroutines.CancellationException
import nl.dionsegijn.konfetti.compose.rememberReduceMotion
import kotlinx.coroutines.launch

/**
 * 大きい画像の確認ダイアログ（predictive back 対応）。
 *
 * カードは scale + fade で出現する（Expressive scheme 追従）。Compose の Dialog は
 * 独立したウィンドウであり、その上の back ジェスチャーは
 * そのウィンドウ自身の OnBackInvokedDispatcher で処理され、Activity 側の
 * dispatcher には届かない。そのため dialog ウィンドウの dispatcher を
 * NavigationEventDispatcher へブリッジし、
 * LocalNavigationEventDispatcherOwner として明示提供する。PredictiveBackHandler が
 * ジェスチャーの progress を受け取り、カードが scale + fade で追従する。完了時は
 * dismiss、ドラッグ中にキャンセルされたら弾性で元へ戻す。
 *
 * API 33 未満ではブリッジを行わず、組み込みの back コールバックが即 dismiss する
 * （従来動作）。
 */
@Composable
fun LargeImageDialog(
    warning: LargeImageWarning,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reduceMotion = rememberReduceMotion()
    // カードの scale：出現時 DialogEnterScale → 1f、predictive back は 1f → DialogRestScale（全閉）
    val cardScale = remember { Animatable(if (reduceMotion) 1f else DialogEnterScale) }
    // カードの fade：出現時 0f → 1f、predictive back は 1f → 0f
    val cardAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    // 出現アニメーションは Expressive scheme に従う（callback は非 composable のため
    // composable 文脈でキャプチャする）
    val motionScheme = MaterialTheme.motionScheme
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            cardScale.snapTo(1f)
            cardAlpha.snapTo(1f)
        } else {
            launch { cardScale.animateTo(1f, motionScheme.defaultSpatialSpec()) }
            launch { cardAlpha.animateTo(1f, motionScheme.defaultEffectsSpec()) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.graphicsLayer {
            scaleX = cardScale.value
            scaleY = cardScale.value
            alpha = cardAlpha.value
        },
        title = {
            // predictive back のブリッジは dialog ウィンドウの composition 内
            // （LocalView が dialog ウィンドウの view になる場所）で解決する必要がある
            PredictiveBackBridge(cardScale, cardAlpha, onDismiss, reduceMotion)
            Text(text = stringResource(R.string.dialog_large_title))
        },
        text = {
            Text(
                text = stringResource(
                    R.string.dialog_large_message,
                    warning.width,
                    warning.height,
                    warning.estimatedMB,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.dialog_load_anyway),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.dialog_cancel))
            }
        },
    )
}

/**
 * dialog ウィンドウ自身の OnBackInvokedDispatcher（API 33+）を
 * NavigationEventDispatcher へブリッジし、PredictiveBackHandler で
 * カードアニメーションを駆動する。dialog ウィンドウの composition 内から呼ぶこと。
 */
@Composable
private fun PredictiveBackBridge(
    cardScale: Animatable<Float, AnimationVector1D>,
    cardAlpha: Animatable<Float, AnimationVector1D>,
    onDismiss: () -> Unit,
    reduceMotion: Boolean,
) {
    // PredictiveBackHandler のコールバックは非 composable のため、
    // モーションスキーマは composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme
    val view = LocalView.current
    val dialogWindow = remember(view) {
        (view as? DialogWindowProvider)?.window
            ?: (view.parent as? DialogWindowProvider)?.window
    }

    // API 33+ かつ window 解決時のみブリッジ owner を生成する
    val bridgedOwner: BridgedNavigationEventDispatcherOwner? = remember(dialogWindow) {
        if (dialogWindow != null && Build.VERSION.SDK_INT >= 33) {
            val dispatcher = NavigationEventDispatcher()
            dispatcher.addInput(OnBackInvokedDefaultInput(dialogWindow.onBackInvokedDispatcher))
            BridgedNavigationEventDispatcherOwner(dispatcher)
        } else {
            null
        }
    }

    DisposableEffect(bridgedOwner) {
        onDispose { bridgedOwner?.dispatcher?.dispose() }
    }

    // ブリッジ済み owner が存在する場合のみ提供する（API < 33 は従来動作にフォールバック）
    val providedLocals =
        if (bridgedOwner != null) {
            arrayOf(LocalNavigationEventDispatcherOwner provides bridgedOwner)
        } else {
            emptyArray()
        }

    CompositionLocalProvider(*providedLocals) {
        PredictiveBackHandler(enabled = true) { progress ->
            try {
                progress.collect { event ->
                    if (reduceMotion) {
                        cardScale.snapTo(1f)
                        cardAlpha.snapTo(1f)
                    } else {
                        val p = event.progress
                        cardScale.snapTo(lerp(1f, DialogRestScale, p))
                        cardAlpha.snapTo(lerp(1f, 0f, p))
                    }
                }
                // ジェスチャー完了 → dismiss
                onDismiss()
            } catch (e: CancellationException) {
                // ジェスチャーキャンセル → 元へ戻す
                if (reduceMotion) {
                    cardScale.snapTo(1f)
                    cardAlpha.snapTo(1f)
                } else {
                    cardScale.animateTo(1f, motionScheme.defaultSpatialSpec())
                    cardAlpha.animateTo(1f, motionScheme.defaultEffectsSpec())
                }
            }
        }
    }
}

/** dialog ウィンドウ専用のブリッジ dispatcher を保持する [NavigationEventDispatcherOwner]。 */
private class BridgedNavigationEventDispatcherOwner(
    val dispatcher: NavigationEventDispatcher,
) : NavigationEventDispatcherOwner {
    override val navigationEventDispatcher: NavigationEventDispatcher = dispatcher
}

// 出現アニメーション開始時のカード scale（Expressive 風：少し小さく出現して拡張）
private const val DialogEnterScale = 0.9f

// back ジェスチャー全進捗時のカード scale（全閉時）
private const val DialogRestScale = 0.92f