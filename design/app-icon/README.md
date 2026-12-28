# アプリアイコン 元本

アプリアイコンのデザイン元本（source of truth）。
`app/src/main/res/` 配下のアイコン類は、すべて `SnipJPEG-logo.svg` から生成している。
生成物は直接編集せず、デザインを変える際はこの SVG から再生成（regen）すること
（下記の monochrome 修正のみ、生成後の手作業が必要）。

## ファイル

- `SnipJPEG-logo.svg` — ロゴ元本。256×256。青角丸背景（`#2966B6`, rx=56）＋白い剪刀。

## ランチャーアイコンの生成

1. Android Studio で `app/src/main/res/` を右クリック → **New → Image Asset**。
2. **Icon Type** で **Launcher Icons (Adaptive and Legacy)** を選択。
3. **Foreground Layer** タブで **Asset Type** を **Image** にし、`SnipJPEG-logo.svg` を指定。
4. **Resize**（前景の縮小率）を **60%** にする。
   - アダプティブアイコンは 108×108dp だが、ランチャーがマスク（円・スクウェアなど）を
     適用するため外周が切り取られる。100% のままだとデザインがセーフゾーンから
     **はみ出して切れる**ので、**60% に縮小してはみ出さないようにしている**。
     （生成された `ic_launcher_foreground.xml` は `scaleX="0.6"` になる）
5. **Background Layer** タブで **Asset Type** を **Color** にし、`#2966B6` を設定。
6. **Monochrome Layer** タブで、前景と同じ SVG を指定する（またはデフォルトの前景の再利用を維持する）。
7. **Options** タブを確認 → **Next** → **Finish** で以下を生成:
   - `drawable/ic_launcher_foreground.xml`（前景ベクター）
   - `drawable/ic_launcher_monochrome.xml`（テーマアイコン用）
   - `values/ic_launcher_background.xml`（背景色）
   - `mipmap-anydpi-v26/ic_launcher.xml` / `ic_launcher_round.xml`（アダプティブアイコン）
   - `mipmap-*/ic_launcher.webp` / `ic_launcher_round.webp`（旧版・各密度）

## ⚠️ 生成後の必須修正: monochrome 層

SVG に背景（青角丸）が含まれているため、生成される `ic_launcher_monochrome.xml` にも
**背景が残る**。monochrome 層は Android 13+ のテーマアイコンで「不透明ピクセルを
単色で彩色」して使うため、背景入りだと剪刀が埋もれて**ベタ塗りの四角**になる。

→ **`ic_launcher_monochrome.xml` から背景の角丸 `<path>`（`fillColor="#2966B6"`）を
削除し、剪刀のシルエットのみ残すこと。**

## アプリ内ハサミ（`ic_scissors.xml`）

About / StartScreen / SavingOverlay で使用。前景（`ic_launcher_foreground`）の剪刀パス
（256 座標系）を group 変換で 24dp アイコン（Glyph 約 84%）に正規化したもの。
デザインを変更したら、ランチャーとあわせて更新すること。