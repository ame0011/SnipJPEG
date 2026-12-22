package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect

/**
 * EXIF orientation（表示空間）⇔ ソースピクセル空間の切り抜き矩形 mapping。
 * toDisplay の各ケースは corner 点で検証済み。
 * orientation 2-4（mirror）と 5-8（rotation/transpose）を全て扱う。
 */
object OrientationMapper {

    /**
     * 表示空間の corner がソースピクセル空間のどの corner に対応するかの表。
     * 行は orientation 1..8、列は mode 1..4（表示 corner: 1=TL, 2=TR, 3=BR, 4=BL）。
     * 値はソース corner（1=TL, 2=TR, 3=BR, 4=BL）。
     * 各 orientation で [toDisplayCoords] の corner 写像と整合すること（微細矩形で照合）。
     */
    private val SOURCE_CORNERS = arrayOf(
        intArrayOf(1, 2, 3, 4), // 1
        intArrayOf(2, 1, 4, 3), // 2
        intArrayOf(3, 4, 1, 2), // 3
        intArrayOf(4, 3, 2, 1), // 4
        intArrayOf(1, 4, 3, 2), // 5
        intArrayOf(4, 1, 2, 3), // 6
        intArrayOf(3, 2, 1, 4), // 7
        intArrayOf(2, 3, 4, 1), // 8
    )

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

    /**
     * 表示空間の corner がソースピクセル空間のどの corner に対応するかを返す。
     * 隅ハンドルのリサイズでは、ドラッグ中の表示 corner に対応するソース corner の
     * 2 辺（その corner に接する辺）を動かすために使う。
     *
     * @param mode 表示 corner: 1=TL, 2=TR, 3=BR, 4=BL。
     * @return ソース corner: 1=TL, 2=TR, 3=BR, 4=BL。orientation が 1..8 以外は
     *     [toDisplayCoords] と同じく恒等写像。
     */
    fun sourceCornerFor(orientation: Int, mode: Int): Int =
        if (orientation in 1..8) SOURCE_CORNERS[orientation - 1][mode - 1] else mode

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
