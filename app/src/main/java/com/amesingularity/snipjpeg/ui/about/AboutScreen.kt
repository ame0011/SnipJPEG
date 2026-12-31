package com.amesingularity.snipjpeg.ui.about

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amesingularity.snipjpeg.BuildConfig
import com.amesingularity.snipjpeg.R
import com.amesingularity.snipjpeg.ui.util.TooltipBoxWithLabel
import com.amesingularity.snipjpeg.ui.util.autoMirrored

/** GitHub のリポジトリ / Issue 一覧 URL。 */
private const val REPOSITORY_URL = "https://github.com/ame0011/SnipJPEG"
private const val ISSUES_URL = "https://github.com/ame0011/SnipJPEG/issues"
private const val LICENSE_URL = "https://github.com/ame0011/SnipJPEG/blob/main/LICENSE"
private const val RELEASE_URL = "https://github.com/ame0011/SnipJPEG/releases/tag/v0.1.0"

/**
 * About 画面：アプリのアイコン・名称・バージョンと、リソースへのリンク一覧。
 * サードパーティライセンスは専用画面（[LicensesScreen]）で表示する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenThirdPartyLicenses: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = stringResource(R.string.title_about)) },
                navigationIcon = {
                    TooltipBoxWithLabel(label = stringResource(R.string.back), below = true) {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            AppIconBadge()
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            VersionChip()
            Spacer(Modifier.height(28.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.about_resources),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.clip(MaterialTheme.shapes.large)) {
                        ResourceRow(
                            iconRes = R.drawable.ic_github,
                            title = stringResource(R.string.about_repository),
                            value = stringResource(R.string.about_repository_value),
                            onClick = { uriHandler.openUri(REPOSITORY_URL) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.background)
                        ResourceRow(
                            iconRes = R.drawable.ic_bug,
                            title = stringResource(R.string.about_bug_report),
                            value = stringResource(R.string.about_bug_report_value),
                            onClick = { uriHandler.openUri(ISSUES_URL) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.background)
                        ResourceRow(
                            iconRes = R.drawable.ic_description,
                            title = stringResource(R.string.about_license),
                            value = stringResource(R.string.about_license_value),
                            onClick = { uriHandler.openUri(LICENSE_URL) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.background)
                        ResourceRow(
                            iconRes = R.drawable.ic_balance,
                            title = stringResource(R.string.about_third_party_licenses),
                            value = null,
                            onClick = onOpenThirdPartyLicenses,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.about_born_in),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { uriHandler.openUri(RELEASE_URL) },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** アプリアイコンのバッジ（ランチャーと同じ背景色＋白いハサミを再現）。 */
@Composable
private fun AppIconBadge() {
    Box(
        modifier = Modifier
            .size(88.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(colorResource(R.color.ic_launcher_background)),
        contentAlignment = Alignment.Center,
    ) {
        // ic_launcher_foreground はセーフゾーン込みの 108dp 几何のため、
        // 同じ形状の ic_scissors をタイルの約 2/3 強のサイズで描く。
        Icon(
            painter = painterResource(R.drawable.ic_scissors),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(80.dp),
        )
    }
}

/** バージョン情報チップ（primaryContainer を背景色へ混ぜて薄くしたピル）。 */
@Composable
private fun VersionChip() {
    Surface(
        color = lerp(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.background,
            fraction = 0.6f,
        ),
        shape = RoundedCornerShape(percent = 50),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_info),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.version_format, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/**
 * リソースカード内の 1 行。[onClick] が null のときは表示のみ
 * （クリック不可・Chevron なし）になる。
 */
@Composable
private fun ResourceRow(
    @DrawableRes iconRes: Int,
    title: String,
    value: String?,
    onClick: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (value != null) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        if (onClick != null) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .autoMirrored(),
            )
        }
    }
}