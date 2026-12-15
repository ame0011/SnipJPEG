package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect

/**
 * EXIF orientation（表示空間）⇔ ソースピクセル空間の切り抜き矩形 mapping。
 * toDisplay の各ケースは corner 点で検証済み。toSource はその厳密な逆変換。
 * orientation 2-4（mirror）と 5-8（rotation/transpose）を全て扱う。
 */
object OrientationMapper {

    /** ソースサイズに対する表示サイズ。orientation 5-8 では宽高が入れ替わる。 */
    fun displaySize(srcW: Int, srcH: Int, orientation: Int): Pair<Int, Int> =
        if (orientation in 5..8) srcH to srcW else srcW to srcH

    /** ソースピクセル矩形 → 表示空間矩形。 */
    fun toDisplay(r: Rect, orientation: Int, srcW: Int, srcH: Int): Rect {
        val w = srcW
        val h = srcH
        return when (orientation) {
            2 -> Rect(w - r.right, r.top, w - r.left, r.bottom)
            3 -> Rect(w - r.right, h - r.bottom, w - r.left, h - r.top)
            4 -> Rect(r.left, h - r.bottom, r.right, h - r.top)
            5 -> Rect(r.top, r.left, r.bottom, r.right)
            6 -> Rect(h - r.bottom, r.left, h - r.top, r.right)
            7 -> Rect(h - r.bottom, w - r.right, h - r.top, w - r.left)
            8 -> Rect(r.top, w - r.right, r.bottom, w - r.left)
            else -> Rect(r) // 1 / fallback
        }
    }

    /** 表示空間矩形 → ソースピクセル矩形。 */
    fun toSource(r: Rect, orientation: Int, srcW: Int, srcH: Int): Rect {
        val w = srcW
        val h = srcH
        return when (orientation) {
            2 -> Rect(w - r.right, r.top, w - r.left, r.bottom)
            3 -> Rect(w - r.right, h - r.bottom, w - r.left, h - r.top)
            4 -> Rect(r.left, h - r.bottom, r.right, h - r.top)
            5 -> Rect(r.top, r.left, r.bottom, r.right)
            6 -> Rect(r.top, h - r.right, r.right, h - r.left)
            7 -> Rect(w - r.right, h - r.bottom, w - r.left, h - r.top)
            8 -> Rect(w - r.right, r.top, w - r.left, r.bottom)
            else -> Rect(r)
        }
    }

    /** 表示空間の点 → ソースピクセルの点（float）。 */
    fun pointToSource(
        x: Float,
        y: Float,
        orientation: Int,
        srcW: Int,
        srcH: Int,
    ): Pair<Float, Float> {
        val w = srcW.toFloat()
        val h = srcH.toFloat()
        return when (orientation) {
            2 -> w - 1f - x to y
            3 -> w - 1f - x to h - 1f - y
            4 -> x to h - 1f - y
            5 -> y to x
            6 -> y to h - 1f - x
            7 -> w - 1f - y to h - 1f - x
            8 -> w - 1f - y to x
            else -> x to y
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
