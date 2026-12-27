package com.amesingularity.snipjpeg.ui.nav

import android.graphics.Rect
import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.amesingularity.snipjpeg.ui.about.AboutScreen
import com.amesingularity.snipjpeg.ui.about.LicensesScreen
import com.amesingularity.snipjpeg.ui.crop.CropEditorRoute
import com.amesingularity.snipjpeg.ui.crop.CropPreviewRoute
import com.amesingularity.snipjpeg.ui.crop.parseCropRect
import com.amesingularity.snipjpeg.ui.screen.StartRoute
import nl.dionsegijn.konfetti.compose.rememberReduceMotion

/** ナビゲーションルートの定義。 */
object Routes {
    const val START = "start"
    const val CROP = "crop/{sourcePath}/{displayName}"
    const val CROP_PREVIEW = "cropPreview/{sourcePath}/{crop}/{keepMetadata}/{displayName}"
    const val ABOUT = "about"
    const val ABOUT_LIBRARIES = "aboutLibraries"

    /** キャッシュパスは "/" を含むため、ルート埋め込み前に URL エンコードする。 */
    fun crop(sourcePath: String, displayName: String?) =
        "crop/${Uri.encode(sourcePath)}/${Uri.encode(displayNameSegment(displayName))}"

    /** crop 矩形は "left,top,right,bottom" 形式で渡す。ソースパスは同様に URL エンコードする。 */
    fun cropPreview(sourcePath: String, crop: Rect, keepMetadata: Boolean, displayName: String?) =
        "cropPreview/${Uri.encode(sourcePath)}" +
            "/${crop.left},${crop.top},${crop.right},${crop.bottom}/$keepMetadata" +
            "/${Uri.encode(displayNameSegment(displayName))}"

    /**
     * ファイル名のルートセグメント。空セグメントはルート不一致の原因になるため、
     * 取得不能時は半角スペースのプレースホルダを使う（画面側は空白を未指定扱い）。
     */
    private fun displayNameSegment(displayName: String?) =
        displayName?.takeIf { it.isNotBlank() } ?: " "
}

@Composable
fun SnipNavHost(navController: NavHostController = rememberNavController()) {
    // 遷移ラムダは非 composable のため、モーションスキーマは composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = rememberReduceMotion()
    NavHost(
        navController = navController,
        startDestination = Routes.START,
        // 進む = 下層から右へ入る＋フェード、戻る = 上層が右へ退く＋フェード。
        enterTransition = {
            if (reduceMotion) {
                EnterTransition.None
            } else {
                slideInHorizontally(
                    animationSpec = motionScheme.defaultSpatialSpec(),
                    initialOffsetX = { it },
                ) + fadeIn(animationSpec = motionScheme.fastEffectsSpec())
            }
        },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = {
            if (reduceMotion) {
                ExitTransition.None
            } else {
                slideOutHorizontally(
                    animationSpec = motionScheme.defaultSpatialSpec(),
                    targetOffsetX = { it },
                ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
            }
        },
        // predictive back も同じ向き
        predictivePopEnterTransition = { _ -> EnterTransition.None },
        predictivePopExitTransition = { _ ->
            if (reduceMotion) {
                ExitTransition.None
            } else {
                slideOutHorizontally(
                    animationSpec = motionScheme.defaultSpatialSpec(),
                    targetOffsetX = { it },
                ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
            }
        },
    ) {
        composable(Routes.START) {
            StartRoute(
                onImageReady = { ready ->
                    navController.navigate(Routes.crop(ready.path, ready.displayName))
                },
                onAbout = { navController.navigate(Routes.ABOUT) },
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(
                onBack = { navController.popBackStack() },
                onOpenThirdPartyLicenses = { navController.navigate(Routes.ABOUT_LIBRARIES) },
            )
        }
        composable(Routes.ABOUT_LIBRARIES) {
            LicensesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CROP) { entry ->
            val sourcePath = entry.arguments?.getString("sourcePath").orEmpty()
            val displayName = entry.arguments?.getString("displayName").orEmpty().ifBlank { null }
            CropEditorRoute(
                sourcePath = sourcePath,
                displayName = displayName,
                onBack = { navController.popBackStack() },
                onPreview = { crop, keepMetadata ->
                    navController.navigate(
                        Routes.cropPreview(sourcePath, crop, keepMetadata, displayName),
                    )
                },
            )
        }
        composable(Routes.CROP_PREVIEW) { entry ->
            val sourcePath = entry.arguments?.getString("sourcePath").orEmpty()
            val displayName = entry.arguments?.getString("displayName").orEmpty().ifBlank { null }
            val crop = parseCropRect(entry.arguments?.getString("crop"))
            // 欠落／不正値は既定の保持扱いにフォールバックする
            val keepMetadata = entry.arguments?.getString("keepMetadata")
                ?.toBooleanStrictOrNull() ?: true
            if (crop == null) {
                // 引数が不正な場合は遷移元へ戻る。
                LaunchedEffect(Unit) { navController.popBackStack() }
            } else {
                CropPreviewRoute(
                    sourcePath = sourcePath,
                    displayName = displayName,
                    crop = crop,
                    keepMetadata = keepMetadata,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}