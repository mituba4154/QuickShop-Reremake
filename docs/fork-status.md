# Fork status / フォークの状況

This repository is a further fork of [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake). The README keeps the upstream description. This page records what differs in this fork, how it was verified, and what remains unverified.

本リポジトリは [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake) をさらにフォークした派生プロジェクトである。README は上流の説明を維持する。このページには、本フォークで異なる点、確認した内容、未確認の事項を記録する。

## 対応範囲とビルド

| 項目 | 状況 |
|---|---|
| Minecraft | Paper 1.20.1〜26.3 を対象とする。Folia は 26.3 が対応目標。範囲外のバージョンでは警告を出す |
| サーバー API | Paper 公式 API の EntityScheduler、RegionScheduler、GlobalRegionScheduler、AsyncScheduler を使用する。Folia で FCR は不要 |
| UI | NegiLib は `softdepend`。互換サービスによる描画が利用可能なら NegiLib UI を開く。その他の構成では Paper Inventory API の画面を開く |
| 商品表示 | PacketEvents が利用できる場合は仮想表示を選べる。PacketEvents がなければ実アイテムで表示する |
| 経済 | ショップ取引には QuickShop が利用できる経済プロバイダーが必要 |
| ビルド | JDK 25、Maven、Kotlin。QuickShop のクラスは Java 17 バイトコード |

リージョン・プレイヤーの所有権の確認には Paper API の `Bukkit.isOwnedByCurrentRegion` を使う。Folia のグローバルリージョンは、個別リージョンやプレイヤーの操作を所有しない。[Paper・Folia 用のスケジューラー](https://docs.papermc.io/paper/dev/folia-support/) · [Folia のリージョンモデル](https://docs.papermc.io/folia/reference/overview/)

```bash
mvn clean package
```

JAR は `target/QuickShop.jar` に生成される。Maven は [公開 NegiLib API 1.22](https://mituba4154.github.io/NegiLib-API/) を `provided` 依存として解決する。NegiLib API と Runtime を配布 JAR に含めない。旧 MockBukkit 1.19 を使う既存3テストは `legacy-mockbukkit-tests` プロファイルに分離した。Paper 26.3 API と実行時に互換性がないためである。旧テストも実行するコマンドは `mvn -Plegacy-mockbukkit-tests clean package` で、現在の API との不一致はこのプロファイルに残る。CI は同じ標準ビルドを行い、記述子、NegiLib の同梱有無、サーバー内部実装への参照を確認する。

## ショップ画面

ショップを作成する、商品をクリックする、管理用の看板を使うといった操作から画面を開く。共通の画面定義が、商品詳細とプレビュー、販売・買取ショップの作成、数量指定と全量選択、購入・売却の確認、取引結果、管理メニューを提供する。管理メニューにはプレイヤーの権限に応じて、価格・販売種別・一組の個数・補充・空にする操作・削除が表示される。削除の前には確認画面が開く。

標準 GUI では名札を選ぶとインベントリ画面が閉じる。チャットに価格、数量、または管理操作の引数を入力すると画面に戻る。`cancel` は入力を中止する。決済や権限確認には両 GUI から既存のショップ処理またはコマンドを呼ぶ。クリックで商品を選ぶ画面と、取引を確定する画面の操作は別々のセッションとして扱う。インベントリの識別には専用の InventoryHolder を使う。

NegiLib 連携は、プラグインの有効化とインベントリ描画を提供するサービスを確認して使う。任意連携の初期化や描画に失敗した場合は、同じ入力・取引処理に接続する標準画面へ切り替える。

## Folia でのショップ作成と取引

作成はプレイヤーのスレッドで種別・金額・権限を確認し、対象ブロックのリージョンで保護とチェストを確認する。看板の予定位置を別リージョンが所有する場合は、そのリージョンで設置条件を確認する。対象座標の予約を保ったまま作成費を処理し、看板とショップの登録前に条件を確かめ直す。プレイヤーと対象位置を同時に所有する必要のある保護判定を別リージョンで安全に実行できない場合は拒否する。看板の更新と撤去は看板の所有リージョンで実行する。

取引はショップとプレイヤーごとに同時1件とする。ショップのリージョンで価格・種類・所有者を確認し、預かる商品の実際のスタックが受け取り先に収まることを決済前に確認する。売却時は空きを確認してから売り手の商品を預かる。商品の取り出し直前には対象スロットを再確認し、別のスロットへの変更は維持する。取り出し、決済、受け渡しの前には非同期でジャーナルに書き出す。決済が確定したら、受け取り先を所有するスレッドで現在の空きに全品を入れる。

標準 GUI、NegiLib UI、全量取引は同じ残高条件を使う。無料取引では残高照会と入出金を省く。無制限ショップは在庫を数える設定と所有者の口座を使う設定をそれぞれ適用する。既存の同期 `createShop` と `getTax` は対象の所有権を要求する。独自 Shop を使うアドオンはプレイヤーのインベントリを含む同期操作を、両方を所有するスレッドで実行する必要がある。

Folia では `plugin.OpenInv` が有効で `ENDER_CHEST` がショップ対象である場合、オンライン所有者のエンダーチェストを本人の EntityScheduler で読み書きする。ショップのブロック、看板、取引条件はショップ側のリージョンで処理する。オンラインの在庫には OpenInv の内部実装を使わない。オフライン所有者のインベントリは未対応である。

停止時に結果が確定している預かり品は、受け取り待ちを確定した後に取引の状態を更新する。作成費と削除返金も取引 ID で照合できる。未解決取引の一覧、詳細、照合後の預かり品復旧は [取引記録と資産の照合](trade-recovery.md) に示す。

### 経済処理の制約

Paper では同期 Vault をメインスレッドで呼ぶ。VaultUnlocked に同じ経済プロバイダーの非同期サービスが登録されている場合は、AsyncEconomy を非同期ワーカーから利用する。Folia 26.3 で OpenEco 1.7.0 の非同期サービスが選ばれることを確認した。この版の OpenEco に限り、税のない二者間決済を一回の送金で処理する。課税時は OpenEco の通貨桁数で支払総額と税額を計算し、差額を受取額とする。

Folia で使える実行契約を確認できないサービスは有料決済を拒否する。ExyliaEconomy 1.4.0 は対応する AsyncEconomy を登録せず、Vault 経由でオフライン口座から引き落とせない。受け取り先の状態が決済中に変わることがある。外部経済サービスと Minecraft の在庫は別々に保存されるため、切断やサービス停止を含むすべての取引に原子性を保証できない。構成ごとの条件は [経済プロバイダーの実行条件](economy-compatibility.md) に示す。

### 外部連携

| 連携 | Folia での状況 |
|---|---|
| GriefPrevention | 実装が使うクレームと権限の参照について、リージョン並行利用の契約を確認できていない。Folia では連携を使わず、設定で有効なら作成・取引を拒否する。Paper 26.3 で 16.18.8 の連携登録を確認。[公式リポジトリ](https://github.com/GriefPrevention/GriefPrevention) |
| PlotSquared | 既存連携が参照するフラグ操作の安全性は未検証。Folia 対応 PR は未マージ。[Folia 対応 PR](https://github.com/IntellectualSites/PlotSquared/pull/4009) |
| Factions | FactionsUUID の Board とプレイヤー情報を参照する既存フックは未検証。[FactionsUUID](https://github.com/drtshock/Factions) |
| FabledSkyblock | 既存連携が参照する島マネージャーに対し、安全な並行実行契約は未確認。[公開マニュアル](https://songoda-reborn.com/plugins/fabledskyblock/wiki) |
| IridiumSkyblock | 既存連携は島キャッシュを参照する。公式の Folia 対応要望が未解決。[Folia 対応要望](https://github.com/Iridium-Development/IridiumSkyblock/issues/1066) |
| SuperiorSkyblock2 | 島・権限の参照に使う API のリージョン並行利用条件は未確認。[公式 Discussions](https://github.com/BG-Software-LLC/SuperiorSkyblock2/discussions) |
| LWC | 既存の保護参照には同期 DB アクセスがある。設定で有効にした LWC が稼働中の Folia では作成・取引を拒否する。[LWC Extended](https://github.com/pop4959/LWCX) |
| BlocksHub | Folia では有効な保護連携を判定できない場合に作成・取引を拒否する。Paper で UUID を使う公開 API のワールド名・ワールド UUID の両形式を扱う。[BlocksHub API](https://github.com/SBPrime/BlocksHub/blob/master/BlocksHub-API/src/main/java/org/primesoft/blockshub/IBlocksHubApi.java) |
| ClearLag | 実アイテムの削除フックの Folia 対応は未検証 |
| OpenInv | Paper のオンライン所有者は公開 `Player#getEnderChest`、オフライン所有者は OpenInv の公開 API で扱い、在庫を変更した段階の直後に `Player#saveData` で保存する。Folia のオンライン所有者は、ショップとは別のリージョンにいても EntityScheduler 上で公開 EnderChest API を使う。Folia のオフライン所有者は拒否する（OpenInv 5.3.5 は `folia-supported` を宣言するが、オフライン読み込みは呼び出し元のティックスレッドで内部の PlayerManager を直接使い、複数リージョンからの同時利用の契約が示されていない）。OpenInv 4.4.0（Paper 1.20.1）と 5.3.5（Paper 26.3）で連携の初期化を確認。実クライアントでの取引は未検証 |
| Vault 系 | Paper で EssentialsX、Paper・Folia 26.3 で ExyliaEconomy と VaultUnlocked の起動を確認。Folia 26.3 で OpenEco 1.7.0 の非同期サービス選択を確認。入出金の実操作と障害時の動作は未検証 |
| TheNewEconomy 0.1.1・GemsEconomy | 既存アダプターあり。Folia での実行契約と入出金は未検証 |
| Towny | 提供元は Folia 向けの記述子を公開している。QuickShop の保護判定の実操作は未検証。[記述子](https://github.com/TownyAdvanced/Towny/blob/master/Towny/src/main/resources/plugin.yml) |
| WorldGuard | 提供元は実験的な Folia 対応と境界処理の修正を公開している。QuickShop の既存フラグ連携との組み合わせは未検証。[変更履歴](https://github.com/EngineHub/WorldGuard/blob/version/7.0.x/CHANGELOG.md) |
| Residence・Lands・AdvancedRegionMarket ほか | 既存連携の Folia 上での所有スレッド契約の確認と実操作が残る |

### 残存指摘

| 指摘 | 対応 |
|---|---|
| N-10 | 削除返金の口座・金額・取引 ID を経済キュー投入前に永続化する。停止で未実行になった返金は、次回起動時にショップが存在せず経済サービスが同じなら自動で実行する。結果不明は管理者が照合・返金する |
| N-11 | 待機上限と非同期監視を維持し、VaultUnlocked の Future が期限を過ぎた場合は実際の完了までプロバイダーへの新規受付を止める。永久停止した同期呼び出しの中断はできない |
| N-12 | 取引ジャーナルのディレクトリに OS のファイルロックを設定する。初期化に失敗したときもファイルロックを解放する。破損したジャーナルを隔離して保持する。ファイルロックが正常に働くファイルシステムを前提とする。データフォルダの複数サーバー共有は運用対象外 |
| N-13 | BlocksHub の公開オーバーロードを確認して対応。API 非互換時は保護判定を拒否。対象バージョンを入れた実サーバーでの作成・取引は未検証 |

## 今回の対応状況

| ID | 状態と確認範囲 |
|---|---|
| F-01 | 一部修正。看板・取引・停止経路を確認し、[パッケージ別監査](folia-audit.md) に未監査範囲を記録した |
| F-02 | 実装・実操作は未検証。ショップ座標を予約し、看板側の確認後に作成費と登録を処理する |
| F-03 | 実装・実操作は未検証。看板側で生成・更新・撤去し、作成失敗時に生成した看板を復元する |
| F-04 | 実装と起動確認。VaultUnlocked の公開 AsyncEconomy 契約を利用する。OpenEco 1.7.0 で経路の選択を確認し、資産操作は未検証 |
| F-05 | Paper の同期 Vault と非同期 VaultUnlocked を区別する。Folia で同期 API を安全に呼ぶ経路が確認できない構成（同期 Vault プロバイダー、TheNewEconomy・GemsEconomy の直接アダプター）は決済を拒否する。プロバイダー別の同期 Folia 経路は、実行契約を確認できたものが無いため実装していない |
| F-06 | 一部対応。待機上限、応答期限、受付停止、サービス登録解除を処理する。停止した同期呼び出しを強制中断できない |
| F-07 | 実装。未解決一覧の状態絞り込み、決済結果の確認、確認トークン付きの通貨返金、操作履歴の永続化、起動時の区分と自動復旧を追加した。詳細は [取引記録と資産の照合](trade-recovery.md)。実取引を伴う異常終了からの復旧は未検証 |
| F-08 | 作成費・削除返金・維持費を記録し、記録の書き出し後に徴収する。停止時の受け取り待ちを終えてから完了状態を保存する。実取引中の停止は未検証 |
| F-09 | 実装。Paper のオフライン所有者は OpenInv で扱い、変更直後に保存する。Folia のオンライン所有者は別リージョンでも公開 API を使い、オフライン所有者は拒否する。実操作は未検証 |
| F-10 | 保護判定の例外・API の解決失敗を拒否として扱う（LWC を含む）。判定結果はキャッシュしない。Folia で安全な経路を確認できない連携は無効にし、設定で有効なら作成・取引を拒否する。各外部連携の実操作は未検証 |
| F-11 | 起動確認。NegiLib あり・なしで起動した。GUI 入力と切断・移動時の挙動は実クライアントで未検証 |
| F-12 | 一部確認。PacketEvents あり・なしで起動した。実ワールドの表示と動的な無効化は未検証 |
| F-13 | 一部対応。同期作成の契約、税の非同期経路、検索・イベントの所有権を [API のスレッド契約](api-threading.md) に記録した |
| F-14 | `/qs reload` は非同期で解析・検証し、不正な値や解析失敗では現在の設定を保つ。反映やモジュールの再読み込みに失敗した場合は元の設定へ戻す。再起動が必要な設定の変更を警告する。データベースの再初期化は行わない |
| F-15 | 一部対応。ショップ作成の SQL 入力をスナップショット化し、破損在庫のバックアップを非同期化した。MySQL・旧データの移行は未検証 |
| F-16 | 全パッケージを確認し、一括コマンドの段階的な振り分け、`/qs clean` の誤削除、維持費の無制限なタスク生成を修正した。結果は [パッケージ別監査](folia-audit.md) |
| F-17 | 完了。標準 Maven ビルドをローカルと CI で採用。旧テストの互換性制約は明示プロファイルに残る |
| F-18 | 未解決。手動実行が利用でき、`push` 起点の実行は確認できない |
| F-19 | `dependency:analyze` で確認し、OpenInv・AdvancedRegionMarket を API モジュールの宣言に置き換え、使われていない SQLite テストドライバーを削除した。同梱クラスは Java 17（major 61）以下 |
| F-20 | 一部対応。ライセンス資料を JAR に残す。正式配布と依存ライブラリの個別条件の確定は保留 |

## 確認記録

コミット `9917ce6ec` からビルドした同一の `QuickShop.jar` を各環境へ配置し、Java 25 で起動・停止した。JAR は 5,543,002 バイトで、SHA-256 は `f0e09d5a8e937656ecd5e2f10e66323546e2cf86fe02d69a2ea719fde2029ab5` である。Folia に互換レイヤーは導入していない。

起動完了のメッセージだけでは判断していない。各構成で次を確認した。

- QuickShop の有効化（`QuickShop Loaded`）
- 経済サービスの選択
- NegiLib・PacketEvents・OpenInv・GriefPrevention の初期化
- 起動時の取引記録の区分
- 停止処理
- QuickShop 由来の `ERROR`・例外と、スレッド所有権違反のメッセージが無いこと

| 環境 | NegiLib 1.22 | PacketEvents | 経済 | その他 | 結果 |
|---|---|---|---|---|---|
| Paper 1.20.1 build 196 | あり | あり | EssentialsX（同期）・VaultUnlocked | | 起動・停止を確認 |
| Paper 1.20.1 build 196 | なし | なし | EssentialsX・VaultUnlocked | | 起動・停止を確認。PacketEvents なしで実表示へ切り替え |
| Paper 1.20.1 build 196 | なし | なし | EssentialsX・Vault 1.7.3 | | 起動・停止を確認 |
| Paper 1.20.1 build 196 | あり | あり | EssentialsX・VaultUnlocked | OpenInv 4.4.0 | OpenInv 連携の初期化を確認 |
| Paper 26.3 build 265 | あり | あり | ExyliaEconomy（同期）・VaultUnlocked | | 起動・停止を確認 |
| Paper 26.3 build 265 | なし | あり | ExyliaEconomy・VaultUnlocked | | 起動・停止を確認 |
| Paper 26.3 build 265 | なし | なし | OpenEco 1.7.0（非同期）・VaultUnlocked | | 非同期サービスの選択、起動時の区分と自動復旧、管理者返金の実行経路を確認（下記） |
| Paper 26.3 build 265 | あり | あり | ExyliaEconomy・VaultUnlocked | OpenInv 5.3.5、GriefPrevention 16.18.8 | OpenInv 連携の初期化と GriefPrevention 連携の登録・解除を確認 |
| Folia 26.3 build 29 | あり | あり | ExyliaEconomy・VaultUnlocked | | 起動・停止を確認。NegiLib は `enabled on FOLIA` |
| Folia 26.3 build 29 | なし | なし | ExyliaEconomy・VaultUnlocked | | 起動・停止を確認 |
| Folia 26.3 build 29 | なし | なし | OpenEco 1.7.0・VaultUnlocked | | 非同期サービスの選択を確認 |

### 復旧と返金の実行経路

Paper 26.3・OpenEco の検証用サーバーに、試験用の未解決の記録を置いて確認した。本番データは使っていない。

- 起動時の区分: 副作用の無い取引を `AUTO_CLOSED` として閉じた。品物の保存状態が不明なもの、決済の照合が必要なもの、経済サービスが異なるもの、旧形式のものは、閉じずに一覧へ残った。
- 自動復旧: 未実行の削除返金を OpenEco の非同期 API で実行した。存在しない口座への入金を OpenEco が拒否したため、`AUTO_RECOVERY_FAILED`（何も変更されていない）として記録された。
- 管理者返金: プレビュー、トークンによる確認、実行の順に動いた。受取側の残高不足で回収を拒否されたため、`REFUND_FAILED` として記録された。同じトークンを使った2回目の確認は拒否された。経済サービスが異なる記録と旧形式の記録の返金は、理由を示して拒否された。
- 操作履歴: `trade-journal/audit/admin-actions.jsonl` に記録され、次回の起動でも隔離されないことを確認した。

### 未検証・未実施

- 実際の Java Edition・Bedrock Edition クライアントによるショップ作成、売買、GUI 操作、リージョン間の取引、エンダーチェストの取引、ワールド移動後の表示
- 実残高を伴う返金・自動復旧の成功経路（試験では、拒否による失敗経路だけを確認した）
- サーバー稼働中に QuickShop だけを無効化した場合の Folia 上の GUI の終了
- 既存データからの移行、MySQL、実取引中の異常終了、負荷時の挙動
- Folia で保護連携を読み込める構成。GriefPrevention 16.18.8 は `folia-supported` を宣言しておらず、Folia では読み込まれない
- Towny、Residence、Lands、WorldGuard、PlotSquared ほかの連携の起動確認。検証環境にプラグインを用意していない

### GitHub Actions

フォークの Actions は有効で、`Maven build` は有効化済みである。ワークフローには `main` を対象とする `push` と `pull_request` があり、パスフィルターは設定していない。GitHub CLI のアカウント認証を使う HTTPS プッシュでは、`push` を起点とする実行を確認できなかった。GitHub Actions の `GITHUB_TOKEN` で行うプッシュには再帰起動の制限があるが、今回の認証方式とは異なる。自動実行が起きない理由は未確定である。[フォークの Actions 設定](https://github.com/mituba4154/QuickShop-Reremake/settings/actions) · [実行履歴](https://github.com/mituba4154/QuickShop-Reremake/actions/workflows/maven.yml) · [取引実装コミットの手動実行](https://github.com/mituba4154/QuickShop-Reremake/actions/runs/46209551902) · [GitHub のイベント起動仕様](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)

## Kotlin runtime / Kotlin ランタイム

`kotlin-stdlib` 2.4.21 is bundled without relocation. NegiLib Runtime bundles its own unrelocated Kotlin standard library. Paper loads each plugin's own classes first, and no Kotlin standard library type appears in the NegiLib API methods that QuickShop calls or implements (checked with `javap`), so the two copies do not meet at a shared type. Relocating the standard library was not adopted because it would rename Kotlin types in any future NegiLib call that uses them. OkHttp's transitive Kotlin 1.5 `kotlin-stdlib-jdk7`/`jdk8`/`common` artifacts are excluded because their classes are part of `kotlin-stdlib` since Kotlin 1.8.

`kotlin-stdlib` 2.4.21 を relocation せずに同梱する。NegiLib Runtime も独自の Kotlin 標準ライブラリを relocation せずに同梱している。Paper は各プラグインのクラスを自分の JAR から先に読み込み、QuickShop が呼び出す・実装する NegiLib API のメソッドには Kotlin 標準ライブラリの型が現れない（`javap` で確認）。そのため 2 つのコピーが共有の型として出会うことはない。標準ライブラリの relocation は採用しなかった。今後 Kotlin の型を使う NegiLib API を呼んだ場合に、型名が変わって互換性が壊れるためである。OkHttp が推移的に持ち込む Kotlin 1.5 の `kotlin-stdlib-jdk7`・`jdk8`・`common` は、Kotlin 1.8 以降 `kotlin-stdlib` に統合されているので除外した。

## ライセンスと配布

QuickShop は GPL-3.0-or-later、NegiLib API は LGPL-3.0-only である。QuickShop 単体の JAR は NegiLib Runtime なしで起動する。JAR にプロジェクトの LICENSE を含め、同梱依存のライセンスと NOTICE を一律に除外するフィルターを削除した。QuickShop のバイナリを配布する場合は、対応ソースとビルドに必要な情報を揃える。

QuickShop と非公開の NegiLib Runtime を組み合わせて配布する場合は、両者が同一 JVM 内で UI のデータやコールバックを交換する構成について、対応ソースの範囲を別途判断する必要がある。正式配布の判断はリポジトリ所有者に委ねる。[GPLv3 本文](https://www.gnu.org/licenses/gpl-3.0.html) · [GNU GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html)

### 同梱依存の照合

依存 JAR と解決した Maven POM を確認した。Kotlin、OkHttp、Okio、SimplixStorage の POM には Apache 2.0、ASM と YAMLBeans には BSD 系、MineDown には MIT の記載がある。OkHttp の public suffix 用 NOTICE と SimplixStorage の `Licenses.txt` は生成物に含まれる。

`org.json:json:20210307` の POM は JSON License を宣言する。今回取得した JsonConfiguration 1.1 と json-smart 1.1.1 の POM と JAR からは、ライセンス本文を確認できなかった。これらの依存の配布条件と著作権表示は個別に確認する必要がある。[org.json 20210307 の POM](https://repo.maven.apache.org/maven2/org/json/json/20210307/json-20210307.pom)

### Third-party JARs / 第三者 JAR

| JAR | License found / 確認したライセンス | Action / 対応 |
|---|---|---|
| `lib/BlocksHub-3.2.1.jar` | Custom BSD-style license that requires a copyright notice for binary redistribution. The JAR and repository did not carry that notice. / バイナリ再配布に著作権表示を求める独自の BSD 系ライセンス。JAR とリポジトリに表示が無かった | Removed. The public provider API is called at runtime. / 削除。公開 API を実行時に呼ぶ |
| `lib/SpartanAPI-9.1.jar` | No license in the JAR. The GitHub repository has no LICENSE file, and Modrinth lists GPL-3.0-only. / JAR にライセンス表記なし。GitHub に LICENSE ファイルが無く、Modrinth では GPL-3.0-only と表示 | Removed. `maven.modrinth:spartan-anticheat:4.0.9.0` is used as a `provided` dependency. / 削除。`maven.modrinth:spartan-anticheat:4.0.9.0` を `provided` 依存で使う |
| `lib/TNE-0.1.1.17-PRE-2.jar` | CC BY-NC-ND 4.0, which requires attribution and a license link that the repository did not carry. / CC BY-NC-ND 4.0。リポジトリにはクレジットとライセンスへのリンクが無かった | Removed. The TheNewEconomy 0.1.1 API is called at runtime. / 削除。TheNewEconomy 0.1.1 の API を実行時に呼ぶ |

These JARs remain in earlier commits of the public history, including commits inherited from upstream since 2018. The history was not rewritten. Whether to rewrite it is the owner's decision.

これらの JAR は、公開されている過去のコミット（2018 年以降の上流由来のコミットを含む）に残っている。履歴は書き換えていない。書き換えるかどうかは所有者の判断とする。

### Published artifacts / 公開済みの配布物

- GitHub Releases: none. / なし。
- GitHub Actions artifacts: none. The workflow does not upload artifacts. / なし。ワークフローは Artifact をアップロードしない。
- GitHub Packages: not listed because the available token lacks `read:packages`. No workflow publishes packages. / 利用できるトークンに `read:packages` が無いため一覧は未確認。パッケージを公開するワークフローは無い。
- Tags: 243 tags, all inherited from upstream. / 243 個。すべて上流から引き継いだもの。
