package com.amesingularity.snipjpeg.ui.crop

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.amesingularity.snipjpeg.R
import com.amesingularity.snipjpeg.ui.util.TooltipBoxWithLabel
import kotlinx.coroutines.launch
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.compose.rememberKonfettiState
import nl.dionsegijn.konfetti.compose.rememberReduceMotion
import nl.dionsegijn.konfetti.core.Angle
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToInt

/** ナビゲーション引数 "left,top,right,bottom" 形式の crop 矩形を解釈する。不正形式時は null。 */
internal fun parseCropRect(raw: String?): Rect? {
    val c = parseRectCoords(raw) ?: return null
    return Rect(c[0], c[1], c[2], c[3])
}

/** 矩形座標文字列を [left, top, right, bottom] へ解釈する。不正形式時は null。 */
internal fun parseRectCoords(raw: String?): IntArray? {
    val parts = raw?.split(',') ?: return null
    if (parts.size != 4) return null
    val values = parts.map { it.toIntOrNull() ?: return null }
    return intArrayOf(values[0], values[1], values[2], values[3])
}

/**
 * プレビュー画面のルートラッパー：保存／共有フロー、スナックバー、処理中オーバーレイの
 * 所有を担当する。ソース情報は [SourceImageContent] 経由で読み込む（ヘッダ readInfo のみで軽量）。
 * crop 矩形・メタデータ保持設定・元のファイル名はナビゲーション引数由来のため、
 * プロセス死・回転からも復元できる。保存・共有後はこの画面に留まり、戻るで調整画面へ戻れる。
 * 処理中は画面を少し暗くし、モフィング squircle アニメーションのオーバーレイを表示する。
 * 保存成功時は画面下左右の紙吹雪を上部中央へ発射する（システム設定の「アニメーションを
 * 減らす」が有効な場合はスキップ）。
 */
@Composable
fun CropPreviewRoute(
    sourcePath: String,
    displayName: String?,
    crop: Rect,
    keepMetadata: Boolean,
    onBack: () -> Unit,
) {
    // SourceImageContent 内と同じ NavBackStackEntry スコープで同一インスタンスを共有する。
    val vm: CropEditorViewModel = viewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var applying by remember { mutableStateOf(false) }

    // 保存成功時の紙吹雪：ここで生成した state を最前面の KonfettiView が描画し、
    // start() で命令的に発火する。システム アクセビリティの「アニメーションを減らす」
    // が有効なときは紙吹雪をスキップする。
    val konfetti = rememberKonfettiState()
    val reduceMotion = rememberReduceMotion()

    // オーバーレイの出入りアニメーション spec はテーマのモーションスキーマを参照するため
    // composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme

    // Configuration 変更に追従するよう、文字列は composition 中に解決しておく
    // （コルーチン内で LocalContext.current.getString を呼ばない）。
    val savedMessage = stringResource(R.string.saved_to_gallery)
    val failedMessage = stringResource(R.string.crop_failed)
    val permissionMessage = stringResource(R.string.error_storage_permission)

    SourceImageContent(sourcePath = sourcePath, onBack = onBack) { source ->
        fun performSave() {
            applying = true
            scope.launch {
                val uri = vm.saveCrop(source, crop, keepMetadata)
                applying = false
                if (uri != null && !reduceMotion) {
                    // 保存成功：下左右2か所から上部中央へ向かって紙吹雪を発射する
                    konfetti.start(SaveCelebrationLeft, SaveCelebrationRight)
                }
                snackbarHostState.showSnackbar(
                    if (uri != null) savedMessage else failedMessage,
                )
            }
        }

        // API 28 以下は公開 Pictures 配下への書き込みに WRITE_EXTERNAL_STORAGE の
        // 実行時許可が必要（API 29+ は Scoped Storage のため不要）。
        val savePermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                performSave()
            } else {
                applying = false
                scope.launch {
                    snackbarHostState.showSnackbar(permissionMessage)
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            CropPreviewScreen(
                source = source,
                displayName = displayName,
                crop = crop,
                onBack = onBack,
                applying = applying,
                onSave = {
                    if (!applying) {
                        val needsStoragePermission =
                            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                ) != PackageManager.PERMISSION_GRANTED
                        if (needsStoragePermission) {
                            // 許可ダイアログ中の多重タップを防ぐ（結果は launcher 側で処理）
                            applying = true
                            savePermissionLauncher.launch(
                                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                            )
                        } else {
                            performSave()
                        }
                    }
                },
                onShare = {
                    if (!applying) {
                        applying = true
                        scope.launch {
                            val uri = vm.cropForShare(source, crop, keepMetadata)
                            applying = false
                            if (uri != null) {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, null))
                            } else {
                                snackbarHostState.showSnackbar(failedMessage)
                            }
                        }
                    }
                },
                snackbarHostState = snackbarHostState,
            )

            // 保存／共有の処理中：画面を少し暗く＋中央にモフィング squircle
            // アニメーションのオーバーレイ（M3 Expressive 風）。保存と同じ処理
            // フローのため共有中も表示する。オーバーレイはタッチを吸収する。
            AnimatedVisibility(
                visible = applying,
                enter = if (reduceMotion) {
                    EnterTransition.None
                } else {
                    fadeIn(animationSpec = motionScheme.fastEffectsSpec())
                },
                exit = if (reduceMotion) {
                    ExitTransition.None
                } else {
                    fadeOut(animationSpec = motionScheme.fastEffectsSpec())
                },
            ) {
                SavingOverlay()
            }

            // 保存成功時の紙吹雪：最全面のフルスクリーンオーバーレイ。KonfettiView は
            // Canvas 描画のみでポインタ入力を持たないため、下層の操作（保存ボタン等）を
            // 阻害しない。
            KonfettiView(
                state = konfetti,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// 保存成功時の紙吹雪：画面下左右の2「カノン」から上部中央へ収束させる。色は Konfetti
// 定番のお祝いパレット。角度は Konfetti の規約（0°=右・時計回り）に従い、左は北東
// （TOP+45°=315°）、右は北西（LEFT+45°=225°）へ発射する。
//
// 到達高さは概ね speed × sin(角度) × 画面密度 / (1 - damping) で決まる（重力は
// mass 4〜6 に対する 0.02/フレームと微弱）。maxSpeed のデフォルト 0f は速度を
// [0, speed] にランダム化して平均到達고를半分にするため必ず明示する。damping を
// 1 に近い値にすると momentum が長く保持され、より高く届く。
private val SaveCelebrationColors = listOf(0xfce18a, 0xff726d, 0xf4306d, 0xb48def)

private val SaveCelebrationLeft = Party(
    position = Position.Relative(0.0, 1.0), // 左下
    angle = Angle.TOP + 45,                 // 北東（上部中央へ）
    spread = 55,
    speed = 50f,
    maxSpeed = 70f,
    damping = 0.94f,
    colors = SaveCelebrationColors,
    timeToLive = 3_200,
    emitter = Emitter(duration = 150, TimeUnit.MILLISECONDS).max(100),
)

private val SaveCelebrationRight = Party(
    position = Position.Relative(1.0, 1.0), // 右下
    angle = Angle.LEFT + 45,                // 北西（上部中央へ）
    spread = 55,
    speed = 50f,
    maxSpeed = 70f,
    damping = 0.94f,
    colors = SaveCelebrationColors,
    timeToLive = 3_200,
    emitter = Emitter(duration = 150, TimeUnit.MILLISECONDS).max(100),
)

// 保存ボタンの角半径（dp）：静止時 24dp（= 48dp サイズの半円で完全な円、既定の
// filledTonalShape と同じ外観）、タップ時は一瞬だけ 4dp まで角ばらせてから
// 静止半径へスプリングで戻す（アスペクト比ボタンと同じ MD3 Expressive 風のタップ反応）。
private const val SaveRestCornerRadiusDp = 24f
private const val SaveTapCornerRadiusDp = 4f

/**
 * 切り抜き結果プレビュー：切り抜き範囲のみを領域にフィットして描画する（即時表示）。
 * 保存と共有は別ボタンが担当する。crop 矩形の所有は呼び出し側 ([CropPreviewRoute]) が担う。
 * 保存ボタンはタップ時に角が一瞬角ばって円へスプリングで戻る（[SaveButton] 参照）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropPreviewScreen(
    source: SourceImage,
    displayName: String?,
    crop: Rect,
    onBack: () -> Unit,
    applying: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val density = LocalDensity.current
    val context = LocalContext.current

    val (dispW, dispH) =
        OrientationMapper.displaySize(source.width, source.height, source.orientation)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { CropTopBarTitle(R.string.title_preview, displayName) },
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

                val dispCrop = OrientationMapper.toDisplay(
                    crop, source.orientation, source.width, source.height,
                )
                // プレビューモード：切り抜き範囲のみを領域にフィットして描画する。
                val cropDispW = dispCrop.width().toFloat()
                val cropDispH = dispCrop.height().toFloat()
                val scale = min(areaW / cropDispW, areaH / cropDispH) // 表示単位あたりの画面px
                val boxWdp = with(density) { (cropDispW * scale).toDp() }
                val boxHdp = with(density) { (cropDispH * scale).toDp() }

                // プレビューサイズまでのダウンサンプルをデコードに依頼する
                // （rememberAsyncImagePainter は既定で原寸ロードになるため）。
                // crop が小さいほど scale が大きくなるため、要求サイズは原寸を上限に
                // クランプする（数十万 px を要求しても Coil はフル解像度でデコードし、
                // メモリを圧迫するだけで意味がない）。
                val reqW = (dispW * scale).coerceIn(1f, dispW.toFloat()).roundToInt()
                val reqH = (dispH * scale).coerceIn(1f, dispH.toFloat()).roundToInt()
                val painter = rememberAsyncImagePainter(
                    ImageRequest.Builder(context)
                        .data(File(source.path))
                        .size(reqW, reqH)
                        .build(),
                )

                Canvas(
                    modifier = Modifier
                        .size(width = boxWdp, height = boxHdp)
                        .align(Alignment.Center)
                        .clipToBounds(),
                ) {
                    // フル画像をプレビュースケールで描画し、切り抜き範囲が原点へ来るよう平行移動する。
                    translate(-dispCrop.left * scale, -dispCrop.top * scale) {
                        with(painter) {
                            draw(Size(dispW * scale, dispH * scale))
                        }
                    }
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
                    // IconButton はアイコンを 48dp タッチターゲットの先頭から 12dp 内側に
                    // 描画する（24dp アイコンが 40dp コンテナ内中央、さらにコンテナが
                    // ターゲット内中央）。オフセットしてアイコンをコンテンツ余白に揃える。
                    TooltipBoxWithLabel(label = stringResource(R.string.share)) {
                        IconButton(
                            onClick = onShare,
                            enabled = !applying,
                            modifier = Modifier.offset(x = (-12).dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_share),
                                contentDescription = stringResource(R.string.share),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TooltipBoxWithLabel(label = stringResource(R.string.save)) {
                        SaveButton(onClick = onSave, enabled = !applying)
                    }
                }
            }
        }
    }
}

/**
 * 保存ボタン：トーナルコンテナ＋中央アイコン。タップ時は角が一瞬角ばって静止半径
 * （円）へ Expressive spatial spec のスプリングで戻る（アスペクト比ボタンと同じ反応）。
 */
@Composable
private fun SaveButton(
    onClick: () -> Unit,
    enabled: Boolean,
) {
    // タップ トリップ: tap ごとにインクリメント。LaunchedEffect はキー変化で再起動
    // され、前のバネ戻しコルーチンは自動キャンセルされる（連打でも安全）。
    var popTrigger by remember { mutableIntStateOf(0) }
    // 角半径（dp）。初期値＝静止半径。
    val cornerRadius = remember { Animatable(SaveRestCornerRadiusDp) }
    // 高次のモーションスキーマ（LaunchedEffect の suspend 文脈から参照する）
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(popTrigger, reduceMotion) {
        if (popTrigger == 0) return@LaunchedEffect
        if (reduceMotion) {
            cornerRadius.snapTo(SaveRestCornerRadiusDp)
            return@LaunchedEffect
        }
        // 一瞬角ばらせる → 静止半径へ Expressive scheme の spatial spec で戻す。
        cornerRadius.snapTo(SaveTapCornerRadiusDp)
        cornerRadius.animateTo(
            SaveRestCornerRadiusDp,
            motionScheme.defaultSpatialSpec(),
        )
    }
    FilledTonalButton(
        onClick = {
            popTrigger++
            onClick()
        },
        enabled = enabled,
        shape = RoundedCornerShape(cornerRadius.value.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_save),
            contentDescription = stringResource(R.string.save),
        )
    }
}
