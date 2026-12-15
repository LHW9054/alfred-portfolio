# Alfred — 毎日の「お金・習慣・運動」をひとつにまとめたライフアシスタント

> 個人開発のポートフォリオです。企画・設計・実装・1か月のテスト運用まで一人で担当しました。
> このリポジトリの画面・数値・記録はすべて **架空のデモデータ** です。

<p>
  <img src="screenshots/1-home.png" width="200" alt="ホーム">
  <img src="screenshots/2-wallet.png" width="200" alt="財布">
  <img src="screenshots/3-assets.png" width="200" alt="資産">
  <img src="screenshots/4-sport.png" width="200" alt="運動">
</p>

## なぜ作ったか

- 日本で働きながら **円とウォンの2つの通貨** で生活費・貯金を管理していた
- 家計簿・習慣・運動のアプリがバラバラで、毎日続かなかった
- 「開いて3秒で今日の状況がわかり、10秒で記録できる」ものが欲しかった

## 主な機能

| | 内容 |
|---|---|
| 🏠 ホーム | カウントダウン・今日のおこづかい・運動・禁煙/禁酒の継続日数を **スクロールなしの1画面** に |
| 💴 財布 | 支出を **金額 → 支払い方法 → カテゴリ の3タップ** で記録。**レシート撮影で自動入力**（端末内の文字認識、外部APIなし） |
| 📋 固定費 | 給料・光熱費・サブスクのチェック、カード代の引き落とし予定と明細の差額 |
| 📊 資産・家計簿 | 円の貯金とウォンの積立を分けて管理、月別・年間の家計簿表、グラフ付きExcel出力 |
| 🥋 運動 | 柔術の練習記録（クラス・スパーリング・技）、体重の推移と目標 |
| 🔔 通知 | 通知を長押しして **アプリを開かずに回答**（体重入力・行った/休み など） |
| ⌚ 他の端末 | Apple Watch、Macのデスクトップウィジェット、Macアプリ |

## 技術スタック

| 区分 | 技術 |
|---|---|
| サーバー | Java 17 · Spring Boot 4 · JdbcTemplate · JUnit 5 |
| DB | MySQL（ローカル専用・アプリ専用アカウント） |
| Web | HTML · Vanilla JS · CSS（ビルドツールなし）· IndexedDB · Service Worker |
| iOS | Swift · SwiftUI · WidgetKit · watchOS · Vision · LocalAuthentication |
| その他 | Apache POI（Excel）· XcodeGen · Maven |

```
 iPhone (SwiftUI) ─┐
 Apple Watch ──────┤  同一ネットワーク内の HTTP（アクセスキー必須）
 Mac アプリ/ブラウザ ┘            │
                                 ▼
                  Spring Boot ── JDBC ──▶ MySQL
```

## 設計で工夫したこと

**1. オフラインファースト同期**
端末に先に保存（Outbox）→ サーバーへ送信 → 成功したら削除。全テーブルに `id`・`updated_at`・`deleted` を持たせ、後の変更が勝つ（LWW）方式。書き込めるテーブル・列はサーバー側の **ホワイトリスト**（`SyncRegistry`）で制限し、SQL はすべてバインド変数。

**2. 「今日のおこづかい」の自動計算**（`WalletService`）
今月の残りのおこづかい ÷ 残り日数。給料日前は手元のお金で割った小さい方を採用し、固定費・カード代の引き落とし予定や生活費口座の不足分も考慮。シナリオテストで検証（`WalletScenarioTest`）。

**3. セキュリティ**
アプリは Face ID / パスコードでロック、アプリ切り替え画面では内容をぼかし、端末内ファイルは保護クラスで暗号化。サーバーはアクセスキーがないと 401、失敗が続くと一定時間ブロック、キー比較は時間差の出ない方式。秘密情報は Git 管理外の設定ファイルだけに置く。

**4. 実運用からの改善**
1か月間、毎日使いながらアプリ内フィードバックと利用ログ（金額・内容は記録しない）を集めて改善。例：メニュー5つ → 3つ、支出入力を3タップに、使わない機能（睡眠・勉強記録など）は削除。

**5. 1つのコードで2言語**
画面は韓国語で書き、このデモだけ翻訳表（Web：`i18n-ja.js`、iOS：`Localizable.strings`）をかぶせて日本語で表示。

## デモの動かし方（macOS）

必要なもの：Java 17+、MySQL、（iPhone アプリは Xcode + XcodeGen）

```bash
cd demo
./demo.sh setup    # デモ専用DB・アカウントを作成（MySQL の root パスワードを1回だけ聞く・保存しない）
./demo.sh start    # http://localhost:8200 （架空データを自動投入）
./demo.sh iphone   # iPhone に「Alfred Demo」をインストール（任意）
./demo.sh reset    # 初期状態に戻す
```

詳しくは [demo/README.md](demo/README.md)。

## フォルダ構成

```
src/main/java/com/alfred/   サーバー（money · bjj · body · habit · schedule · sync · security …）
src/main/resources/static/  Web 画面（PWA）
src/test/                   ユニットテスト
ios/                        iPhone · Watch · Mac アプリ / ウィジェット
demo/                       デモ用スクリプト・架空データ・日本語翻訳
```

---
コードやドキュメントのコメントは主に韓国語です。
