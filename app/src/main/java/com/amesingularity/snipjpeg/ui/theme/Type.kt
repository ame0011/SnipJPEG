package com.amesingularity.snipjpeg.ui.theme

import androidx.compose.material3.Typography

// M3 baseline タイプスケール
private val BaselineTypography = Typography()

// Expressive (M3E) タイポグラフィ：見出し系ロールにライブラリ同梱の *Emphasized トークンを使う。
// emphasized は Display/Headline のウェイトを baseline から一段上げる（Regular → Medium）のみで、
// サイズ・行高・トラッキングは不変（公式 M3 タイプスケール：baseline 15 + emphasized 15）。
// Body/Title/Label は baseline のまま（見出しのみの適用）。
val Typography = Typography(
    displayLarge = BaselineTypography.displayLargeEmphasized,
    displayMedium = BaselineTypography.displayMediumEmphasized,
    displaySmall = BaselineTypography.displaySmallEmphasized,
    headlineLarge = BaselineTypography.headlineLargeEmphasized,
    headlineMedium = BaselineTypography.headlineMediumEmphasized,
    headlineSmall = BaselineTypography.headlineSmallEmphasized,
)