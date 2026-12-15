package com.amesingularity.snipjpeg.ui.crop

import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.amesingularity.snipjpeg.R
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ルートラッパー：VM 読み込み・crop 矩形の所有（rememberSaveable）・保存／共有フロー。
 *
 * crop 矩形はここと [CropEditorScreen] 側が所有する。Rect は Parcelable のため
 * rememberSaveable でプロセス死・画面回転またぎに復元できる（VM は再起動されるが
 * ソースパスはナビゲーション引数として復元され、readInfo で再構築される）。
 */
@Composable
fun CropEditorRoute(sourcePath: String, onBack: () -> Unit) {
    val vm: CropEditorViewModel = viewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var applying by remember { mutableStateOf(false) }

    LaunchedEffect(sourcePath) { vm.load(sourcePath) }

    val state by vm.uiState.collectAsStateWithLifecycle()
    val source = (state as? CropEditorViewModel.UiState.Ready)?.source

    var crop by rememberSaveable { mutableStateOf<Rect?>(null) }
    LaunchedEffect(source) {
        val s = source ?: return@LaunchedEffect
        if (crop == null) crop = Rect(0, 0, s.width, s.height)
    }

    // 読み込み失敗（キャッシュファイル消滅など）：通知して開始画面へ戻る。
    LaunchedEffect(state) {
        val err = (state as? CropEditorViewModel.UiState.Error)?.message ?: return@LaunchedEffect
        Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        onBack()
    }

    val s = source
    val c = crop
    if (s != null && c != null) {
        CropEditorScreen(
            source = s,
            crop = c,
            onCropChanged = { crop = snapAndClamp(s, it) },
            onReset = { crop = Rect(0, 0, s.width, s.height) },
            onBack = onBack,
            applying = applying,
            onApply = {
                if (!applying) {
                    applying = true
                    scope.launch {
                        val uri = vm.applyCrop(s, c)
                        applying = false
                        if (uri != null) {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, null))
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.saved_to_gallery),
                            )
                        } else {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.crop_failed),
                            )
                        }
                    }
                }
            },
            snackbarHostState = snackbarHostState,
        )
    } else {
        // 読み込み中：背景色のプレースホルダ
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
    }
}

/**
 * クロップエディタ：画像表示＋MCUスナップする切り抜き枠（移動＋4隅リサイズ）＋適用。
 * crop 矩形の所有は呼び出し側（[CropEditorRoute]）が担う。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropEditorScreen(
    source: SourceImage,
    crop: Rect,
    onCropChanged: (Rect) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    applying: Boolean,
    onApply: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val density = LocalDensity.current

    val (dispW, dispH) =
        OrientationMapper.displaySize(source.width, source.height, source.orientation)

    // 画面端の戻るジェスチャー誤爆対策: 画像表示領域をシステムジェスチャー排除領域として宣言する。
    // View.setSystemGestureExclusionRects は API 29+ のため、それ未満は従来動作のまま。
    val view = LocalView.current
    var imageBounds by remember { mutableStateOf<Rect?>(null) }
    // ハンドルは画像 Box の境界をまたいで描かれるため、排除領域は Box から
    // ハンドルのヒット半径（28dp）外側へ拡張する。
    val marginPx = with(density) { 28.dp.toPx() }
    DisposableEffect(view, imageBounds) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val b = imageBounds
            view.setSystemGestureExclusionRects(
                if (b != null) {
                    listOf(
                        Rect(
                            (b.left - marginPx).toInt().coerceAtLeast(0),
                            (b.top - marginPx).toInt().coerceAtLeast(0),
                            (b.right + marginPx).toInt().coerceAtMost(view.width),
                            (b.bottom + marginPx).toInt().coerceAtMost(view.height),
                        ),
                    )
                } else {
                    emptyList()
                },
            )
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.setSystemGestureExclusionRects(emptyList())
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.title_crop)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val areaW = constraints.maxWidth.toFloat()
                val areaH = constraints.maxHeight.toFloat()
                val scale = min(areaW / dispW, areaH / dispH) // px per display unit
                val imgWdp = with(density) { (dispW * scale).toDp() }
                val imgHdp = with(density) { (dispH * scale).toDp() }

                val dispCrop = OrientationMapper.toDisplay(
                    crop, source.orientation, source.width, source.height,
                )
                // DrawScope（非 composable）から参照する色はここで解決する
                val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)
                val borderColor = MaterialTheme.colorScheme.primary
                val handleColor = MaterialTheme.colorScheme.onPrimary

                Box(
                    modifier = Modifier
                        .size(width = imgWdp, height = imgHdp)
                        .align(Alignment.Center)
                        .onGloballyPositioned { coords ->
                            // 排除領域は view 座標系で渡す（edge-to-edge のため window と同座標）
                            val p = coords.positionInWindow()
                            val r = Rect(
                                p.x.toInt(),
                                p.y.toInt(),
                                (p.x + coords.size.width).toInt(),
                                (p.y + coords.size.height).toInt(),
                            )
                            if (imageBounds != r) imageBounds = r
                        },
                ) {
                    AsyncImage(
                        model = File(source.path),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // 切り抜き枠のオーバーレイ
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val l = dispCrop.left * scale
                        val t = dispCrop.top * scale
                        val r = dispCrop.right * scale
                        val b = dispCrop.bottom * scale
                        val w = size.width
                        val h = size.height
                        // 外側を暗く
                        drawRect(color = scrimColor, topLeft = Offset(0f, 0f), size = Size(w, t))
                        drawRect(color = scrimColor, topLeft = Offset(0f, b), size = Size(w, h - b))
                        drawRect(color = scrimColor, topLeft = Offset(0f, t), size = Size(l, b - t))
                        drawRect(color = scrimColor, topLeft = Offset(r, t), size = Size(w - r, b - t))
                        // 枠線
                        drawRect(
                            color = borderColor,
                            topLeft = Offset(l, t),
                            size = Size(r - l, b - t),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                        // 4隅ハンドル
                        val handleR = 6.dp.toPx()
                        for (pt in listOf(
                            Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b),
                        )) {
                            drawCircle(handleColor, handleR, pt)
                        }
                    }

                    // ジェスチャ
                    CropGestureLayer(
                        dispCrop = dispCrop,
                        scale = scale,
                        source = source,
                        currentCrop = crop,
                        onCropChanged = onCropChanged,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${crop.width()} × ${crop.height()}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReset) {
                    Text(stringResource(R.string.reset))
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onApply,
                    enabled = !applying,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Crop,
                        contentDescription = stringResource(R.string.apply_crop),
                    )
                }
            }
        }
    }
}

/** 本体ドラッグ（移動）＋4隅ハンドル（リサイズ）。source 空間で MCU スナップは呼び出し側で行う。 */
@Composable
private fun CropGestureLayer(
    dispCrop: Rect,
    scale: Float,
    source: SourceImage,
    currentCrop: Rect,
    onCropChanged: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dispCropState by rememberUpdatedState(dispCrop)
    val scaleState by rememberUpdatedState(scale)
    val cropState by rememberUpdatedState(currentCrop)
    val sourceState by rememberUpdatedState(source)
    val onCropChangedState by rememberUpdatedState(onCropChanged)
    val handleRadiusPx = with(LocalDensity.current) { 28.dp.toPx() }

    Box(
        modifier = modifier.pointerInput(Unit) {
            // ドラッグ開始時の crop と累積オフセットを基準にする:
            // 1フレーム内に複数イベントが届いても差分を失わず、丸めも合計に1回だけ。
            var mode = 0 // 0=本体, 1=TL, 2=TR, 3=BR, 4=BL
            var startCrop = Rect()
            var accX = 0f
            var accY = 0f
            detectDragGestures(
                onDragStart = { pos ->
                    val dc = dispCropState
                    val s = scaleState
                    val cl = dc.left * s
                    val ct = dc.top * s
                    val cr = dc.right * s
                    val cb = dc.bottom * s
                    mode = when {
                        hypot(pos.x - cl, pos.y - ct) < handleRadiusPx -> 1
                        hypot(pos.x - cr, pos.y - ct) < handleRadiusPx -> 2
                        hypot(pos.x - cr, pos.y - cb) < handleRadiusPx -> 3
                        hypot(pos.x - cl, pos.y - cb) < handleRadiusPx -> 4
                        else -> 0
                    }
                    startCrop = cropState
                    accX = 0f
                    accY = 0f
                },
                onDrag = { change, amount ->
                    change.consume()
                    accX += amount.x
                    accY += amount.y
                    // 画面px → ソースpx（scale はソース1pxあたりの画面px）
                    val s = scaleState
                    val (sdx, sdy) = OrientationMapper.deltaToSource(
                        accX / s, accY / s, sourceState.orientation,
                    )
                    val si = sdx.roundToInt()
                    val sj = sdy.roundToInt()
                    val c = startCrop
                    val next = when (mode) {
                        1 -> Rect(c.left + si, c.top + sj, c.right, c.bottom)
                        2 -> Rect(c.left, c.top + sj, c.right + si, c.bottom)
                        3 -> Rect(c.left, c.top, c.right + si, c.bottom + sj)
                        4 -> Rect(c.left + si, c.top, c.right, c.bottom + sj)
                        else -> Rect(
                            c.left + si, c.top + sj, c.right + si, c.bottom + sj,
                        )
                    }
                    onCropChangedState(next)
                },
            )
        },
    )
}