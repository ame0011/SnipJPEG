package com.amesingularity.snipjpeg.ui.crop

import android.graphics.Rect
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.amesingularity.snipjpeg.R
import nl.dionsegijn.konfetti.compose.rememberReduceMotion
import com.amesingularity.snipjpeg.ui.util.autoMirrored
import com.amesingularity.snipjpeg.ui.util.TooltipBoxWithLabel
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
 * クロップ／プレビュー両画面の TopAppBar タイトル共通コンポーネント：
 * 主タイトル＋その下に小さな元のファイル名。ファイル名が取得できない場合は
 * サブタイトルを非表示にする。長い名前は中央省略で拡張子が見えるようにする
 * （ファイル種の判別にも役立つ）。
 */
@Composable
internal fun CropTopBarTitle(
    @StringRes titleRes: Int,
    displayName: String?,
) {
    Column {
        Text(text = stringResource(titleRes))
        if (!displayName.isNullOrBlank()) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}

/**
 * ルートラッパー：crop 矩形とメタデータ保持設定の所有（rememberSaveable）、
 * 切り抜きボタン押下時のナビゲーション引数渡し、および編集有無の判定を担当する。
 * 保存／共有はプレビュー画面側で行う。
 *
 * Rect は Parcelable のため crop 矩形は rememberSaveable でプロセス死・画面回転
 * またぎに復元できる（VM は再起動されるがソースパスはナビゲーション引数として
 * 復元され、readInfo で再構築される）。
 */
@Composable
fun CropEditorRoute(
    sourcePath: String,
    displayName: String?,
    onBack: () -> Unit,
    onPreview: (Rect, Boolean) -> Unit,
) {
    var crop by rememberSaveable { mutableStateOf<Rect?>(null) }
    var keepMetadata by rememberSaveable { mutableStateOf(true) }
    // 編集開始時の初期 crop 矩形（スナップ済み全範囲）。「編集有無」の判定基準。
    var initialCrop by rememberSaveable { mutableStateOf<Rect?>(null) }

    SourceImageContent(sourcePath = sourcePath, onBack = onBack) { source ->
        // 初回読み込み時はスナップ済みの全範囲矩形を既定の切り抜き矩形にする。
        LaunchedEffect(source) {
            if (crop == null) {
                val c = snapAndClamp(source, Rect(0, 0, source.width, source.height))
                crop = c
                initialCrop = c
            }
        }
        val c = crop
        if (c != null) {
            CropEditorScreen(
                source = source,
                displayName = displayName,
                crop = c,
                keepMetadata = keepMetadata,
                hasEdits = initialCrop != null && c != initialCrop,
                onKeepMetadataChange = { keepMetadata = it },
                onCropChanged = { crop = snapAndClamp(source, it) },
                onBack = onBack,
                onPreview = { onPreview(c, keepMetadata) },
            )
        } else {
            LoadingPlaceholder()
        }
    }
}

/**
 * クロップエディタ：画像表示＋MCUスナップする切り抜き枠（単指：移動＋4隅リサイズ、
 * 2本指：ピンチ拡縮＋並進）。枠をドラッグして調整（1ドラッグジェスチャ＝元に戻す／
 * やり直しの1ステップ）し、右端の切り抜きボタンでプレビュー画面へ遷移する。
 * crop 矩形の所有は呼び出し側（[CropEditorRoute]）が担い、元に戻す／やり直しの
 * スタックはここで所有する。
 *
 * [hasEdits] が true のときは、戻るボタン・システムバックで破棄確認ダイアログを
 * 表示する（シート展開時はシートを畳む動作が優先）。
 *
 * 下部バー（寸法・元に戻す／やり直し・切り抜き）と設定セクションはボトムシートに
 * 配置する。peek 状態では下部バーだけが見え、プルアップで設定セクションが現れる。
 * トップバーの設定アイコンでも展開／折りたたみをトグルする。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropEditorScreen(
    source: SourceImage,
    displayName: String?,
    crop: Rect,
    keepMetadata: Boolean,
    hasEdits: Boolean,
    onKeepMetadataChange: (Boolean) -> Unit,
    onCropChanged: (Rect) -> Unit,
    onBack: () -> Unit,
    onPreview: () -> Unit,
) {
    val density = LocalDensity.current
    // PredictiveBackHandler のコールバックは非 composable のため、
    // モーションスキーマは composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = rememberReduceMotion()

    // ボトムシート状態:トップバーの設定アイコンから expand() で展開する
    val sheetState = rememberBottomSheetScaffoldState()
    val scope = rememberCoroutineScope()

    // グリッド表示（ルール・オブ・スリーズの 3×3 分割線）の状態。UI のみの設定で
    // 切り抜き結果には影響しないため、この画面のオーバーレイ描画にのみ使用される。
    var gridOverlay by rememberSaveable { mutableStateOf(false) }

    // アスペクト比の選択状態。ジェスチャ層の比率拘束と、切替時の枠調整（および
    // 下記の元に戻すスタック）の両方に必要のためこの画面が所有する。カスタム時の
    // 縦横は表示空間での比率成分（縦＝高さ、横＝幅）。
    var aspectIndex by rememberSaveable { mutableStateOf(0) }
    var customHeight by rememberSaveable { mutableStateOf("") }
    var customWidth by rememberSaveable { mutableStateOf("") }
    // 現在の比率拘束（自由／カスタム入力が不正時は null）
    val constraint = aspectConstraint(source, aspectIndex, customHeight, customWidth)

    // predictive back:シート内容は戻るジェスチャー追従で下滑せ＋fade する
    val sheetSlide = remember { Animatable(0f) }
    val sheetAlpha = remember { Animatable(1f) }
    // 下滑せ距離（px）:シート内容の実測高さと peek 高さの差
    var sheetContentHeight by remember { mutableStateOf(0) }
    val slideTravelPx =
        (sheetContentHeight - with(density) { SheetPeekHeight.toPx() })
            .toFloat().coerceAtLeast(0f)

    // 破棄確認ダイアログ：編集中有に戻ろうとしたときに表示する。
    // rememberSaveable で画面回転後も保持される
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    // シート展開時は戻る操作を横取りしてシートを畳む（遷移元へは戻らない）。
    // peek 時かつ編集中の場合は戻る完了時に破棄確認ダイアログを表示する。
    // 両方に該当するときはシート畳みが優先（2回目のバックでダイアログ）。
    //
    // シートの展開状態は戻る操作の時点でライブ読み出しする：composition 時点で
    // キャプチャした値は古くなることがあり、シート展開時に畳みの代わりに
    // ダイアログが出るため。hasEdits も同じ理由で rememberUpdatedState 経由の
    // 最新値を使う。
    fun sheetIsExpanded(): Boolean =
        sheetState.bottomSheetState.currentValue == SheetValue.Expanded
    val hasEditsState = rememberUpdatedState(hasEdits)
    PredictiveBackHandler(enabled = sheetIsExpanded() || hasEdits) { progress ->
        try {
            progress.collect { event ->
                // ダイアログ表示の場合、ジェスチャー追従で画面を動かさない
                if (sheetIsExpanded()) {
                    if (reduceMotion) {
                        sheetSlide.snapTo(0f)
                        sheetAlpha.snapTo(1f)
                    } else {
                        val p = event.progress
                        sheetSlide.snapTo(lerp(0f, slideTravelPx, p))
                        sheetAlpha.snapTo(lerp(1f, SheetRestAlpha, p))
                    }
                }
            }
            if (sheetIsExpanded()) {
                // 戻るジェスチャー／ボタン完了 → 原状復元してからシートを畳む
                scope.launch {
                    if (reduceMotion) {
                        sheetSlide.snapTo(0f)
                        sheetAlpha.snapTo(1f)
                    } else {
                        sheetSlide.animateTo(0f, motionScheme.defaultSpatialSpec())
                        sheetAlpha.animateTo(1f, motionScheme.defaultEffectsSpec())
                    }
                }
                sheetState.bottomSheetState.partialExpand()
            } else if (hasEditsState.value) {
                // peek 時の戻る完了 → 破棄確認ダイアログを表示
                showDiscardDialog = true
            } else {
                // 通常到達しない分岐（enabled が true ならどちらかの条件が成り立つ）。
                // 到達した場合でもバック操作を飲み込まず従来どおり遷移元へ戻る。
                onBack()
            }
        } catch (_: CancellationException) {
            // ジェスチャー途中キャンセル → 元の位置へ戻す
            if (reduceMotion) {
                sheetSlide.snapTo(0f)
                sheetAlpha.snapTo(1f)
            } else {
                sheetSlide.animateTo(0f, motionScheme.defaultSpatialSpec())
                sheetAlpha.animateTo(1f, motionScheme.defaultEffectsSpec())
            }
        }
    }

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

    // アスペクト比の選択／入力変更。拘束が変わるときは refitAspect で枠を調整し、
    // 元に戻すスタックへ 1 ステップ積む（redo はクリア）。拘束が null（自由／
    // カスタム入力が不正）や調整が不要なときは状態の更新のみ。
    fun applyAspect(index: Int, height: String, width: String) {
        val next = aspectConstraint(source, index, height, width)
        val current = aspectConstraint(source, aspectIndex, customHeight, customWidth)
        aspectIndex = index
        customHeight = height
        customWidth = width
        if (next == null || next == current) return
        val refit = refitAspect(source, crop, next)
        if (refit != crop) {
            undoStack = (undoStack + crop).takeLast(MAX_HISTORY)
            redoStack = emptyList()
            onCropChanged(refit)
        }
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

    BottomSheetScaffold(
        scaffoldState = sheetState,
        sheetPeekHeight = SheetPeekHeight,
        // ドラッグハンドル（上部の横線）は表示しない。展開はプルアップ／設定アイコン
        sheetDragHandle = null,
        sheetContainerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { CropTopBarTitle(R.string.title_crop, displayName) },
                navigationIcon = {
                    TooltipBoxWithLabel(label = stringResource(R.string.back), below = true) {
                        IconButton(
                            onClick = {
                                // 編集中は先に破棄確認ダイアログを表示する
                                if (hasEdits) {
                                    showDiscardDialog = true
                                } else {
                                    onBack()
                                }
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    }
                },
                actions = {
                    // 設定アイコン:下部シートを展開／peek へ折りたたむ（トグル）
                    TooltipBoxWithLabel(label = stringResource(R.string.settings_title), below = true) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val sheet = sheetState.bottomSheetState
                                    if (sheet.currentValue == SheetValue.Expanded) {
                                        sheet.partialExpand()
                                    } else {
                                        sheet.expand()
                                    }
                                }
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings),
                                contentDescription = stringResource(R.string.settings_title),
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
        sheetContent = {
            // 外側コンテナに横パディングを付けない：スイッチ行のリップルが画面幅いっぱいに
            // 広がるため。16dp のインセットは各要素側で適用する。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = sheetSlide.value
                        alpha = sheetAlpha.value
                    }
                    .onGloballyPositioned { coords ->
                        val h = coords.size.height
                        if (sheetContentHeight != h) sheetContentHeight = h
                    },
            ) {
                // 下部バー：寸法・元に戻す／やり直し・切り抜きボタン（peek 状態でも見える）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        TooltipBoxWithLabel(label = stringResource(R.string.undo)) {
                            IconButton(
                                onClick = { undo() },
                                enabled = undoStack.isNotEmpty(),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_undo),
                                    contentDescription = stringResource(R.string.undo),
                                    modifier = Modifier.autoMirrored(),
                                )
                            }
                        }
                        TooltipBoxWithLabel(label = stringResource(R.string.redo)) {
                            IconButton(
                                onClick = { redo() },
                                enabled = redoStack.isNotEmpty(),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_redo),
                                    contentDescription = stringResource(R.string.redo),
                                    modifier = Modifier.autoMirrored(),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TooltipBoxWithLabel(label = stringResource(R.string.apply_crop)) {
                            Button(
                                onClick = onPreview,
                                modifier = Modifier.size(48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_crop),
                                    contentDescription = stringResource(R.string.apply_crop),
                                )
                            }
                        }
                    }
                }
                // 区切り線は従来の左右インセットを維持（スイッチ行のリップルは全幅）
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                // プルアップで現れる設定セクション（アスペクト比・グリッド・メタデータ）
                CropSettingsPanel(
                    keepMetadata = keepMetadata,
                    onKeepMetadataChange = onKeepMetadataChange,
                    gridOverlay = gridOverlay,
                    onGridOverlayChange = { gridOverlay = it },
                    aspectIndex = aspectIndex,
                    customHeight = customHeight,
                    customWidth = customWidth,
                    aspectFixed = aspectIndex != 0,
                    onAspectChange = { index, height, width -> applyAspect(index, height, width) },
                )
            }
        },
    ) { padding ->
        // 市松模様（透明背景表現）の塗色。DrawScope から参照するためここで解決する
        val checkerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .checkerboardBackground(cellSize = 12.dp, color = checkerColor),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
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
                val scale = min(areaW / dispW, areaH / dispH) // 表示単位あたりの画面px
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
                        // 切り抜き範囲内に 3×3 に分割するグリッド（ルール・オブ・スリーズ）
                        if (gridOverlay) {
                            val gridColor = Color.White.copy(alpha = 0.7f)
                            val gridStroke = 1.dp.toPx()
                            val cellW = (r - l) / 3f
                            val cellH = (b - t) / 3f
                            for (i in 1..2) {
                                val x = l + cellW * i
                                drawLine(gridColor, Offset(x, t), Offset(x, b), gridStroke)
                                val y = t + cellH * i
                                drawLine(gridColor, Offset(l, y), Offset(r, y), gridStroke)
                            }
                        }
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
                        constraint = constraint,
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
        }
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onConfirm = {
                showDiscardDialog = false
                onBack()
            },
            onDismiss = { showDiscardDialog = false },
        )
    }
}

/** 単指：本体ドラッグ（移動）＋4隅ハンドル（リサイズ）、2本指：切り抜き枠の一様拡縮＋並進
 * （ピンチ拡大縮小）。
 *
 * 単指フェーズは従来のドラッグの挙動を踏襲する：隅の対応付けは [OrientationMapper.sourceCornerFor]
 * で表示向きに変換し、そのソース corner の 2 辺を動かす。[constraint] が non-null の間は移動を
 * スライドクランプ・リサイズを対角アンカー＋比率拘束で補正する（MCU スナップは呼び出し側）。
 *
 * 2本目の指が降りるとピンチフェーズへ遷移する：その時点の矩形（スナップ済み）を、枠の中心を
 * 基準に指間距離の比で拡縮し、セントロイドの移動量だけ並進する（[pinchScale]）。ピンチ中に
 * 1本指が離脱するとジェスチャを終了し（履歴確定）、ドラッグ→ピンチの複合ジェスチャは元に戻す
 * 1ステップとして数える。ジェスチャ終了時は開始時矩形を [onGestureEnd] へ返す。 */
@Composable
private fun CropGestureLayer(
    dispCrop: Rect,
    scale: Float,
    source: SourceImage,
    currentCrop: Rect,
    constraint: AspectConstraint?,
    onCropChanged: (Rect) -> Unit,
    onGestureEnd: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dispCropState by rememberUpdatedState(dispCrop)
    val scaleState by rememberUpdatedState(scale)
    val cropState by rememberUpdatedState(currentCrop)
    val sourceState by rememberUpdatedState(source)
    val constraintState by rememberUpdatedState(constraint)
    val onCropChangedState by rememberUpdatedState(onCropChanged)
    val onGestureEndState by rememberUpdatedState(onGestureEnd)
    val handleRadiusPx = with(LocalDensity.current) { 28.dp.toPx() }

    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                // PointerEvent はそのイベントに入力のあったポインタの変更のみ含むため、
                // 押下中ポインタの集合と位置を自前で追跡する
                val positions = mutableMapOf<PointerId, Offset>()
                val down = awaitFirstDown(requireUnconsumed = false)
                positions[down.id] = down.position

                // 単指フェーズ：初回ダウン位置で隅ハンドルのヒットテストを行う
                val dc = dispCropState
                val s = scaleState
                val cl = dc.left * s
                val ct = dc.top * s
                val cr = dc.right * s
                val cb = dc.bottom * s
                var mode = when {
                    hypot(down.position.x - cl, down.position.y - ct) < handleRadiusPx -> 1
                    hypot(down.position.x - cr, down.position.y - ct) < handleRadiusPx -> 2
                    hypot(down.position.x - cr, down.position.y - cb) < handleRadiusPx -> 3
                    hypot(down.position.x - cl, down.position.y - cb) < handleRadiusPx -> 4
                    else -> 0
                }
                // ジェスチャ開始時の矩形と累積オフセット（ドラッグ蓄積・履歴確定の基準）
                val startCrop = cropState
                var lastRaw: Rect? = null
                var accX = 0f
                var accY = 0f
                var sloped = false
                var pinching = false
                val slop = viewConfiguration.touchSlop

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    for (change in event.changes) {
                        if (change.pressed) positions[change.id] = change.position
                        else positions.remove(change.id)
                    }
                    if (positions.isEmpty()) break

                    if (positions.size >= 2) {
                        // --- ピンチフェーズへ遷移（2本目の指が降下）---
                        // 基準矩形：直前にドラッグしていた場合は最終計算矩形のスナップ済み版
                        // （再 composition 前のため cropState が 1 フレーム古いことがある）、
                        // それ以外は現在の crop
                        val base = lastRaw?.let { snapAndClamp(sourceState, it) } ?: cropState
                        val pts = positions.values.toList()
                        val d0 = hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y)
                        val c0x = (pts[0].x + pts[1].x) / 2f
                        val c0y = (pts[0].y + pts[1].y) / 2f
                        event.changes.forEach { it.consume() }
                        pinching = true

                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Main)
                            for (change in e.changes) {
                                if (change.pressed) positions[change.id] = change.position
                                else positions.remove(change.id)
                            }
                            // 1本指が離脱 → ジェスチャ終了（履歴確定）
                            if (positions.size < 2) break
                            e.changes.forEach { it.consume() }
                            val q = positions.values.toList()
                            // 累積拡縮＝現在指間距離 / 初期指間距離、並進＝セントロイド移動
                            // （画面px → ソースpx）
                            val f = hypot(q[0].x - q[1].x, q[0].y - q[1].y) / d0
                            val sp = scaleState
                            val (tdx, tdy) = OrientationMapper.deltaToSource(
                                ((q[0].x + q[1].x) / 2f - c0x) / sp,
                                ((q[0].y + q[1].y) / 2f - c0y) / sp,
                                sourceState.orientation,
                            )
                            onCropChangedState(
                                pinchScale(sourceState, base, f, tdx, tdy, constraintState),
                            )
                        }
                        break
                    }

                    // --- 単指ドラッグ：最初の指のみ追跡（離脱したらドラッグ終了）---
                    val change = event.changes.firstOrNull { it.id == down.id && it.pressed }
                    if (change == null) break
                    if (!sloped) {
                        // タッチスロップ未満では消費しない（detectDragGestures と同じ挙動）
                        if (hypot(
                                change.position.x - down.position.x,
                                change.position.y - down.position.y,
                            ) <= slop
                        ) {
                            continue
                        }
                        sloped = true
                    }
                    // ドラッグ開始時の矩形と累積オフセットを基準にする:
                    // 1フレーム内に複数イベントが届いても差分を失わず、丸めも合計に1回だけ。
                    // positionChange() は消費済みの変更では Zero を返すため、消費前に
                    // 差分を取得する。
                    val delta = change.positionChange()
                    change.consume()
                    accX += delta.x
                    accY += delta.y
                    // 画面px → ソースpx（scale はソース1pxあたりの画面px）
                    val sp = scaleState
                    val (sdx, sdy) = OrientationMapper.deltaToSource(
                        accX / sp, accY / sp, sourceState.orientation,
                    )
                    val si = sdx.roundToInt()
                    val sj = sdy.roundToInt()
                    val c = startCrop
                    // ドラッグ中の表示 corner に対応するソース corner は orientation で変わる。
                    // リサイズはその corner に接する 2 本のソース辺を動かし、本体ドラッグ
                    // （mode 0）は矩形全体を並進する。
                    val corner =
                        if (mode == 0) 0
                        else OrientationMapper.sourceCornerFor(sourceState.orientation, mode)
                    val raw = when (corner) {
                        1 -> Rect(c.left + si, c.top + sj, c.right, c.bottom) // TL
                        2 -> Rect(c.left, c.top + sj, c.right + si, c.bottom) // TR
                        3 -> Rect(c.left, c.top, c.right + si, c.bottom + sj) // BR
                        4 -> Rect(c.left + si, c.top, c.right, c.bottom + sj) // BL
                        else -> Rect(
                            c.left + si, c.top + sj, c.right + si, c.bottom + sj,
                        )
                    }
                    // アスペクト比拘束: 移動は端接触時の比率の歪みを防ぐスライドクランプ、
                    // 隅リサイズは対角アンカー固定＋比率拘束（AspectRatio.kt の純粋関数）
                    val con = constraintState
                    val next = when {
                        con == null -> raw
                        mode == 0 -> constrainMove(sourceState, raw)
                        else -> constrainResize(sourceState, raw, corner, con)
                    }
                    lastRaw = next
                    onCropChangedState(next)
                }

                // 終了（キャンセル含む）: ドラッグまたはピンチが発生した場合のみ、開始時
                // 矩形を履歴確定の合図として返す
                if (sloped || pinching) onGestureEndState(startCrop)
            }
        },
    )
}

/**
 * 領域全面に市松模様（透明背景の表現）を描く。地は素のまま（コンテナ色が透ける）で、
 * 交互のマスだけ [color] で塗る。セルサイズは [cellSize]。
 */
private fun Modifier.checkerboardBackground(
    cellSize: Dp,
    color: Color,
): Modifier = drawBehind {
    val cell = cellSize.toPx()
    var row = 0
    var y = 0f
    while (y < size.height) {
        var col = 0
        var x = 0f
        while (x < size.width) {
            if ((row + col) % 2 == 1) {
                drawRect(color, Offset(x, y), Size(cell, cell))
            }
            x += cell
            col++
        }
        y += cell
        row++
    }
}

/** 元に戻す／やり直す履歴の最大保持数（ドラッグごとに無制限に増えるのを防ぐ）。 */
private const val MAX_HISTORY = 50

/**
 * ボトムシートの peek 高さ：下部バー（寸法テキスト＋ボタン行＋余白）のおおよその高さ。
 * peek 状態では下部バーだけが見え、プルアップで設定セクションが現れる。
 */
private val SheetPeekHeight = 104.dp

// 戻るジェスチャー全進捗時のシート内容の alpha（predictive back 追従用）
private const val SheetRestAlpha = 0.5f

/**
 * 設定セクション：アスペクト比ボタン（カスタム選択時は縦横入力欄が
 * スライドイン／スライドアウト）とスイッチ行。
 * 「メタデータ保持」は切り抜き結果（保存／共有）へ、「グリッド表示」は
 * 切り抜き画面の 3×3 グリッドオーバーレイ描画へ、「アスペクト比」は
 * 切り抜き矩形の比率拘束へ接続済み（状態は [CropEditorScreen] が所有し、
 * 切替時の枠調整と元に戻すもそちらが担当する）。
 * 固定アスペクト比モード（オリジナル／カスタム）が選ばれている間は、
 * 見出しとボタンの間に iMCU 整列による比率ずれの注記を表示する。
 */
@Composable
private fun CropSettingsPanel(
    keepMetadata: Boolean,
    onKeepMetadataChange: (Boolean) -> Unit,
    gridOverlay: Boolean,
    onGridOverlayChange: (Boolean) -> Unit,
    aspectIndex: Int,
    customHeight: String,
    customWidth: String,
    aspectFixed: Boolean,
    onAspectChange: (index: Int, height: String, width: String) -> Unit,
) {
    // 出入りアニメーションはテーマの Expressive motion scheme に従わせる
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = rememberReduceMotion()
    val enterTransition = if (reduceMotion) {
        EnterTransition.None
    } else {
        slideInVertically(
            animationSpec = motionScheme.defaultSpatialSpec(),
        ) { -it } +
            expandVertically(
                animationSpec = motionScheme.defaultSpatialSpec(),
                expandFrom = Alignment.Top,
            ) +
            fadeIn(animationSpec = motionScheme.fastEffectsSpec())
    }
    val exitTransition = if (reduceMotion) {
        ExitTransition.None
    } else {
        slideOutVertically(
            animationSpec = motionScheme.defaultSpatialSpec(),
        ) { -it } +
            shrinkVertically(
                animationSpec = motionScheme.defaultSpatialSpec(),
                shrinkTowards = Alignment.Top,
            ) +
            fadeOut(animationSpec = motionScheme.fastEffectsSpec())
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        // アスペクト比セクション：外側コンテナに横パディングを付けないためここでインセットする
        // （スイッチ行は全幅＝リップルが画面幅いっぱいに広がる）
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            // アスペクト比見出し（大きめの字・中央寄せ）
            Text(
                text = stringResource(R.string.settings_aspect_ratio),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            // iMCU 整列の注記:固定アスペクト比モード（オリジナル／カスタム）が
            // 選ばれている間だけ表示する
            // （カスタム入力欄と同じスライド＋縦展開＋フェードの出入りアニメーション）
            AnimatedVisibility(
                visible = aspectFixed,
                enter = enterTransition,
                exit = exitTransition,
            ) {
                Text(
                    text = stringResource(R.string.aspect_imcu_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }
            // アスペクト比選択（正方形ボタン：中央アイコン＋下にラベル）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                AspectOptionButton(
                    icon = painterResource(R.drawable.ic_crop_free),
                    label = stringResource(R.string.aspect_free),
                    selected = aspectIndex == 0,
                    onClick = { onAspectChange(0, customHeight, customWidth) },
                )
                AspectOptionButton(
                    icon = painterResource(R.drawable.ic_photo),
                    label = stringResource(R.string.aspect_original),
                    selected = aspectIndex == 1,
                    onClick = { onAspectChange(1, customHeight, customWidth) },
                )
                AspectOptionButton(
                    icon = painterResource(R.drawable.ic_aspect_ratio),
                    label = stringResource(R.string.aspect_custom),
                    selected = aspectIndex == 2,
                    onClick = { onAspectChange(2, customHeight, customWidth) },
                )
            }
            // カスタム選択時のみ：縦横の数値入力欄（上端からスライドイン＋縦展開で出現／退出時は逆）
            AnimatedVisibility(
                visible = aspectIndex == 2,
                enter = enterTransition,
                exit = exitTransition,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = customHeight,
                        onValueChange = { onAspectChange(2, it, customWidth) },
                        label = { Text(stringResource(R.string.aspect_vertical_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customWidth,
                        onValueChange = { onAspectChange(2, customHeight, it) },
                        label = { Text(stringResource(R.string.aspect_horizontal_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        SettingsSwitchRow(
            stringResource(R.string.settings_grid),
            gridOverlay,
            onGridOverlayChange,
        )
        SettingsSwitchRow(stringResource(R.string.settings_keep_metadata), keepMetadata) {
            onKeepMetadataChange(it)
        }
    }
}

/** 設定行：ラベル＋スイッチ（行全体をタップするとトグル）。
 * リップルは画面幅いっぱいに広がる：横インセットは toggleable の内側に適用する。 */
@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            // ON 時はつまみ内にチェックマークを表示する
            thumbContent = if (checked) {
                {
                    Icon(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                null
            },
        )
    }
}

// アスペクト比ボタンの角半径（dp）：静止時 16dp、タップ時は一瞬だけ 4dp まで
// 角ばらせてから静止半径へスプリングで戻す（MD3 Expressive 風のタップ反応）。
private const val AspectRestCornerRadiusDp = 16f
private const val AspectTapCornerRadiusDp = 4f

/**
 * アスペクト比選択ボタン：正方形的大きさ＋中央にアイコン＋その下にラベル。
 * タップ時は角が一瞬角ばって静止半径へスプリングで戻り、選択状態は配色の滑らかな
 * 遷移で表現する。
 */
@Composable
private fun AspectOptionButton(
    icon: Painter,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    // タップ トリップ: tap ごとにインクリメント。LaunchedEffect はキー変化で再起動
    // され、前のバネ戻しコルーチンは自動キャンセルされる（連打でも安全）。
    var popTrigger by remember { mutableIntStateOf(0) }
    // 角半径（dp）。初期値＝静止半径。
    val cornerRadius = remember { Animatable(AspectRestCornerRadiusDp) }
    // 高次のモーションスキーマ（LaunchedEffect の suspend 文脈から参照する）
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(popTrigger, reduceMotion) {
        if (popTrigger == 0) return@LaunchedEffect
        if (reduceMotion) {
            cornerRadius.snapTo(AspectRestCornerRadiusDp)
            return@LaunchedEffect
        }
        // 一瞬角ばらせる → 静止半径へ Expressive scheme の spatial spec で戻す。
        cornerRadius.snapTo(AspectTapCornerRadiusDp)
        cornerRadius.animateTo(
            AspectRestCornerRadiusDp,
            motionScheme.defaultSpatialSpec(),
        )
    }
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = if (reduceMotion) {
            tween(durationMillis = 0)
        } else {
            motionScheme.defaultEffectsSpec()
        },
        label = "aspect container color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = if (reduceMotion) {
            tween(durationMillis = 0)
        } else {
            motionScheme.defaultEffectsSpec()
        },
        label = "aspect content color",
    )
    FilledTonalButton(
        onClick = {
            popTrigger++
            onClick()
        },
        modifier = Modifier.size(80.dp),
        shape = RoundedCornerShape(cornerRadius.value.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall)
        }
    }
}