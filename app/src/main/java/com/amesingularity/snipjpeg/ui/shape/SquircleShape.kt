package com.amesingularity.snipjpeg.ui.shape

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * superellipse（|x/a|^n + |y/b|^n = 1）ベースの squircle 形状。
 * 角が連続曲率で滑らかに変化する、アプリアイコンのような形。
 *
 * @param exponent 2 以上の値。大きいほど四角に近い（2 = 楕円、4〜5 が一般的な squircle）
 */
class SquircleShape(
    private val exponent: Double = 4.0,
) : Shape {

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path()
        val steps = 96
        val cx = size.width / 2f
        val cy = size.height / 2f
        val rx = size.width / 2f
        val ry = size.height / 2f
        val p = 2.0 / exponent

        for (i in 0..steps) {
            val t = i.toDouble() / steps * 2.0 * Math.PI
            val x = cx + rx * (sign(cos(t)) * abs(cos(t)).pow(p)).toFloat()
            val y = cy + ry * (sign(sin(t)) * abs(sin(t)).pow(p)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}
