package com.amesingularity.snipjpeg.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * レイアウトが RTL のとき水平方向にミラーりする Modifier。
 *
 * painterResource はベクタードローアブルの android:autoMirrored 属性を
 * 尊重しないため、ミラーリングが必要なアイコン（元に戻す／やり直し等）では
 * 手動で適用する。旧 material-icons ライブラリの Icons.AutoMirrored.* と
 * 同等の挙動。
 */
@Composable
fun Modifier.autoMirrored(): Modifier =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) scale(scaleX = -1f, scaleY = 1f) else this
