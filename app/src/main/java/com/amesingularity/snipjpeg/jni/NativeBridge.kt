package com.amesingularity.snipjpeg.jni

/**
 * libjpeg-turbo への JNI ブリッジ。
 * クロップは DCT 係数のコピーによるロスレス変換（再圧縮なし）。
 */
object NativeBridge {

    init {
        System.loadLibrary("snipjpeg")
    }

    /**
     * JPEG ヘッダ情報を読む。
     *
     * @return `[width, height, iMCU幅px, iMCU高さpx, progressive(0/1), orientation(1..8), lossless(0/1), 係数メモリ推定MB]`。
     *         読み出し失敗時（JPEGでない・ファイル読み込み不可など）は null。
     */
    external fun readInfo(path: String): IntArray?

    /**
     * ロスレス切り抜き（ソースピクセル空間）。
     * 出力は常にプログレッシブ JPEG（DCT 係数はそのまま保持されロスレス）。
     *
     * @param x,y,width,height ソースピクセル座標・サイズ（iMCU整列であること）
     * @param keepMetadata true なら全メタデータ（EXIF / ICC / XMP / COM 等）を保持
     *         する（EXIF は出力サイズへの寸法書き換えとサムネイル除去を行う）。
     *         false なら収集したメタデータセグメントをすべて破棄する。
     * @return 0 = 成功、それ以外 = 失敗
     */
    external fun crop(
        srcPath: String,
        dstPath: String,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        keepMetadata: Boolean,
    ): Int
}
