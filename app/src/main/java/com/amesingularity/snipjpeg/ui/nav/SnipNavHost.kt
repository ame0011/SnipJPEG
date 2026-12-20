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
import com.amesingularity.snipjpeg.ui.crop.CropEditorRoute
import com.amesingularity.snipjpeg.ui.crop.CropPreviewRoute
import com.amesingularity.snipjpeg.ui.crop.parseCropRect
import com.amesingularity.snipjpeg.ui.screen.StartRoute

/** ナビゲーションルートの定義。 */
object Routes {
    const val START = "start"
    const val CROP = "crop/{sourcePath}"
    const val CROP_PREVIEW = "cropPreview/{sourcePath}/{crop}/{keepMetadata}"
    const val ABOUT = "about"

    /** キャッシュパスは "/" を含むため、ルート埋め込み前に URL エンコードする。 */
    fun crop(sourcePath: String) = "crop/${Uri.encode(sourcePath)}"

    /** crop 矩形は "left,top,right,bottom" 形式で渡す。ソースパスは同様に URL エンコードする。 */
    fun cropPreview(sourcePath: String, crop: Rect, keepMetadata: Boolean) =
        "cropPreview/${Uri.encode(sourcePath)}/${crop.left},${crop.top},${crop.right},${crop.bottom}/$keepMetadata"
}

@Composable
fun SnipNavHost(navController: NavHostController = rememberNavController()) {
    // 遷移ラムダは非 composable のため、モーションスキーマは composable 文脈でキャプチャする
    val motionScheme = MaterialTheme.motionScheme
    NavHost(
        navController = navController,
        startDestination = Routes.START,
        // 進む = 下層から右へ入る＋フェード、戻る = 上層が右へ退く＋フェード。
        enterTransition = {
            slideInHorizontally(
                animationSpec = motionScheme.defaultSpatialSpec(),
                initialOffsetX = { it },
            ) + fadeIn(animationSpec = motionScheme.fastEffectsSpec())
        },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = {
            slideOutHorizontally(
                animationSpec = motionScheme.defaultSpatialSpec(),
                targetOffsetX = { it },
            ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        },
        // predictive back も同じ向き
        predictivePopEnterTransition = { _ -> EnterTransition.None },
        predictivePopExitTransition = { _ ->
            slideOutHorizontally(
                animationSpec = motionScheme.defaultSpatialSpec(),
                targetOffsetX = { it },
            ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        },
    ) {
        composable(Routes.START) {
            StartRoute(
                onImageReady = { path -> navController.navigate(Routes.crop(path)) },
                onAbout = { navController.navigate(Routes.ABOUT) },
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CROP) { entry ->
            val sourcePath = entry.arguments?.getString("sourcePath").orEmpty()
            CropEditorRoute(
                sourcePath = sourcePath,
                onBack = { navController.popBackStack() },
                onPreview = { crop, keepMetadata ->
                    navController.navigate(Routes.cropPreview(sourcePath, crop, keepMetadata))
                },
            )
        }
        composable(Routes.CROP_PREVIEW) { entry ->
            val sourcePath = entry.arguments?.getString("sourcePath").orEmpty()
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
                    crop = crop,
                    keepMetadata = keepMetadata,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}