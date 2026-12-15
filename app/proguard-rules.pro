# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# JNI: libsnipjpeg が Java_com_amesingularity_snipjpeg_jni_NativeBridge_* で
# 名前解決するため、クラス名と native メソッド名を維持する。
-keep class com.amesingularity.snipjpeg.jni.NativeBridge {
    native <methods>;
}
