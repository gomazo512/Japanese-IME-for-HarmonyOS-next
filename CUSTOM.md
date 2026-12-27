# shunti IME (custom) フォーク

上流 `shuntilettuce/Japanese-IME-for-HarmonyOS-next` の公開フォーク。
Mozkey Android の改修（分割レイアウト・左数字モード等）を、shunti既存機能を優先しながら適用する。
分割キーボード: 画面幅600dp超でフリック（中央3列を左右重複）とQWERTY（g・v重複）を左右に分け、中央ギャップ20%はデッドゾーン。既定ON、⚙メニューと設定画面で切替。優先順位はフローティング＞片手＞分割＞幅%寄せ。QWERTY・記号・絵文字は幅%寄せに対して常に全幅。GODAN・パレット・メニュー・音声は分割せず全幅。分割時はグライド無効（設定保持）。
左数字モード: 分割かなフリックの右ブロック下段左端「↔」（入力中は゛に戻る）で切替。左3列が数字パッド表（フリック記号・括弧含む）に差し替わり、右ブロックはかなのまま。左ブロック入力は未確定化され、右のかなと同じ1つの未確定としてたまる（数値・パスワード・TYPE_NULL欄では直接確定）。状態はセッション内のみで、モード・フィールド・パレット・分割OFFを跨いで維持し、kanaLayout変更でリセット。左数字有効時はあA1が かな⇔英字 の2状態だけになる。記号・絵文字は既存の「記号」キー→パレット、括弧は数字表のフリック＋自動組入を使う。
取消キー: 直前の確定は、確定文字を消すだけでなく読みを未確定へ復元する（Mozkeyの確定取り消しと同じ型。学習の取消も維持、文脈も確定前に戻る）。復元した未確定が手付かずのまま再度押すと、その未確定を捨てて前の操作へ遡る。読みの無い確定（記号・貼り付け・英字直接入力・部分確定）とprivate欄の確定は従来どおり削除のみ。削除・カーソル移動の取消は現行どおり。
サイズ調整: 高さ・幅・位置・分割ギャップ・フローティング位置はカバー画面（600dp以下）とメイン画面（601dp以上）で別々に記憶する（固有値が無ければ従来の共通値から始まる）。分割ギャップは全幅の10〜35%（既定20%）で、QWERTY下段の空白が差分連動する。⚙メニューの「サイズ調整」で候補帯の上に調整バー（分割ON/OFF・幅・高さ・完了）を出し、ドラッグで即時プレビュー、離した時点で画面別に自動保存する。幅ハンドルは分割時=中央幅、非分割時=幅%（60〜100%）、片手中=片手幅（60〜100%、既定80%、画面別記憶）、フローティング中=フローティング幅（60〜100%、既定72%、画面別記憶）、QWERTY・記号・絵文字は無効（全幅表示）。広い画面で片手・フローティングに分割が抑えられているときに調整バー（と⚙メニュー）の分割ボタンを押すと、片手・フローティングを解除して分割を効かせる（分割が効いているときに押すとOFF、狭い画面では設定の反転のみ）。高さは80〜130%で全モード調整可能。設定画面のスライダーは開いている画面の値を編集する。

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
