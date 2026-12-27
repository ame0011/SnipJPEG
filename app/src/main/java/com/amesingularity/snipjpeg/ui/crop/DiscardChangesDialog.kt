package com.amesingularity.snipjpeg.ui.crop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.amesingularity.snipjpeg.R
import com.amesingularity.snipjpeg.ui.dialog.PredictiveBackDialog

/**
 * 切り抜き画面で編集中有に戻ろうとしたとき出す破棄確認ダイアログ。
 * 「破棄」で確定して遷移元へ戻り、「編集を続ける」でダイアログを閉じる。
 *
 * 表示と predictive back の挙動は共通の [PredictiveBackDialog] が担う。
 */
@Composable
internal fun DiscardChangesDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    PredictiveBackDialog(
        onDismiss = onDismiss,
        title = { Text(text = stringResource(R.string.dialog_discard_title)) },
        text = { Text(text = stringResource(R.string.dialog_discard_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.dialog_discard_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.dialog_discard_cancel))
            }
        },
    )
}
