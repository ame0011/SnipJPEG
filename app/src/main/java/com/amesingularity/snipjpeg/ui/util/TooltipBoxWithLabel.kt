package com.amesingularity.snipjpeg.ui.util

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics

/**
 * アイコンのみのボタンなどに対して、長押し・ホバー・キーボードフォーカスで
 * 文言を表示するツールチップを追加する。[below] が true のときは、アンカーの下に表示する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipBoxWithLabel(
    label: String,
    below: Boolean = false,
    content: @Composable () -> Unit,
) {
    val anchorPosition = if (below) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            anchorPosition,
        ),
        tooltip = {
            PlainTooltip(
                modifier = Modifier.semantics {
                    // TalkBackでツールチップの文言が読み上げられるようにする。
                    liveRegion = LiveRegionMode.Assertive
                    paneTitle = label
                },
            ) {
                Text(text = label)
            }
        },
        state = rememberTooltipState(),
        enableUserInput = true,
    ) {
        content()
    }
}
