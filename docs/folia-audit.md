# Folia 所有権監査

Paper の [Folia 対応ガイド](https://docs.papermc.io/paper/dev/folia-support/) と [Folia リージョンモデル](https://docs.papermc.io/folia/reference/overview/) に基づいて調べた経路を記録する。隣接チャンクが常に異なるリージョンを持つとは仮定しない。スケジューラーへの引き継ぎは、その時点の所有権を基準に行う。

| パッケージ | 確認・修正した経路 | 調査が残る範囲 |
|---|---|---|
| ルート | `QuickShop` の経済初期化、停止の受付停止、データベースとジャーナルの終了順、設定の非同期読取とグローバルリージョンでの反映 | 設定再読み込みで差し替わる全サービス、キャッシュの競合 |
| `api` | `EconomyTransaction` の同期 Vault 呼び出しと登録世代、ショップ API の契約 | 全公開イベントの外部アドオン実装、独自 Shop の事例 |
| `command` | `SubCommand_TradeStatus` の非同期 I/O、`SubCommand_CleanGhost` の投入間隔、価格・通貨操作の経済キュー | 一括管理コマンド、対象検索、全権限経路 |
| `database` | `SimpleDatabaseHelper#createShop` が所有スレッドで保存内容を確定し、SQL キューへスナップショットを渡す。無効な在庫を処理する前のファイルコピーは非同期 | MySQL と既存データの移行、全更新コールバック |
| `economy` | `EconomyDispatcher` の経路分岐と上限、`Economy_Vault` の API 契約検出と登録解除 | 個別プロバイダーによる実際の資産操作 |
| `integration` | 保護 API は既知の所有条件で呼ぶ。拒否の扱いを確認 | 複数リージョンで使える保護 API の個別確認 |
| `listener` | 看板の貼り付き先を座標から検索し、削除・取引画面の在庫読取をショップ側へ送る | 主にチャンク・ワールド・プラグインの無効化イベントと外部経由のイベント |
| `shop` / `shop.trade` | 看板の生成・更新・撤去、看板確認中のショップ座標予約、受け取り先の決済前確認、オンライン所有者のエンダーチェストを EntityScheduler で操作 | 別リージョンを含むエンダーチェストの実操作、オフライン所有者、長時間・異常停止時の競合 |
| `ui` | 既存のセッション照合、Paper 画面操作・NegiLib 選択の構造、起動時初期化 | 実クライアント、移動・切断・稼働中無効化 |
| `watcher` | 維持費を共通の決済キューに送る | 定期処理の全経路と負荷時の動作 |
| `chat`、`eventmanager`、`javaw`、`localization`、`permission`、`util` | 変更した経路からの呼び出しを部分的に確認 | パッケージ全体の監査は未完了 |

ソース上の契約を確認した結果と、実際のサーバー・クライアントで操作した結果は別々に記録する。起動試験の構成は [フォークの状況](fork-status.md)、公開 API の呼び出し条件は [API のスレッド契約](api-threading.md) に示す。
