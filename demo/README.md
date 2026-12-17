# 🎬 Alfred デモ

**日本語** · [한국어](README.ko.md)

架空データで動く Alfred のデモ環境です。画面は日本語と韓国語を切り替えられます。

| | |
|---|---|
| サーバー | ポート **8200** |
| DB | **`alfred_demo`** （専用アカウントはこのDBだけ操作可能） |
| iPhone | **Alfred Demo** （ウィジェット付き、ロックは初期オフ、言語は iPhone の設定に合わせる） |
| メール・自動バックアップ | オフ |

## 使い方

```bash
./demo.sh setup      # 最初に1回だけ（MySQL の root パスワードを1回聞く・保存しない）
./demo.sh start      # サーバー起動 → http://localhost:8200
./demo.sh simulator  # iPhone シミュレーターで開く
./demo.sh iphone     # iPhone にインストール（ケーブル接続・ロック解除）
./demo.sh reset      # 初期状態へ戻す
./demo.sh stop       # 停止
./demo.sh status     # 動いているか
```

- Web の言語：右上の **한 / 日**、またはアドレスの最後に `?lang=ja` · `?lang=ko`
- `iphone` には Xcode・XcodeGen と Apple ID（無料可）が必要。署名チームは `ios/Local.xcconfig`（Git 管理外）の `DEVELOPMENT_TEAM` に書く
- iPhone と Mac は同じネットワークに置く

## 中身

| ファイル | 内容 |
|---|---|
| `demo.sh` | セットアップ・起動・停止・リセット・iPhone |
| `make-data.py` | 架空データの作成。localhost 以外には送らない |
| `i18n/ja_app.py` · `make-strings.py` | iPhone アプリの翻訳表 → `Localizable.strings` |
| `ios/project.yml` | デモアプリの XcodeGen 設定 |

## メモ

- 金額・記録はすべて架空です。乱数の種を固定しているので、作り直しても同じ値になります（日付だけ今日基準）
- iPhone アプリを韓国語で使う場合も、架空データの名前（「通信費」など）は日本語のまま表示されます
- Excel 出力ファイルの中身は韓国語です
