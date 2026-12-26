# shunti IME (custom) フォーク

上流 `shuntilettuce/Japanese-IME-for-HarmonyOS-next` の公開フォーク。
Mozkey Android の改修（分割レイアウト・左数字モード等）を、shunti既存機能を優先しながら適用する。
分割キーボード: 画面幅600dp超でフリック（中央3列を左右重複）とQWERTY（g・v重複）を左右に分け、中央ギャップ20%はデッドゾーン。既定ON、⚙メニューと設定画面で切替。優先順位はフローティング＞片手＞分割＞幅%寄せ。QWERTY・記号・絵文字は幅%寄せに対して常に全幅。GODAN・パレット・メニュー・音声は分割せず全幅。分割時はグライド無効（設定保持）。

- 作業ブランチ: `custom-20261226`
- applicationId: `com.shunti.japaneseime.android.custom`（公式版と共存。設定・学習は引き継がれない）
- アプリ名: shunti IME (custom)
- versionName: CIビルドで `1.4.0+<コミット7桁>`（設定画面「このアプリについて」で確認）
- 権限は上流どおり VIBRATE / RECORD_AUDIO のみ。インターネット権限なし。
- ライセンス: コード・モデル MIT、辞書全体 CC BY-SA 4.0（帰属・シェアアライク維持）。

## CI

`.github/workflows/android-apk.yml`: pushで unit-test → APK artifact。
リリース公開は手動実行（workflow_dispatch）のときだけ。

## 署名（固定debug鍵、Mozkey方式）

releaseビルドは、リポジトリ同梱の固定debug鍵 `android/app/debug.keystore`
（alias `androiddebugkey`、パスワードはdebug標準の `android`）で署名する。
CIのAPKをアンインストールなしで上書きインストールできる。

注意: この鍵は公開リポジトリに入っているため、第三者も同じ署名のAPKを作れる。
個人利用前提の方式であり、配布する場合は下記の正式鍵へ切り替えること
（切り替え時は署名が変わるため、一度アンインストールが必要になる）。

正式鍵を使う場合（secrets登録時はそちらが優先される）:

1. 鍵を生成する（手元PC、JDKの keytool）:

   ```
   keytool -genkeypair -v -keystore release.jks -alias shunti-custom -keyalg RSA -keysize 2048 -validity 10000
   ```

   パスワードを決め、鍵ファイル `release.jks` を安全な場所に控える（失うと上書き更新ができなくなる）。

2. GitHubフォークの Settings → Secrets and variables → Actions に登録する:
   - `ANDROID_KEYSTORE_BASE64`: `base64 -w0 release.jks` の出力
   - `ANDROID_KEYSTORE_PASSWORD`: ストアパスワード
   - `ANDROID_KEY_ALIAS`: `shunti-custom`
   - `ANDROID_KEY_PASSWORD`: キーパスワード

3. secrets 未登録の間は、上記の固定debug鍵で署名される。

ローカルで署名ビルドする場合は `android/keystore.properties`（gitignore済み）に
`storeFile` / `storePassword` / `keyAlias` / `keyPassword` を書く。
