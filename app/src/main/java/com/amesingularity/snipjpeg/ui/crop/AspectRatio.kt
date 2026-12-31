package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * アスペクト比拘束：ソースピクセル空間でのターゲット比率（幅:高さ）。
 *
 * crop 矩形はソースピクセル空間にあり、拘束も同じ空間で表現する。「オリジナル」は
 * ソース画像の幅:高さそのまま（表示向きの 5–8 では表示の縦横が入れ替わるが、
 * ソース矩形の幅:高さが表示画像の比率と一致する）。「カスタム」は表示空間の
 * 縦横入力から決定する（[customAspectConstraint] 参照）。
 */
internal data class AspectConstraint(val width: Int, val height: Int)

/**
 * 設定パネルの選択状態からアスペクト比拘束を決定する。「自由」は null。
 * 「カスタム」は縦横がともに 1 以上の整数でない（入力中／不正値）ときも null。
 *
 * @param aspectIndex 0=自由, 1=オリジナル, 2=カスタム（設定パネルのボタンと共通）。
 */
internal fun aspectConstraint(
    source: SourceImage,
    aspectIndex: Int,
    customVertical: String,
    customHorizontal: String,
): AspectConstraint? = when (aspectIndex) {
    1 -> AspectConstraint(source.width, source.height)
    2 -> customAspectConstraint(source.orientation, customVertical, customHorizontal)
    else -> null
}

/**
 * カスタム比率の拘束。縦横は表示空間での比率成分（縦＝高さ成分、横＝幅成分。
 * 例：縦3・横4 → 表示 4:3）。ソース空間の幅:高さが表示と逆になる表示向きの
 * 5–8 では成分を入れ替える。
 *
 * @return 縦横がともに 1 以上の整数でない場合は null。
 */
internal fun customAspectConstraint(
    orientation: Int,
    customVertical: String,
    customHorizontal: String,
): AspectConstraint? {
    val v = customVertical.toIntOrNull()?.takeIf { it >= 1 } ?: return null
    val h = customHorizontal.toIntOrNull()?.takeIf { it >= 1 } ?: return null
    return if (orientation in 5..8) AspectConstraint(v, h) else AspectConstraint(h, v)
}

/**
 * 切り抜き矩形を拘束比率へ調整する（純粋計算部）。
 *
 * 入力矩形の中心を保ったまま、画像内に収まる拘束比率の最大矩形へ拡縮し、
 * 画像内へクランプする（端でクランプされる場合は中心がずれる）。幅・高さは
 * それぞれ丸め（誤差 &lt;1px）し、iMCU 整列は [snapAndClampCoords] に委ねる
 * ため、確定後の比率は最大約 1 iMCU ずれることがある（画面の注記で説明）。
 *
 * @return [left, top, right, bottom]
 */
internal fun refitAspectCoords(
    src: SourceImage,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    constraint: AspectConstraint,
): IntArray {
    val rho = constraint.width.toFloat() / constraint.height
    // 画像内に収まるこの比率の最大幅（高さは比率から従属）
    val wF = min(src.width.toFloat(), rho * src.height)
    val hF = wF / rho
    val w = wF.roundToInt().coerceIn(1, src.width)
    val h = hF.roundToInt().coerceIn(1, src.height)
    // 入力矩形の中心を保つ（新しい矩形が画像内に収まるようクランプ）
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f
    val l = (cx - w / 2f).roundToInt().coerceIn(0, src.width - w)
    val t = (cy - h / 2f).roundToInt().coerceIn(0, src.height - h)
    return intArrayOf(l, t, l + w, t + h)
}

/** [refitAspectCoords] の Rect ラッパー。 */
internal fun refitAspect(src: SourceImage, crop: Rect, constraint: AspectConstraint): Rect {
    val c = refitAspectCoords(src, crop.left, crop.top, crop.right, crop.bottom, constraint)
    return Rect(c[0], c[1], c[2], c[3])
}

/**
 * 拘束付き並進（純粋計算部）。
 *
 * 矩形のサイズを保ったまま位置を画像内へクランプする（端に沿ってスライドする）。
 * [snapAndClampCoords] の端クランプは矩形を縮めるため、拘束モードでは先に適用して
 * 端接触時の比率の歪みを防ぐ。
 *
 * @return [left, top, right, bottom]
 */
internal fun constrainMoveCoords(
    src: SourceImage,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): IntArray {
    val w = right - left
    val h = bottom - top
    val l = left.coerceIn(0, max(0, src.width - w))
    val t = top.coerceIn(0, max(0, src.height - h))
    return intArrayOf(l, t, l + w, t + h)
}

/** [constrainMoveCoords] の Rect ラッパー。 */
internal fun constrainMove(src: SourceImage, r: Rect): Rect {
    val c = constrainMoveCoords(src, r.left, r.top, r.right, r.bottom)
    return Rect(c[0], c[1], c[2], c[3])
}

/**
 * 拘束付き隅リサイズ（純粋計算部）。
 *
 * ドラッグ中 corner の対角 corner（アンカー：この corner が動かない 2 辺の交点）を
 * 固定し、ポインタの到達（アンカーからドラッグ中 corner への絶対距離）を拘束比率へ
 * スケールしてサイズを決定する。スケール k は「幅到達/拘束幅」「高さ到達/拘束高さ」
 * の大きい方取りで、優勢軸がポインタを追従し他軸が比率に従う（エンベロープ挙動）。
 * 画像内に収まらない場合はアンカーから比率を保った最大矩形へ縮小する。
 * 結果は常に画像内へクランプする（ドラッグがアンカーを越えてアンカー端が
 * 画像端にある入力は、アンカー優先の配置では範囲外へはみ出すため、
 * その場合は境界を優先する）。
 *
 * 丸めは最後に 1 回（誤差 &lt;1px）行い、iMCU 整列は [snapAndClampCoords] に委ねる。
 *
 * @param corner ドラッグ中のソース corner: 1=TL, 2=TR, 3=BR, 4=BL
 *     （[OrientationMapper.sourceCornerFor] の結果）。
 * @param rawLeft..rawBottom 拘束前の矩形（アンカー側の 2 辺はジェスチャ開始時と同一）。
 * @return [left, top, right, bottom]
 */
internal fun constrainResizeCoords(
    src: SourceImage,
    rawLeft: Int,
    rawTop: Int,
    rawRight: Int,
    rawBottom: Int,
    corner: Int,
    constraint: AspectConstraint,
): IntArray {
    // ドラッグ中 corner (D) とアンカー (A)：ドラッグ中 corner の対角
    val dx: Int
    val dy: Int
    val ax: Int
    val ay: Int
    when (corner) {
        1 -> { dx = rawLeft; dy = rawTop; ax = rawRight; ay = rawBottom } // TL / アンカー BR
        2 -> { dx = rawRight; dy = rawTop; ax = rawLeft; ay = rawBottom } // TR / アンカー BL
        3 -> { dx = rawRight; dy = rawBottom; ax = rawLeft; ay = rawTop } // BR / アンカー TL
        else -> { dx = rawLeft; dy = rawBottom; ax = rawRight; ay = rawTop } // BL / アンカー TR
    }
    val reachW = abs(dx - ax)
    val reachH = abs(dy - ay)
    // スケール：幅駆動／高さ駆動の大きい方（優勢軸がポインタを追従する）
    val cw = constraint.width.toFloat()
    val ch = constraint.height.toFloat()
    val k = max(reachW / cw, reachH / ch)
    var w = (k * cw).roundToInt()
    var h = (k * ch).roundToInt()
    // 画像内に収まらない場合、アンカーから比率を保った最大矩形へ縮小する
    val maxW = if (dx >= ax) src.width - ax else ax
    val maxH = if (dy >= ay) src.height - ay else ay
    if (w > maxW || h > maxH) {
        val kFit = min(maxW / cw, maxH / ch)
        w = (kFit * cw).roundToInt()
        h = (kFit * ch).roundToInt()
    }
    w = w.coerceAtLeast(1)
    h = h.coerceAtLeast(1)
    // アンカーからドラッグ中 corner 側へ張り、画像内へクランプする。
    // ドラッグがアンカーを越えてアンカー端が画像端にある入力は、アンカー優先の
    // 配置では範囲外へはみ出すため（例: left = -1）、その場合は境界を優先する。
    val left = (if (dx >= ax) ax else ax - w).coerceIn(0, src.width - w)
    val top = (if (dy >= ay) ay else ay - h).coerceIn(0, src.height - h)
    return intArrayOf(left, top, left + w, top + h)
}

/** [constrainResizeCoords] の Rect ラッパー。 */
internal fun constrainResize(
    src: SourceImage,
    raw: Rect,
    corner: Int,
    constraint: AspectConstraint,
): Rect {
    val c = constrainResizeCoords(
        src, raw.left, raw.top, raw.right, raw.bottom, corner, constraint,
    )
    return Rect(c[0], c[1], c[2], c[3])
}