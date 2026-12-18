package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect

/**
 * EXIF orientation（表示空間）⇔ ソースピクセル空間の切り抜き矩形 mapping。
 * toDisplay の各ケースは corner 点で検証済み。
 * orientation 2-4（mirror）と 5-8（rotation/transpose）を全て扱う。
 */
object OrientationMapper {

    /** ソースサイズに対する表示サイズ。orientation 5-8 では幅と高さが入れ替わる。 */
    fun displaySize(srcW: Int, srcH: Int, orientation: Int): Pair<Int, Int> =
        if (orientation in 5..8) srcH to srcW else srcW to srcH

    /** ソースピクセル矩形 → 表示空間矩形。 */
    fun toDisplay(r: Rect, orientation: Int, srcW: Int, srcH: Int): Rect {
        val c = toDisplayCoords(r.left, r.top, r.right, r.bottom, orientation, srcW, srcH)
        return Rect(c[0], c[1], c[2], c[3])
    }

    /** ソース矩形座標 (left, top, right, bottom) → 表示空間座標 [left, top, right, bottom]。 */
    internal fun toDisplayCoords(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        orientation: Int,
        srcW: Int,
        srcH: Int,
    ): IntArray {
        val w = srcW
        val h = srcH
        return when (orientation) {
            2 -> intArrayOf(w - right, top, w - left, bottom)
            3 -> intArrayOf(w - right, h - bottom, w - left, h - top)
            4 -> intArrayOf(left, h - bottom, right, h - top)
            5 -> intArrayOf(top, left, bottom, right)
            6 -> intArrayOf(h - bottom, left, h - top, right)
            7 -> intArrayOf(h - bottom, w - right, h - top, w - left)
            8 -> intArrayOf(top, w - right, bottom, w - left)
            else -> intArrayOf(left, top, right, bottom) // 1 / fallback
        }
    }

    /** 表示空間の drag 量 → ソースピクセル空間の drag 量。 */
    fun deltaToSource(
        dx: Float,
        dy: Float,
        orientation: Int,
    ): Pair<Float, Float> = when (orientation) {
        2 -> -dx to dy
        3 -> -dx to -dy
        4 -> dx to -dy
        5 -> dy to dx
        6 -> dy to -dx
        7 -> -dy to -dx
        8 -> -dy to dx
        else -> dx to dy
    }
}
