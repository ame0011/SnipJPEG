package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 切り抜き枠のピンチ拡大縮小：基準矩形を中心に [factor] 倍一様拡縮し、([dx], [dy]) だけ並進して
 * 画像内へクランプする（純粋計算部）。
 *
 * 自由モード（constraint == null）では基準矩形の各辺を同一ファクタで拡縮するため縦横比は
 * 自動的に保持される。拘束モードでは幅を基準に拘束比率から高さを従属させる（[constrainResizeCoords]
 * と同じ流儀）うえ、画像内に収まる拘束比率の最大矩形の大きさまで幅をクランプする
 * （最大サイズでのピンチアウトでも比率が崩れない）。
 *
 * サイズは画像寸法を超えない（上限）かつ 1px 以上（下限。最低 1 iMCU の保証は
 * [snapAndClampCoords] に委ねる）。並進は中心をなるべく保ちつつ矩形を画像内へ収める。
 * 丸めは最後に 1 回（誤差 &lt;1px）行う。
 *
 * @param factor 拡縮率（0 以下・NaN は下限の 1px 扱い）
 * @param dx 並進量 x（ソース px）
 * @param dy 並進量 y（ソース px）
 * @param constraint アスペクト比拘束（null は自由）
 * @return [left, top, right, bottom]
 */
internal fun pinchScaleCoords(
    src: SourceImage,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    factor: Float,
    dx: Float,
    dy: Float,
    constraint: AspectConstraint?,
): IntArray {
    val rho = constraint?.let { it.width.toFloat() / it.height }
    // サイズ：自由は各辺を一様拡縮。拘束時は幅を拘束比率の最大サイズまでクランプし、
    // 高さは拘束比率から従属させる（比率の崩れを防ぐ）
    var w = (right - left) * factor
    if (rho != null) {
        val wMax = min(src.width.toFloat(), rho * src.height)
        if (w > wMax) w = wMax
    }
    val h = if (rho != null) w / rho else (bottom - top) * factor
    val wi = w.roundToInt().coerceIn(1, src.width)
    val hi = h.roundToInt().coerceIn(1, src.height)
    // 中心（並進込み）。矩形が画像内に収まるよう中心をなるべく保ちつつクランプする
    val cx = (left + right) / 2f + dx
    val cy = (top + bottom) / 2f + dy
    val l = (cx - wi / 2f).roundToInt().coerceIn(0, src.width - wi)
    val t = (cy - hi / 2f).roundToInt().coerceIn(0, src.height - hi)
    return intArrayOf(l, t, l + wi, t + hi)
}

/** [pinchScaleCoords] の Rect ラッパー。 */
internal fun pinchScale(
    src: SourceImage,
    crop: Rect,
    factor: Float,
    dx: Float,
    dy: Float,
    constraint: AspectConstraint?,
): Rect {
    val c = pinchScaleCoords(
        src, crop.left, crop.top, crop.right, crop.bottom, factor, dx, dy, constraint,
    )
    return Rect(c[0], c[1], c[2], c[3])
}