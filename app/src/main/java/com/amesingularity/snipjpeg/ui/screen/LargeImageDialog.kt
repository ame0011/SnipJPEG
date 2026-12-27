package com.amesingularity.snipjpeg.ui.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.amesingularity.snipjpeg.R
import com.amesingularity.snipjpeg.ui.dialog.PredictiveBackDialog

/**
 * 大きい画像の確認ダイアログ。
 *
 * 表示（scale + fade での出現）と predictive back の挙動（ジェスチャー追従、
 * 完了時 dismiss）は共通の [PredictiveBackDialog] が担う。
 */
@Composable
fun LargeImageDialog(
    warning: LargeImageWarning,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    PredictiveBackDialog(
        onDismiss = onDismiss,
        title = { Text(text = stringResource(R.string.dialog_large_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.dialog_large_message,
                    warning.width,
                    warning.height,
                    warning.estimatedMB,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.dialog_load_anyway),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.dialog_cancel))
            }
        },
    )
}
