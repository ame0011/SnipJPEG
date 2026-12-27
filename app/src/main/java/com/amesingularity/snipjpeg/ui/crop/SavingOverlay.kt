package com.amesingularity.snipjpeg.ui.crop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.amesingularity.snipjpeg.R
import nl.dionsegijn.konfetti.compose.rememberReduceMotion
import com.amesingularity.snipjpeg.ui.shape.squirclePath

/** オーバーレイの scrim（画面全体を少し暗くする）のアルファ値。 */
private const val ScrimAlpha = 0.4f

/** モフィング squircle 本体のサイズ（dp）。 */
private val BlobSize = 120.dp

/** squircle 内のはさみアイコンのサイズ（dp）。 */
private val IconSize = 56.dp

/** squircle のポップイン初期スケール（ここから 1.0 へスプリングで戻る）。 */
private const val PopScaleFrom = 0.5f

/** squircle 指数の往復変化の範囲。2 ≈ 楕円で、大きいほど四角に近い。 */
private const val MorphExponentMin = 2.4f
private const val MorphExponentMax = 4.8f

/** 各往復アニメーションの1周期あたりの時間（ms）。 */
private const val MorphDurationMillis = 1500
private const val BreathDurationMillis = 900
private const val SnipDurationMillis = 1200

/** はさみの呼吸アニメーションの上限スケール（1.0 ↔ この値）。 */
private const val BreathScaleMax = 1.1f

/** はさみのバサバサ回転の端の角度（度）。 */
private const val SnipRotationDegrees = 10f

/**
 * 保存／共有の処理中表示中オーバーレイ：画面全体を少し暗くする scrim＋中央の
 * M3 Expressive 風「モフィング squircle とはさみ」アニメーション。処理中は
 * 全てのタッチを吸収し、下層の要素（戻るボタン等）への干渉を防ぐ。
 */
@Composable
internal fun SavingOverlay() {
    val containerColor = MaterialTheme.colorScheme.primaryContainer
    val iconColor = MaterialTheme.colorScheme.onPrimaryContainer
    // 画面上のラベルは表示しない。TalkBack 等のアクセビリティサービス向けの読み上げのみ。
    val progressLabel = stringResource(R.string.processing_crop)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = ScrimAlpha))
            .semantics {
                contentDescription = progressLabel
                liveRegion = LiveRegionMode.Polite
            }
            .pointerInput(Unit) {
                // Initial パスで全タッチを消費して吸収する。標準のジェスチャ検出器
                // （clickable／scrollable 等）は未消費の down を要求するため、
                // 下層コンテンツとのやり取りは遮断される。
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (rememberReduceMotion()) {
            ScissorsBlob(
                containerColor = containerColor,
                iconColor = iconColor,
                exponent = 4.0,
                containerScale = 1f,
                iconScale = 1f,
                rotation = 0f,
            )
        } else {
            MorphingScissors(containerColor = containerColor, iconColor = iconColor)
        }
    }
}

/** squircle（[containerColor] で塗り）と中央のはさみアイコンを描く共通 component。 */
@Composable
private fun ScissorsBlob(
    containerColor: Color,
    iconColor: Color,
    exponent: Double,
    containerScale: Float,
    iconScale: Float,
    rotation: Float,
) {
    Box(
        modifier = Modifier
            .size(BlobSize)
            .graphicsLayer {
                scaleX = containerScale
                scaleY = containerScale
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawPath(path = squirclePath(size, exponent), color = containerColor)
        }
        Icon(
            painter = painterResource(R.drawable.ic_scissors),
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier
                .size(IconSize)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                    rotationZ = rotation
                },
        )
    }
}

/**
 * モフィングする squircle（[containerColor] で塗り）と中央のはさみアイコン。
 *
 * - 初回 composition 時、全体が [PopScaleFrom] からスプリングでポップインする
 *   （Expressive spatial spec）
 * - squircle の指数を連続的に往復変化させ、楕円↔四角へ形状を滑らかに変化させる
 * - はさみアイコンはスケール（呼吸）と回転（バサバサ）を往復変化させる
 */
@Composable
private fun MorphingScissors(containerColor: Color, iconColor: Color) {
    // モーションスキーマは LaunchedEffect の suspend 文脈から参照するため
    // composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme
    val popScale = remember { Animatable(PopScaleFrom) }
    LaunchedEffect(Unit) { popScale.animateTo(1f, motionScheme.defaultSpatialSpec()) }

    val infinite = rememberInfiniteTransition(label = "savingOverlay")
    // 形状モフィング：squircle 指数を楕円↔スクエアへ往復変化させる
    val exponent by infinite.animateFloat(
        initialValue = MorphExponentMin,
        targetValue = MorphExponentMax,
        animationSpec = infiniteRepeatable(
            animation = tween(MorphDurationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "morph",
    )
    // はさみの呼吸：スケールの往復変化
    val breath by infinite.animateFloat(
        initialValue = 1f,
        targetValue = BreathScaleMax,
        animationSpec = infiniteRepeatable(
            animation = tween(BreathDurationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    // はさみのバサバサ：回転の往復変化
    val snip by infinite.animateFloat(
        initialValue = -SnipRotationDegrees,
        targetValue = SnipRotationDegrees,
        animationSpec = infiniteRepeatable(
            animation = tween(SnipDurationMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "snip",
    )

    ScissorsBlob(
        containerColor = containerColor,
        iconColor = iconColor,
        exponent = exponent.toDouble(),
        containerScale = popScale.value,
        iconScale = breath,
        rotation = snip,
    )
}