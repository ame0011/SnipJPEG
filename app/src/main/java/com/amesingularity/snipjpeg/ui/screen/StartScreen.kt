package com.amesingularity.snipjpeg.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.amesingularity.snipjpeg.R
import com.amesingularity.snipjpeg.ui.shape.SquircleShape
import com.amesingularity.snipjpeg.ui.theme.WarningAmber

/**
 * ルートラッパー：StartViewModel とナビゲーションイベントを接続する。
 * 画像の読み込みが成功すると StartRoute を離れ、エディタへ遷移する。
 */
@Composable
fun StartRoute(onImageReady: (String) -> Unit, onAbout: () -> Unit) {
    val vm: StartViewModel = viewModel()
    val errorMessage by vm.errorMessage.collectAsStateWithLifecycle()
    val largeImageWarning by vm.confirmLoad.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.imageReady.collect(onImageReady)
    }
    StartScreen(
        onPickImage = vm::onImagePicked,
        errorMessage = errorMessage,
        onErrorShown = vm::consumeError,
        largeImageWarning = largeImageWarning,
        onConfirmLargeLoad = vm::confirmLargeLoad,
        onCancelLargeLoad = vm::cancelLargeLoad,
        onAbout = onAbout,
    )
}

/**
 * 起動画面：見出し＋選択カード＋下部ボタン。選択するとエディタへ移行する。
 * 巨大画像（必要メモリが端末予算超過）は確認ダイアログを挟む。
 */
@Composable
fun StartScreen(
    onPickImage: (Uri) -> Unit,
    errorMessage: String?,
    onErrorShown: () -> Unit,
    largeImageWarning: LargeImageWarning?,
    onConfirmLargeLoad: () -> Unit,
    onCancelLargeLoad: () -> Unit,
    onAbout: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            snackbarHostState.showSnackbar(errorMessage)
            onErrorShown()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onPickImage(uri)
    }
    val openPicker = {
        pickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.title_crop),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onAbout) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = stringResource(R.string.title_about),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                SelectionCard(onClick = openPicker)
            }

            FilledTonalButton(
                onClick = openPicker,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add_photo),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = stringResource(R.string.select_image))
            }
        }
    }

    // 巨大画像：必要メモリ推定が端末予算超過時の確認ダイアログ（中止か強引に読み込むか）
    if (largeImageWarning != null) {
        AlertDialog(
            onDismissRequest = onCancelLargeLoad,
            title = { Text(stringResource(R.string.dialog_large_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.dialog_large_message,
                        largeImageWarning.width,
                        largeImageWarning.height,
                        largeImageWarning.estimatedMB,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmLargeLoad) {
                    Text(stringResource(R.string.dialog_load_anyway), color = WarningAmber)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelLargeLoad) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}

@Composable
private fun SelectionCard(onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(24.dp),
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = SquircleShape(),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_scissors),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.select_image_to_start),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
