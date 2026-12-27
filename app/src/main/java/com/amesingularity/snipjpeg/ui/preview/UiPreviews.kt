package com.amesingularity.snipjpeg.ui.preview

import android.graphics.Rect
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.amesingularity.snipjpeg.ui.about.AboutScreen
import com.amesingularity.snipjpeg.ui.crop.CropEditorScreen
import com.amesingularity.snipjpeg.ui.crop.CropPreviewScreen
import com.amesingularity.snipjpeg.ui.crop.SourceImage
import com.amesingularity.snipjpeg.ui.screen.StartScreen
import com.amesingularity.snipjpeg.ui.theme.SnipJPEGTheme

/** Preview 用の架空の画像情報。画像そのものは表示せず、レイアウトを確認する。 */
private val PreviewSource = SourceImage(
    path = "preview.jpg",
    width = 64,
    height = 64,
    imcuW = 8,
    imcuH = 8,
    progressive = false,
    orientation = 1,
)

private val PreviewCrop = Rect(0, 0, 32, 32)

@Composable
private fun StartContent(darkTheme: Boolean) {
    SnipJPEGTheme(darkTheme = darkTheme, dynamicColor = false) {
        StartScreen(
            onPickImage = {},
            processing = false,
            errorMessage = null,
            onErrorShown = {},
            largeImageWarning = null,
            onConfirmLargeLoad = {},
            onCancelLargeLoad = {},
            onAbout = {},
        )
    }
}

@Composable
private fun EditorContent(darkTheme: Boolean) {
    SnipJPEGTheme(darkTheme = darkTheme, dynamicColor = false) {
        CropEditorScreen(
            source = PreviewSource,
            displayName = "preview.jpg",
            crop = PreviewCrop,
            keepMetadata = true,
            hasEdits = false,
            onKeepMetadataChange = {},
            onCropChanged = {},
            onBack = {},
            onPreview = {},
        )
    }
}

@Composable
private fun AboutContent(darkTheme: Boolean) {
    SnipJPEGTheme(darkTheme = darkTheme, dynamicColor = false) {
        AboutScreen(
            onBack = {},
            onOpenThirdPartyLicenses = {},
        )
    }
}

@Composable
private fun PreviewContent(darkTheme: Boolean) {
    SnipJPEGTheme(darkTheme = darkTheme, dynamicColor = false) {
        CropPreviewScreen(
            source = PreviewSource,
            displayName = "preview.jpg",
            crop = PreviewCrop,
            onBack = {},
            applying = false,
            onSave = {},
            onShare = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}

@Preview(name = "Start light", widthDp = 360, heightDp = 800)
@Composable
private fun StartLightPreview() {
    StartContent(darkTheme = false)
}

@Preview(name = "Start dark", widthDp = 360, heightDp = 800)
@Composable
private fun StartDarkPreview() {
    StartContent(darkTheme = true)
}

@Preview(name = "Start large font", widthDp = 320, heightDp = 800, fontScale = 1.3f)
@Composable
private fun StartLargeFontPreview() {
    StartContent(darkTheme = false)
}

@Preview(name = "Editor light", widthDp = 360, heightDp = 800)
@Composable
private fun EditorLightPreview() {
    EditorContent(darkTheme = false)
}

@Preview(name = "Editor dark", widthDp = 360, heightDp = 800)
@Composable
private fun EditorDarkPreview() {
    EditorContent(darkTheme = true)
}

@Preview(name = "Editor large font", widthDp = 320, heightDp = 800, fontScale = 1.3f)
@Composable
private fun EditorLargeFontPreview() {
    EditorContent(darkTheme = false)
}

@Preview(name = "About light", widthDp = 360, heightDp = 800)
@Composable
private fun AboutLightPreview() {
    AboutContent(darkTheme = false)
}

@Preview(name = "About dark", widthDp = 360, heightDp = 800)
@Composable
private fun AboutDarkPreview() {
    AboutContent(darkTheme = true)
}

@Preview(name = "About large font", widthDp = 320, heightDp = 800, fontScale = 1.3f)
@Composable
private fun AboutLargeFontPreview() {
    AboutContent(darkTheme = false)
}

@Preview(name = "Preview light", widthDp = 360, heightDp = 800)
@Composable
private fun PreviewLightPreview() {
    PreviewContent(darkTheme = false)
}

@Preview(name = "Preview dark", widthDp = 360, heightDp = 800)
@Composable
private fun PreviewDarkPreview() {
    PreviewContent(darkTheme = true)
}

@Preview(name = "Preview large font", widthDp = 320, heightDp = 800, fontScale = 1.3f)
@Composable
private fun PreviewLargeFontPreview() {
    PreviewContent(darkTheme = false)
}
