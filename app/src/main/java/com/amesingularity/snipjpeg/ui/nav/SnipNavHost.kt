package com.amesingularity.snipjpeg.ui.nav

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.amesingularity.snipjpeg.ui.about.AboutScreen
import com.amesingularity.snipjpeg.ui.crop.CropEditorRoute
import com.amesingularity.snipjpeg.ui.screen.StartRoute

/** ナビゲーションルートの定義。 */
object Routes {
    const val START = "start"
    const val CROP = "crop/{sourcePath}"
    const val ABOUT = "about"

    /** キャッシュパスは "/" を含むため、ルート埋め込み前に URL エンコードする。 */
    fun crop(sourcePath: String) = "crop/${Uri.encode(sourcePath)}"
}

@Composable
fun SnipNavHost(navController: NavHostController = rememberNavController()) {
    NavHost(
        navController = navController,
        startDestination = Routes.START,
        // Android 標準の横スライド：進む = 下層から右へ入る、戻る = 上層が右へ退く。
        // 下層は静的（システム標準の predictive back 挙動に準拠）。
        enterTransition = { slideInHorizontally() },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { slideOutHorizontally() },
        // predictive back はジェスチャー progress に応じてトランジションが
        // 比例再生されるため、full-width スライドを返せば指に追従する。
        predictivePopEnterTransition = { _ -> EnterTransition.None },
        predictivePopExitTransition = { _ -> slideOutHorizontally() },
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
            // ナビゲーションライブラリが既にデコード済みの場合でも、明示デコードは冪等
            // （1 回デコード後は % が残らないため二重デコードしても無害）。
            val sourcePath = remember(entry) {
                Uri.decode(entry.arguments?.getString("sourcePath").orEmpty())
            }
            CropEditorRoute(sourcePath = sourcePath, onBack = { navController.popBackStack() })
        }
    }
}