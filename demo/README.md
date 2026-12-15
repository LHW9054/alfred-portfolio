# 🎬 Alfred デモ

架空データで動く Alfred のデモ環境です。画面はすべて日本語です。

| | |
|---|---|
| サーバー | ポート **8200** |
| DB | **`alfred_demo`**（専用アカウント `alfred_demo` はこのDBだけ操作可能） |
| iPhone アプリ | **Alfred Demo**（`local.alfred.demo`、日本語固定、ロックは初期オフ） |
| メール・月末バックアップ | オフ |

## 使い方

```bash
./demo.sh setup    # 最初に1回だけ（MySQL の root パスワードを1回聞く・保存しない）
./demo.sh start    # デモサーバー起動 → http://localhost:8200
./demo.sh iphone   # iPhone に「Alfred Demo」をインストール（ケーブル接続・ロック解除）
./demo.sh reset    # 初期状態へ戻す
./demo.sh stop     # 停止
./demo.sh status   # 動いているか
```

- `iphone` は Xcode・XcodeGen と Apple ID（無料アカウント可）が必要です。サーバーの宛先は自動で `http://<このMacの名前>.local:8200` になります。署名チームは `ios/Local.xcconfig`（Git 管理外）の `DEVELOPMENT_TEAM` に書いてください
- iPhone と Mac は同じネットワークに置きます（社外では iPhone のインターネット共有に Mac をつなぐのが確実）

## 中身

| ファイル | 内容 |
|---|---|
| `demo.sh` | セットアップ・起動・停止・リセット・iPhone インストール |
| `make-data.py` | 架空データの作成（家計簿・財布・固定費・習慣・柔術・体重・カウントダウン）。localhost 以外・本番用ポート（8100）には送らない |
| `i18n/ja_app.py` · `make-strings.py` | iPhone アプリの日本語翻訳表 → `Localizable.strings` |
| `ios/project.yml` | デモアプリの XcodeGen 設定（iPhone アプリのみ） |

自動で作られるもの（`demo.env`・`local-data/`・`logs/`・`app.jar`・`ios/gen/`）は Git 管理外です。

## メモ

- 金額・記録はすべて架空です。乱数の種を固定しているので、作り直しても同じ値になります（日付だけ今日基準）
- Web 画面の日本語は `src/main/resources/static/js/i18n-ja.js`（翻訳表）と `i18n.js`（ポート 8200 のときだけ動く）
- Excel 出力ファイルの中身は韓国語のままです
