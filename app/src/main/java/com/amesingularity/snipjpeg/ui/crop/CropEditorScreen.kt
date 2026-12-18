package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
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
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 切り抜き画面とプレビュー画面で共有するソース読み込みロジック：ローディングプレースホルダと
 * エラー通知を担う。[CropEditorViewModel] が Ready になると [content] を表示する。
 * 読み込み失敗（キャッシュファイル消滅など）は通知して [onBack] で遷移元へ戻る。
 */
@Composable
internal fun SourceImageContent(
    sourcePath: String,
    onBack: () -> Unit,
    content: @Composable (SourceImage) -> Unit,
) {
    val vm: CropEditorViewModel = viewModel()
    val context = LocalContext.current

    LaunchedEffect(sourcePath) { vm.load(sourcePath) }
    val state by vm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state) {
        val err = (state as? CropEditorViewModel.UiState.Error)?.message ?: return@LaunchedEffect
        Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        onBack()
    }

    val source = (state as? CropEditorViewModel.UiState.Ready)?.source
    if (source != null) {
        content(source)
    } else {
        LoadingPlaceholder()
    }
}

/** 読み込み中プレースホルダ：背景色の全面にスピナー。 */
@Composable
internal fun LoadingPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

/**
 * ルートラッパー：crop 矩形の所有（rememberSaveable）と、切り抜きボタン押下時の
 * 矩形のナビゲーション引数渡しが担当する。保存／共有はプレビュー画面側で行う。
 *
 * Rect は Parcelable のため crop 矩形は rememberSaveable でプロセス死・画面回転
 * またぎに復元できる（VM は再起動されるがソースパスはナビゲーション引数として
 * 復元され、readInfo で再構築される）。
 */
@Composable
fun CropEditorRoute(
    sourcePath: String,
    onBack: () -> Unit,
    onPreview: (Rect) -> Unit,
) {
    var crop by rememberSaveable { mutableStateOf<Rect?>(null) }

    SourceImageContent(sourcePath = sourcePath, onBack = onBack) { source ->
        // 初回読み込み時はスナップ済みの全範囲矩形を既定の切り抜き矩形にする。
        LaunchedEffect(source) {
            if (crop == null) {
                crop = snapAndClamp(source, Rect(0, 0, source.width, source.height))
            }
        }
        val c = crop
        if (c != null) {
            CropEditorScreen(
                source = source,
                crop = c,
                onCropChanged = { crop = snapAndClamp(source, it) },
                onBack = onBack,
                onPreview = { onPreview(c) },
            )
        } else {
            LoadingPlaceholder()
        }
    }
}

/**
 * クロップエディタ：画像表示＋MCUスナップする切り抜き枠（移動＋4隅リサイズ）。
 * 枠をドラッグして調整（ドラッグ1ジェスチャ＝元に戻す／やり直しの1ステップ）し、
 * 右端の切り抜きボタンでプレビュー画面へ遷移する。crop 矩形の所有は呼び出し側
 * （[CropEditorRoute]）が担い、元に戻す／やり直しのスタックはここで所有する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropEditorScreen(
    source: SourceImage,
    crop: Rect,
    onCropChanged: (Rect) -> Unit,
    onBack: () -> Unit,
    onPreview: () -> Unit,
) {
    val density = LocalDensity.current

    // 元に戻す／やり直しの履歴。Rect は Parcelable なので listSaver で復元可能。
    val rectListSaver = listSaver<List<Rect>, Rect>(
        save = { it },
        restore = { it },
    )
    var undoStack by rememberSaveable(stateSaver = rectListSaver) { mutableStateOf(listOf<Rect>()) }
    var redoStack by rememberSaveable(stateSaver = rectListSaver) { mutableStateOf(listOf<Rect>()) }

    fun undo() {
        val prev = undoStack.lastOrNull() ?: return
        undoStack = undoStack.dropLast(1)
        redoStack = (redoStack + crop).takeLast(MAX_HISTORY)
        onCropChanged(prev)
    }

    fun redo() {
        val next = redoStack.lastOrNull() ?: return
        redoStack = redoStack.dropLast(1)
        undoStack = (undoStack + crop).takeLast(MAX_HISTORY)
        onCropChanged(next)
    }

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

                val dispCrop = OrientationMapper.toDisplay(
                    crop, source.orientation, source.width, source.height,
                )
                // 排除領域は view 座標系で渡す（edge-to-edge のため window と同座標）
                val trackImageBounds = Modifier.onGloballyPositioned { coords ->
                    val p = coords.positionInWindow()
                    val r = Rect(
                        p.x.toInt(),
                        p.y.toInt(),
                        (p.x + coords.size.width).toInt(),
                        (p.y + coords.size.height).toInt(),
                    )
                    if (imageBounds != r) imageBounds = r
                }

                // フル画像＋切り抜き枠オーバーレイ＋ドラッグジェスチャ。
                val scale = min(areaW / dispW, areaH / dispH) // px per display unit
                val imgWdp = with(density) { (dispW * scale).toDp() }
                val imgHdp = with(density) { (dispH * scale).toDp() }
                // DrawScope（非 composable）から参照する色はここで解決する
                val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)
                val borderColor = MaterialTheme.colorScheme.primary
                val handleColor = MaterialTheme.colorScheme.onPrimary

                Box(
                    modifier = Modifier
                        .size(width = imgWdp, height = imgHdp)
                        .align(Alignment.Center)
                        .then(trackImageBounds),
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
                        onGestureEnd = { before ->
                            // ドラッグ終了時: 矩形が変わっていれば開始時矩形を
                            // 元に戻すスタックへ積み、やり直しスタックをクリアする。
                            if (before != crop) {
                                undoStack = (undoStack + before).takeLast(MAX_HISTORY)
                                redoStack = emptyList()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
            ) {
                Text(
                    text = "${crop.width()} × ${crop.height()}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { undo() },
                        enabled = undoStack.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.undo),
                        )
                    }
                    IconButton(
                        onClick = { redo() },
                        enabled = redoStack.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.redo),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onPreview,
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
}

/** 本体ドラッグ（移動）＋4隅ハンドル（リサイズ）。source 空間で MCU スナップは呼び出し側で行い、
 * ジェスチャ終了時は開始時矩形を [onGestureEnd] へ返す（元に戻す履歴の確定に使用）。 */
@Composable
private fun CropGestureLayer(
    dispCrop: Rect,
    scale: Float,
    source: SourceImage,
    currentCrop: Rect,
    onCropChanged: (Rect) -> Unit,
    onGestureEnd: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dispCropState by rememberUpdatedState(dispCrop)
    val scaleState by rememberUpdatedState(scale)
    val cropState by rememberUpdatedState(currentCrop)
    val sourceState by rememberUpdatedState(source)
    val onCropChangedState by rememberUpdatedState(onCropChanged)
    val onGestureEndState by rememberUpdatedState(onGestureEnd)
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
                // 終了（キャンセル含む）: 開始時矩形を履歴確定の合図として返す。
                onDragEnd = { onGestureEndState(startCrop) },
                onDragCancel = { onGestureEndState(startCrop) },
            )
        },
    )
}

/** 元に戻す／やり直す履歴の最大保持数（ドラッグごとに無制限に増えるのを防ぐ）。 */
private const val MAX_HISTORY = 50