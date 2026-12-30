# JPEGばさみ

JPEG画像をロスレス(無劣化)で切り抜きできるアプリです。

## なぜ？

JPEG画像は保存するたびに画質が劣化してしまいます[^1]。  
このアプリでは[libjpeg-turbo](https://libjpeg-turbo.org/)のjpegtranを使い、JPEG画像をデコードせずにiMCU単位で直接編集することでロスレスで切り抜くことを可能としています。  
コマンドラインアプリ `jpegtran` と似ています。

[^1]: [Generation loss - Wikipedia](https://en.wikipedia.org/wiki/Generation_loss)

ただし切り抜き以外の編集は不可であること、また基本的に8の倍数のピクセルでしか切り抜けないという制限があります。  
(小さな画像以外ではそこまで問題になりにくいです)

## ColorOS 17の予測戻るの不具合

OnePlus 15などのColorOS 17搭載端末ではpredictive backが発動しないバグがあります。  
これはDecorViewの添付時に予測戻るの進捗イベントが届かない場合があるのが原因です。  
暫定的な回避策として `MainActivity` の `onAttachedToWindow()` でウィンドウのレイアウト属性を再適用しています。  
([KettuAI/android #963](https://github.com/KettuAI/android/issues/963)が参考になりました、ありがとうございます)

## クレジット

このアプリは[libjpeg-turbo](https://libjpeg-turbo.org/)(v3.2.1)を利用しています。  
This software is based in part on the work of the Independent JPEG Group.  
libjpeg-turbo は IJG License および Modified (3-clause) BSD License の下で提供されており、ライセンス全文はアプリ内の「サードパーティライセンス」画面から確認できます。

UIデザインに[ImageToolbox](https://github.com/T8RIN/ImageToolbox)を参考にさせていただきました。

## リリース自動化

Axion Release Pluginを使い、Gitタグ `v<version>` をVersionの基準としています。

- 現在のVersionを表示: `./gradlew currentVersion`
- リリース: `./gradlew release`
  - `chore(release): <version>` のコミットと `v<version>` タグをローカルに作成します。
  - remoteへのpushは行いません。

Windowsでは `mise run currentVersion`、`mise run scmRelease`でも実行できます。
