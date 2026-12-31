# s700self

Stripe Reader S700（Apps on Devices）で動くセルフレジです。
C109で頒布する『Stripe Reader S700で動く！？自作POS入門　セルフレジ編』（くらふとらぼ）のサンプルアプリです。

| ディレクトリ | 内容 |
|---|---|
| `android/` | S700で動くアプリ（Kotlin、Jetpack Compose） |
| `server/` | レジ用サーバー（Go）。Stripeの接続トークンの発行、レシートの印刷、釣銭機の操作の中継 |

本書の執筆時点のコードです。Stripeの公式のサンプルではありません。

## 使う前に

- **レジ用サーバーのAPIには認証がありません。** 信頼できる店内LANの中だけで動かし、インターネットには公開しないでください。アプリとの通信も暗号化していません。
- **スタッフメニューのPINの初期値は`0000`です。** 使い始める前に、スタッフメニューの「店舗情報・PIN」で変更してください。
- **自動釣銭機APIは公開していません。** 釣銭機がなくても、カード決済は試せます。
- カードの返金に使うStripe Terminal SDKの`confirmRefund`は、執筆時点ではプライベートプレビューです。有効になっていないアカウントでは返金できません。
- まずStripeのサンドボックスのキー（`sk_test_`で始まるもの）で試してください。シークレットキーはコミットしないでください。

## レジ用サーバーを動かす

Go 1.27以降が必要です。

```sh
cd server
export DATA_DIR=data EXPORT_DIR=data/exports
STRIPE_SECRET_KEY=sk_test_... go run ./cmd/s700self-server
```

`DATA_DIR`と`EXPORT_DIR`を指定しないと`/data`に保存しようとするため、macOSなどではプリンターの選択や書き出しを保存できません。

| 環境変数 | 既定 | 内容 |
|---|---|---|
| `STRIPE_SECRET_KEY` | （必須） | Stripeのシークレットキー |
| `LISTEN_ADDR` | `:8000` | 待ち受けるアドレス |
| `PRINTER_DEVICE` | | USBのレシートプリンターを使う場合だけ指定（`/dev/usb/lp0`など）。LANのプリンターはアプリの「接続先」で選び、選ぶとそちらを優先 |
| `DATA_DIR` | `/data` | アプリで選んだプリンターの保存先 |
| `EXPORT_DIR` | `/data/exports` | 書き出した商品と取引の保存先 |
| `MDNS_NAME` | ホスト名 | mDNS（`_s700self._tcp`）で知らせる名前 |
| `GLORY_API_URL` | `http://glory-api:8080` | 自動釣銭機APIのURL |
| `GLORY_DEVICE_ID` | `main` | 自動釣銭機APIでの釣銭機のID |

本書の4.5.2で触れているDocker Composeの構成は、非公開の自動釣銭機APIを使うため、このリポジトリには含めていません。上のコマンドで、レジ用サーバーだけを動かしてください。

## アプリを動かす

JDK 21、Android SDK、開発用のS700（DevKit）が必要です。

```sh
cd android
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

使うレジ用サーバーとレシートプリンター、レシートの用紙幅（58mmか80mm）は、スタッフメニューの「接続先」で選びます。スタッフメニューは、画面の店舗名を10回タップし、PINを入力して開きます。

## テスト

```sh
(cd server && go test ./...)
(cd android && ./gradlew test)
```

## ライセンス

[MIT License](LICENSE)です。
同梱しているフォントのInter Tightには、[SIL Open Font License 1.1](android/licenses/InterTight-OFL.txt)が適用されます。
