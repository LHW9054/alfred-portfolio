<div align="center">

<img src="screenshots/ja/hero.png" width="100%" alt="Alfred">

<img src="https://img.shields.io/badge/Java%2017-E76F00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17"> <img src="https://img.shields.io/badge/Spring%20Boot%204-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 4"> <img src="https://img.shields.io/badge/MySQL-4479A1?style=for-the-badge&logo=mysql&logoColor=white" alt="MySQL"> <img src="https://img.shields.io/badge/Swift-F05138?style=for-the-badge&logo=swift&logoColor=white" alt="Swift"> <img src="https://img.shields.io/badge/SwiftUI-0A84FF?style=for-the-badge&logo=apple&logoColor=white" alt="SwiftUI"> <img src="https://img.shields.io/badge/Vanilla%20JS-F0B400?style=for-the-badge&logo=javascript&logoColor=white" alt="Vanilla JS"> <img src="https://img.shields.io/badge/PWA-5A0FC8?style=for-the-badge&logo=pwa&logoColor=white" alt="PWA">

**日本語** · [한국어](README.ko.md)

</div>

> 個人開発のポートフォリオです。企画・設計・実装・1か月のテスト運用まで一人で担当しました。<br>画面の数値・記録はすべて **架空のデモデータ** です。

## 📱 画面

<table><tr><td align="center"><img src="screenshots/ja/app-home.png" width="150" alt="ホーム"><br><sub>ホーム</sub></td><td align="center"><img src="screenshots/ja/app-wallet.png" width="150" alt="財布"><br><sub>財布</sub></td><td align="center"><img src="screenshots/ja/app-ledger.png" width="150" alt="固定費"><br><sub>固定費</sub></td><td align="center"><img src="screenshots/ja/app-assets.png" width="150" alt="資産"><br><sub>資産</sub></td><td align="center"><img src="screenshots/ja/app-bjj.png" width="150" alt="柔術"><br><sub>柔術</sub></td><td align="center"><img src="screenshots/ja/app-more.png" width="150" alt="もっと"><br><sub>もっと</sub></td></tr></table>

<table><tr>
<td width="50%"><img src="screenshots/ja/web-insights.png" alt="分析"><br><sub>📊 分析 — 半年の習慣・支出の見通し・レベル</sub></td>
<td width="50%"><img src="screenshots/ja/web-study.png" alt="勉強"><br><sub>📚 勉強 — 科目カレンダー・単語カード</sub></td>
</tr></table>

## 💡 なぜ作ったか

- 日本で働きながら **円とウォンの2つの通貨** で生活費・貯金を管理していた
- 家計簿・習慣・運動・勉強のアプリがバラバラで、毎日続かなかった
- 「開いて3秒で今日の状況がわかり、10秒で記録できる」ものが欲しかった

## ✨ 主な機能

| | 内容 |
|---|---|
| 🏠 **ホーム** | 今日のおこづかい・カウントダウン・6つの習慣・体重・勉強を1画面に。全部達成で紙吹雪 |
| 💳 **財布** | 支出を **金額 → 支払い方法 → カテゴリ の3タップ** で記録。**レシート撮影で自動入力**（端末内の文字認識） |
| 📋 **固定費** | 給料・光熱費・サブスクのチェック、カード代の予定と明細の差額、予定外の支出とおこづかいの自動計算 |
| 💴 **資産・家計簿** | 円とウォンを分けて管理、月別・年間の表、**グラフ付きExcel** |
| 🥋 **柔術** | 練習記録・週のテーマ・**記録から選ぶおすすめドリル**・**Wordレポート** |
| ⚖️ **体重** | グラフ・BMI・食事の記録・目標に届く日の予測 |
| 📚 **勉強** | 科目カレンダー・連続日数・試験のカウントダウン・単語カード |
| 🗓️ **予定** | 月カレンダー、カレンダーアプリから購読できる **iCal** |
| 📊 **分析** | 習慣ヒートマップ・支出の見通し・曜日別・睡眠・レベルとバッジ |
| 🔎 **全体検索** | どの画面でも **⌘K** |
| 🗄 **DBビューア** | 保存されている表をそのまま表示（読み取り専用） |
| 🔔 **通知** | 通知を長押しして **アプリを開かずに回答**（体重・支出・行った/休み） |
| ⌚ **ほかの端末** | Apple Watch、iPhone・Macのウィジェット、Macアプリ、ブラウザ（PWA） |
| 🌏 **2言語・明るさ** | 日本語 / 韓国語、ダーク / ライトをワンタップで切り替え |

## 🏗️ 構成

```mermaid
flowchart LR
  subgraph Client["端末（先に端末へ保存）"]
    A["📱 iPhone<br/>SwiftUI"]
    B["⌚ Apple Watch"]
    C["💻 Mac · ブラウザ<br/>PWA"]
  end
  subgraph Server["☕ Spring Boot"]
    F["🔐 AccessFilter"] --> S["🔄 SyncService<br/>ホワイトリスト"]
    F --> W["💴 WalletService<br/>おこづかい計算"]
    F --> I["📊 InsightService<br/>分析・予測"]
  end
  A & B & C -- "Outbox → HTTP" --> F
  S & W & I --> D[("🐬 MySQL")]
  W --> X["📗 Excel · 📘 Word · 🗓️ iCal"]
```

## 🛠️ 設計で工夫したこと

<details open><summary><b>1. オフラインファースト同期</b></summary>

```mermaid
sequenceDiagram
  participant U as 端末
  participant O as Outbox
  participant S as サーバー
  U->>O: 記録（圏外でもOK）
  O->>S: つながった時に送信
  S->>S: updated_at を比べて新しい方を残す
  S-->>O: 適用した件数
  O-->>U: 送れた分だけ消す
```

全テーブルに `id`・`updated_at`・`deleted` を持たせ、後の変更が勝つ（LWW）方式。書き込めるテーブル・列は **ホワイトリスト**（`SyncRegistry`）で制限し、SQL はすべてバインド変数。
</details>

<details><summary><b>2. 「今日のおこづかい」の自動計算</b> — <code>WalletService</code></summary>

今月の残りのおこづかい ÷ 残り日数。給料日前は手元のお金で割った小さい方を採用し、固定費・カード代の予定や生活費口座の不足分も考慮。シナリオテスト（`WalletScenarioTest`）で検証。
</details>

<details><summary><b>3. 外部サービスなしの分析と提案</b> — <code>InsightService</code> · <code>DrillService</code></summary>

体重は最小二乗法の直線で目標日を計算し、根拠が弱い時は予測を出さない。ドリルは直近4週間の練習記録を数えて一番少ないテーマから選ぶ。どちらも純粋関数に分けてテスト。
</details>

<details><summary><b>4. セキュリティ</b></summary>

アプリは Face ID / パスコードでロック、切り替え画面をぼかし、端末内ファイルは保護クラスで暗号化。サーバーはアクセスキーがないと 401、失敗が続くと一定時間ブロック、キー比較は時間差の出ない方式。秘密情報は Git 管理外。
</details>

<details><summary><b>5. 実運用からの改善</b></summary>

1か月間、毎日使いながらフィードバックと利用ログ（金額・内容は記録しない）を集めて改善。普段使いの版ではメニューを3つまで減らし、使わない機能は外した。**このリポジトリには、外したものも含めて全機能を収録。**
</details>

## 🚀 動かし方（macOS）

必要なもの：Java 17+、MySQL（iPhone アプリは Xcode + XcodeGen）

```bash
cd demo
./demo.sh setup      # デモ専用DB・アカウントを作成（MySQL の root パスワードを1回だけ聞く・保存しない）
./demo.sh start      # http://localhost:8200 （架空データを自動投入）
./demo.sh simulator  # iPhone シミュレーターで「Alfred Demo」を開く
./demo.sh iphone     # iPhone にインストール（任意）
```

詳しくは [demo/README.md](demo/README.md)。テストは `./mvnw test`。

## 📂 フォルダ構成

```
src/main/java/com/alfred/   サーバー (money · bjj · body · habit · study · insight · schedule · sync · security …)
src/main/resources/static/  Web 画面 (PWA)
src/test/                   ユニットテスト
ios/                        iPhone · Watch · Mac アプリ / ウィジェット
demo/                       デモ用スクリプト・架空データ・翻訳
```

---
<sub>コード内のコメントは主に韓国語です。</sub>
