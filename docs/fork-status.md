# Fork status / フォークの状況

This repository is a further fork of [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake). The README keeps the upstream description. This page records what differs in this fork, how it was verified, and what remains unverified.

本リポジトリは [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake) をさらにフォークした派生プロジェクトである。README は上流の説明を維持する。このページには、本フォークで異なる点、確認した内容、未確認の事項を記録する。

## 対応範囲とビルド

| 項目 | 状況 |
|---|---|
| Minecraft | 単一の JAR で Paper と Folia の 1.20〜26.3 を対象とする（Folia は実在する 1.20.1 以降の版）。起動確認は Paper 1.20.1・1.20.6・26.3、Folia 1.20.1・1.20.6・26.3。範囲外のバージョンでは警告だけを出し、起動は止めない |
| Java | QuickShop のクラスと同梱ライブラリは Java 17（major 61）以下。Kotlin の JDK API 参照も `-Xjdk-release=17` で Java 17 に固定している。Paper 1.20.1・Folia 1.20.1 は Java 17、Paper 1.20.6・Folia 1.20.6 は Java 21、Paper 26.3・Folia 26.3 は Java 25 で起動を確認した（サーバー自体が要求する Java の版に従う） |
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

Folia では `plugin.OpenInv` が有効で `ENDER_CHEST` がショップ対象である場合、オンライン所有者のエンダーチェストを本人の EntityScheduler で読み書きする。オフライン所有者のエンダーチェストは、OpenInv（Folia で読み込まれる版）の公開 API を使い、グローバルリージョンで読み込み・変更・`Player#saveData` による保存を一つのタスクで行う。OpenInv 自身も、ティックスレッド以外からのオフライン読み込みをグローバルリージョンで実行している。所有者ごとに同時1件とし、実行時に所有者がオンラインになっていれば扱わない。ショップのブロック、看板、取引条件はショップ側のリージョンで処理する。所有者のエンダーチェストに届かない場合も、ショップは削除しない。

停止時に結果が確定している預かり品は、受け取り待ちを確定した後に取引の状態を更新する。作成費と削除返金も取引 ID で照合できる。未解決取引の一覧、詳細、照合後の預かり品復旧は [取引記録と資産の照合](trade-recovery.md) に示す。

### 経済処理の制約

Paper では同期 Vault をメインスレッドで呼ぶ。VaultUnlocked に同じ経済プロバイダーの非同期サービスが登録されている場合は、AsyncEconomy を非同期ワーカーから利用する。Folia では、非同期サービスか、実装を版ごとに確認した同期実行契約（現在は ExyliaEconomy 1.4.x）を持つプロバイダーだけを、QuickShop の決済キューから呼ぶ。それ以外は有料決済を拒否する。外部経済サービスと Minecraft の在庫は別々に保存されるため、切断やサービス停止を含むすべての取引に原子性を保証できない。構成ごとの条件は [経済プロバイダーの実行条件](economy-compatibility.md) に示す。

### 外部連携

「起動可能」は外部プラグインがそのサーバーで読み込まれること、「連携」は QuickShop が連携を有効にすることを指す。起動確認は QuickShop の検証用サーバーでの初期化の確認であり、実クライアントでの保護判定や取引は未検証である。

| 連携 | Paper | Folia | 根拠・確認 |
|---|---|---|---|
| OpenInv | 連携（オンラインは公式 API、オフラインは OpenInv、変更直後に保存） | 連携（オンラインは EntityScheduler、オフラインはグローバルリージョンで OpenInv） | 4.4.0（Paper 1.20.1）、5.3.5（Paper 26.3・Folia 26.3）で初期化を確認。5.3.5 は `folia-supported: true` |
| Towny | 連携 | 連携 | 提供元が `folia-supported: true` を宣言。QuickShop は判定 API を操作者のリージョンから呼ぶ。起動確認は未実施（検証環境に未導入） |
| WorldGuard | 連携 | 連携 | 提供元が `folia-supported: true` を宣言。起動確認は未実施 |
| Residence・Lands・AdvancedRegionMarket | 連携 | 連携 | 判定 API を操作者のリージョンから呼ぶ。起動確認は未実施 |
| GriefPrevention | 連携（Paper 26.3 で 16.18.8 の登録を確認） | 外部の制約: 提供元が Folia 対応を宣言しておらず（既定ブランチの plugin.yml を確認）、Folia では起動しない | 非公式の移植版が読み込まれた場合も、クレーム参照の並行利用の契約が無いため連携は無効のままにし、設定で有効なら作成・取引を拒否する |
| PlotSquared | 連携 | 外部の制約: Folia 対応を宣言していない（Folia 対応 PR は未マージ） | 同上の扱い |
| Factions（FactionsUUID） | 連携 | 外部の制約: Folia 対応を宣言していない（2023 年以降更新なし） | 同上 |
| SuperiorSkyblock2 | 連携 | 外部の制約: Folia 対応を宣言していない | 同上 |
| IridiumSkyblock | 連携 | 外部の制約: ビルド設定に Folia 対応の宣言が無い | 同上 |
| FabledSkyblock | 連携 | 外部の制約: Folia 対応を宣言していない | 同上 |
| LWC（LWCX） | 連携 | 外部の制約: Folia 対応を宣言していない。保護参照に同期 DB アクセスがある | 設定で有効な LWC が稼働中なら作成・取引を拒否する |
| BlocksHub | 連携（公開 API を実行時に解決） | 外部の制約: リポジトリはアーカイブ済みで Folia 非対応 | 同上 |
| ClearLag | 連携 | 外部の制約: Folia 対応を宣言していない | 消された実アイテム表示は定期チェックが作り直す |

保護判定の例外、API の解決失敗、設定で有効にした連携の登録失敗は、すべて拒否として扱う。判定結果はキャッシュせず、操作のたびに呼び出す。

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
| F-05 | 実装。Paper の同期 Vault と非同期 VaultUnlocked を区別する。Folia では非同期サービスか、版ごとに確認した同期実行契約（ExyliaEconomy 1.4.x）のプロバイダーを決済キューから呼ぶ。Folia 26.3 で ExyliaEconomy への入金が成功することを確認した。それ以外の同期プロバイダーと、Folia で起動しない TheNewEconomy・GemsEconomy は拒否する |
| F-06 | 一部対応。待機上限、応答期限、受付停止、サービス登録解除を処理する。停止した同期呼び出しを強制中断できない |
| F-07 | 実装。未解決一覧の状態絞り込み、決済結果の確認、確認トークン付きの通貨返金、操作履歴の永続化、起動時の区分と自動復旧を追加した。詳細は [取引記録と資産の照合](trade-recovery.md)。実取引を伴う異常終了からの復旧は未検証 |
| F-08 | 作成費・削除返金・維持費を記録し、記録の書き出し後に徴収する。停止時の受け取り待ちを終えてから完了状態を保存する。実取引中の停止は未検証 |
| F-09 | 実装。Paper のオフライン所有者は OpenInv で扱い、変更直後に保存する。Folia のオンライン所有者は別リージョンでも公開 API を使い、オフライン所有者はグローバルリージョンで OpenInv を使って読み込み・保存する。実操作は未検証 |
| F-10 | 保護判定の例外・API の解決失敗を拒否として扱う（LWC を含む）。判定結果はキャッシュしない。Folia で安全な経路を確認できない連携は無効にし、設定で有効なら作成・取引を拒否する。各外部連携の実操作は未検証 |
| F-11 | 起動確認。NegiLib あり・なしで起動した。GUI 入力と切断・移動時の挙動は実クライアントで未検証 |
| F-12 | 一部確認。PacketEvents あり・なしで起動した。実ワールドの表示と動的な無効化は未検証 |
| F-13 | 一部対応。同期作成の契約、税の非同期経路、検索・イベントの所有権を [API のスレッド契約](api-threading.md) に記録した |
| F-14 | `/qs reload` は非同期で解析・検証し、不正な値や解析失敗では現在の設定を保つ。反映やモジュールの再読み込みに失敗した場合は元の設定へ戻す。再起動が必要な設定の変更を警告する。データベースの再初期化は行わない |
| F-15 | MySQL 8.4.11 で接続・テーブル作成・初期化・停止を確認した。旧形式（Minecraft 1.20.1 のデータ版のアイテム、文字列 UUID の所有者）のショップ行を読み込めることを確認した。Adventure 5 の Gson 設定で UUID が整数配列として保存され、次の読み込みで所有者が置き換わる不具合を修正し、整数配列で保存済みのデータも読めるようにした |
| F-16 | 全パッケージを確認し、一括コマンドの段階的な振り分け、`/qs clean` の誤削除、維持費の無制限なタスク生成を修正した。結果は [パッケージ別監査](folia-audit.md) |
| F-17 | 完了。標準 Maven ビルドをローカルと CI で採用。旧テストの互換性制約は明示プロファイルに残る |
| F-18 | 外部の制約。ワークフローは `push`（`main`）・`pull_request`・`workflow_dispatch` を持ち、有効で、GitHub はプッシュのイベントを受け取っている。それでもプッシュ起点の実行が作られない。フォークの Actions は、所有者が [Actions タブ](https://github.com/mituba4154/QuickShop-Reremake/actions) で「I understand my workflows, go ahead and enable them」を押して承認するまで自動実行されない。この承認は API からは行えない |
| F-19 | `dependency:analyze` で確認し、OpenInv・AdvancedRegionMarket を API モジュールの宣言に置き換え、使われていない SQLite テストドライバーを削除した。同梱クラスは Java 17（major 61）以下 |
| F-20 | 一部対応。ライセンス資料を JAR に残す。正式配布と依存ライブラリの個別条件の確定は保留 |

## 確認記録

コミット `70db2b230` からビルドした同一の `QuickShop.jar` を各環境へ配置して起動・停止した。JAR は 5,565,631 バイト、SHA-256 は `64b7f82bdeb10317844e2e4f8cc3c61e16a950ddede033737e7187bf1147da50` である。Folia に互換レイヤーは導入していない。各構成で、QuickShop の有効化、経済サービスの選択、任意連携の初期化、起動時の取引記録の区分、停止処理を確認した。QuickShop 由来の `ERROR`・例外、スレッド所有権違反のメッセージは無かった。経済プラグインを入れていない Folia 1.20.1 の構成では、経済プラグインが無いという想定どおりの通知だけが出た。

| 環境 | Java | NegiLib | PacketEvents | 経済 | その他 |
|---|---|---|---|---|---|
| Paper 1.20.1 build 196 | 17 | あり | あり | EssentialsX（同期） | |
| Paper 1.20.1 build 196 | 17 | なし | なし | EssentialsX | |
| Paper 1.20.1 build 196 | 17 | なし | なし | EssentialsX・Vault 1.7.3 | |
| Paper 1.20.1 build 196 | 17 | あり | あり | EssentialsX | OpenInv 4.4.0 の初期化 |
| Paper 1.20.6 | 21 | あり | あり | EssentialsX | |
| Paper 26.3 build 265 | 25 | あり／なし | あり | ExyliaEconomy（同期） | |
| Paper 26.3 build 265 | 25 | なし | なし | OpenEco 1.7.0（非同期） | 自動復旧・管理者返金の実行経路 |
| Paper 26.3 build 265 | 25 | あり | あり | ExyliaEconomy | OpenInv 5.3.5、GriefPrevention 16.18.8 の登録 |
| Paper 26.3 build 265 | 25 | なし | あり | ExyliaEconomy | MySQL 8.4.11、旧形式データ3件の読み込み |
| Folia 26.3 build 29 | 25 | あり | あり | ExyliaEconomy（確認済みの同期契約） | OpenInv 5.3.5 の初期化、自動復旧で ExyliaEconomy への入金に成功 |
| Folia 26.3 build 29 | 25 | なし | なし | ExyliaEconomy | |
| Folia 26.3 build 29 | 25 | なし | なし | OpenEco 1.7.0 | |
| Folia 1.20.6 build 6 | 21 | なし | なし | OpenEco 1.7.0（非同期） | |
| Folia 1.20.1 build 17 | 17 | なし | なし | なし（Java 17 で動く経済プラグインを用意できず） | |

MySQL 8 の既定の認証方式を SSL なしで使う場合、初回の接続には `database.mysql-connect-options` に `allowPublicKeyRetrieval=true` が必要になる（MySQL の仕様）。

### 復旧と返金の実行経路

試験用の未解決の記録を検証用サーバーに置いて確認した。本番データは使っていない。

- Paper 26.3・OpenEco: 副作用の無い取引の自動クローズ、照合待ちの区分、プレビュー・トークン・実行の返金経路、トークンの再利用拒否、経済サービスが異なる記録と旧形式の記録の拒否を確認した。
- Folia 26.3・ExyliaEconomy: 未実行の削除返金を自動復旧で実行し、入金が成功して `AUTO_RECOVERED` として記録された。

### 未検証・未実施

- 実際の Java Edition・Bedrock Edition クライアントによるショップ作成、売買、GUI 操作、リージョン間の取引、オンライン・オフラインのエンダーチェスト取引
- 実際のプレイヤー口座どうしでの返金・自動復旧（試験は架空の口座で行った）
- サーバー稼働中に QuickShop だけを無効化した場合の動作（Paper には単体のプラグインを無効化する標準コマンドが無い）
- 実取引中の異常終了、MySQL の接続切断と再接続、負荷時の挙動
- Towny、WorldGuard、Residence、Lands ほかの連携の起動確認（検証環境に未導入）

### GitHub Actions

ワークフロー（`.github/workflows/maven.yml`）は `main` への `push`、`main` を対象とする `pull_request`、`workflow_dispatch` で起動し、JDK 25 で `mvn clean package` を実行する。成果物はアップロードしない。手動実行は成功しているが、プッシュ起点の実行は一度も作られていない。所有者が [Actions タブ](https://github.com/mituba4154/QuickShop-Reremake/actions) を開き、フォークのワークフロー実行を承認する必要がある。

## ロードマップ

- 実クライアントによる確認（上記の未検証項目）
- Folia で同期 API を呼べる経済プロバイダーの追加確認（版ごとの実装確認が必要）
- 外部プラグイン側の Folia 対応（GriefPrevention、PlotSquared ほか）を受けた連携の有効化
- ライセンス条件の確定後の配布判断（GitHub Releases は保留）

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
