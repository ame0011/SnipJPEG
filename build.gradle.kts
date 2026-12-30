import pl.allegro.tech.build.axion.release.domain.preRelease

// Top-level build file
//
// 注: AGP 9 以降は「built-in Kotlin」がデフォルト有効のため、
// org.jetbrains.kotlin.android プラグインの適用は不要。
// Compose Compiler プラグイン (org.jetbrains.kotlin.plugin.compose) を
// 宣言しているため、Kotlin Gradle Plugin (KGP) は自動的に 2.5.0 へアラインされる。
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.axionRelease)
}

// GitタグをVersionの基準とし、ローカルのリリースコミットとタグを作成する。
// remoteとの通信は行わない。
scmVersion {
    localOnly.set(true)
    repository {
        type.set("git")
        directory.set(rootProject.projectDir.absolutePath)
    }
    tag {
        prefix.set("v")
        versionSeparator.set("")
    }
    versionCreator("simple")
    versionIncrementer("incrementPatch")
    hooks {
        preRelease {
            commit { version, position -> "chore(release): $version" }
        }
    }
    checks {
        aheadOfRemote.set(false)
    }
}

version = scmVersion.version
allprojects {
    project.version = rootProject.version
}
