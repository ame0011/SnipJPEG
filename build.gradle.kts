// Top-level build file
//
// 注: AGP 9 以降は「built-in Kotlin」がデフォルト有効のため、
// org.jetbrains.kotlin.android プラグインの適用は不要。
// Compose Compiler プラグイン (org.jetbrains.kotlin.plugin.compose) を
// 宣言しているため、Kotlin Gradle Plugin (KGP) は自動的に 2.5.0 へアラインされる。
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}
