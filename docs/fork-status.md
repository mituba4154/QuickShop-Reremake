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
mvn -Dtest=ListenerContainerTest,InteractUtilTest,UtilTest clean package
```

JAR は `target/QuickShop.jar` に生成される。Maven は [公開 NegiLib API 1.22](https://mituba4154.github.io/NegiLib-API/) を `provided` 依存として解決する。NegiLib API と Runtime を配布 JAR に含めない。旧 MockBukkit 1.19 を使う既存テストは Paper 26.3 API と実行時に互換性がなく、無指定の `mvn clean package` ではその3テストがセットアップ時に失敗する。CI は上記のテスト指定でビルドし、記述子、NegiLib の同梱有無、サーバー内部実装への参照を確認する。

## ショップ画面

ショップを作成する、商品をクリックする、管理用の看板を使うといった操作から画面を開く。共通の画面定義が、商品詳細とプレビュー、販売・買取ショップの作成、数量指定と全量選択、購入・売却の確認、取引結果、管理メニューを提供する。管理メニューにはプレイヤーの権限に応じて、価格・販売種別・一組の個数・補充・空にする操作・削除が表示される。削除の前には確認画面が開く。

標準 GUI では名札を選ぶとインベントリ画面が閉じる。チャットに価格、数量、または管理操作の引数を入力すると画面に戻る。`cancel` は入力を中止する。決済や権限確認には両 GUI から既存のショップ処理またはコマンドを呼ぶ。クリックで商品を選ぶ画面と、取引を確定する画面の操作は別々のセッションとして扱う。インベントリの識別には専用の InventoryHolder を使う。

NegiLib 連携は、プラグインの有効化とインベントリ描画を提供するサービスを確認して使う。任意連携の初期化や描画に失敗した場合は、同じ入力・取引処理に接続する標準画面へ切り替える。

## Folia での作成、取引、復旧

作成はプレイヤーのスレッドで種別・金額・権限を確認し、対象ブロックのリージョンで保護・チェスト・看板を確認する。作成費の決済を待つ間は対象座標を予約する。決済後に対象と保護の条件を確かめ直す。プレイヤーと対象位置を同時に所有する必要がある保護 API やイベントが有効な場合、別リージョンからは作成を拒否する。作成先リージョンの外に看板を生成する経路は未対応である。

取引はショップとプレイヤーごとに同時1件とする。ショップのリージョンで取引条件を取得し、商品の取り出し予定をジャーナルへ書き出す。取り出し直前に対象のインベントリ内容を再確認する。決済前と、決済成功後の引き渡し前にも、非同期でジャーナルの書き出しを待つ。預かり元や付与先の操作は各所有スレッドで行う。既存の同期 `createShop` と `getTax` は対象の所有権を要求する。独自 Shop を使うアドオンはプレイヤーのインベントリを含む同期操作を、両方を所有するスレッドで実行する必要がある。

停止時は新規取引を停止する。結果が確定している進行中の預かり品は、買い手または元の持ち主の受け取り待ちへ回す。受け取り開始の記録をディスクに残した後で品物を渡す。クラッシュで受け取り開始の記録だけが残った品は、自動配布の対象から外れる。決済と Minecraft の保存が別々に行われるため、強制終了の直前に両方が保存されたかをジャーナルだけで確定できない。未解決の記録は `plugins/QuickShop/trade-journal/unresolved/` に保存し、コンソールで `quickshop tradestatus <取引UUID>` を実行すると照合できる。未解決の残高やアイテムの補正は管理者が行う。照合後に `quickshop tradestatus <取引UUID> acknowledge` を実行すると、照合者と時刻を取引 ID ごとに一度記録する。

### 経済処理の制約

同期プロバイダーへの入出金は、最大256件を待機させるキューで1件ずつ処理する。外部呼び出しが30秒を超えた場合、独立した非同期監視が新規受付を一時停止して停止中の処理をログへ記録する。開始前の待機タスクは打ち切り、呼び出し中のタスクはその結果を待つ。呼び出しが戻るまで受付は再開できない。残高変更中の例外で結果が確定できない場合は、取引記録と預かり品の情報を照合用に残す。

Paper の同期経済呼び出しはメインスレッドで実行する。Folia の既存経済連携は GlobalRegionScheduler を使うため、プロバイダーがそのスレッドで実行できる構成に限られる。VaultUnlocked の Folia 対応は、登録された各プロバイダーの同期 API の安全性を保証しない。VaultUnlocked は `AsyncEconomy` を公開しているが、この実装はその契約への切り替えを行っていない。プレイヤー所有スレッドが必要な API や Folia で安全な契約を確認できない API の実行方式は未確定である。[VaultUnlocked の公開 API](https://github.com/TheNewEconomy/VaultUnlockedAPI) · [非同期 API の導入履歴](https://github.com/TheNewEconomy/VaultUnlocked/releases/tag/2.20.0)

### 外部連携

| 連携 | Folia での状況 |
|---|---|
| GriefPrevention | 実装が使うクレームと権限の参照について、リージョン並行利用の契約を確認できていない。既存の保護拒否を維持。[公式リポジトリ](https://github.com/GriefPrevention/GriefPrevention) |
| PlotSquared | 既存連携が参照するフラグ操作の安全性は未検証。Folia 対応 PR は未マージ。[Folia 対応 PR](https://github.com/IntellectualSites/PlotSquared/pull/4009) |
| Factions | FactionsUUID の Board とプレイヤー情報を参照する既存フックは未検証。[FactionsUUID](https://github.com/drtshock/Factions) |
| FabledSkyblock | 既存連携が参照する島マネージャーに対し、安全な並行実行契約は未確認 |
| IridiumSkyblock | 既存連携は島キャッシュを参照する。公式の Folia 対応要望が未解決。[Folia 対応要望](https://github.com/Iridium-Development/IridiumSkyblock/issues/1066) |
| SuperiorSkyblock2 | 島・権限の参照に使う API のリージョン並行利用条件は未確認。[公式 Discussions](https://github.com/BG-Software-LLC/SuperiorSkyblock2/discussions) |
| LWC | 既存の保護参照には同期 DB アクセスがある。設定で有効にした LWC が稼働中の Folia では作成・取引を拒否する。[LWC Extended](https://github.com/pop4959/LWCX) |
| BlocksHub | Folia では有効な保護連携を判定できない場合に作成・取引を拒否する。Paper で UUID を使う公開 API のワールド名・ワールド UUID の両形式を扱う。[BlocksHub API](https://github.com/SBPrime/BlocksHub/blob/master/BlocksHub-API/src/main/java/org/primesoft/blockshub/IBlocksHubApi.java) |
| ClearLag | 実アイテムの削除フックの Folia 対応は未検証 |
| OpenInv | OpenInv は Folia のインベントリ表示のスレッドを修正済み。QuickShop のエンダーチェストショップには別リージョンの所有者またはオフラインの所有者に対する安全な在庫操作が必要で、QuickShop 側の連携は未対応。[OpenInv #399](https://github.com/Jikoo/OpenInv/issues/399) · [修正 PR](https://github.com/Jikoo/OpenInv/pull/400) |
| Vault 系 | Paper で EssentialsX、Paper・Folia 26.3 で ExyliaEconomy と VaultUnlocked のロードおよびプロバイダー選択を確認。入出金の実操作と障害時の動作は未検証 |
| TheNewEconomy 0.1.1・GemsEconomy | 既存アダプターあり。Folia での実行契約と入出金は未検証 |
| Towny・Residence・Lands・WorldGuard・AdvancedRegionMarket ほか | 既存連携を利用できる構成はあるが、本改修で個別の Folia 動作を確認していない |

### 残存指摘

| 指摘 | 対応 |
|---|---|
| N-10 | 削除返金の口座・金額・取引 ID を経済キュー投入前に永続化する。未実行と結果不明を記録する。停止後の照合・返金は管理者が行う |
| N-11 | 待機上限と非同期監視を導入。永久停止した外部呼び出しを QuickShop から安全に中断する方法はない |
| N-12 | 取引ジャーナルのディレクトリに OS のファイルロックを設定する。ファイルロックが正常に働くファイルシステムを前提とする。データフォルダの複数サーバー共有は運用対象外 |
| N-13 | BlocksHub の公開オーバーロードを確認して対応。API 非互換時は保護判定を拒否。対象バージョンを入れた実サーバーでの作成・取引は未検証 |

## 確認記録

同一の `QuickShop.jar` を各環境へ配置し、コンソールの `Done` と QuickShop の停止処理を確認した。Folia に互換レイヤーは導入していない。取引 ID の照会コマンドが、存在しない ID に対して応答することも7構成で確認した。確認した JAR の SHA-256 は `e37564fdd42c120511db1d5761ea99a85e48b4a995ea12aaa2fdd5b6ec0ce466` である。

| 環境 | NegiLib 1.22 | PacketEvents | 起動・停止 |
|---|---|---|---|
| Paper 1.20.1 build 196（Java 17） | なし | なし | 確認 |
| Paper 1.20.1 build 196（Java 17） | あり | あり | 確認 |
| Paper 1.20.6 build 151（Java 25） | なし | なし | 確認 |
| Paper 26.3 build 264（Java 25） | なし | あり | 確認 |
| Paper 26.3 build 264（Java 25） | あり | あり | 確認 |
| Folia 26.3 build 28（Java 25） | なし | なし | 確認 |
| Folia 26.3 build 28（Java 25） | あり | あり | 確認 |

ここでいう起動・停止はコンソールで確認したものである。Java Edition・Bedrock Edition クライアントからのショップ作成、売買、GUI 操作、リージョン間の取引、ワールド移動後の表示は未検証である。サーバー稼働中に QuickShop だけを無効化した場合の Folia 上の GUI 終了、既存データからの移行、MySQL、異常終了からの復旧、負荷時の挙動も未検証である。すべてのコマンド、外部連携、設定再読み込みを含む Folia の所有権監査は継続課題である。

### GitHub Actions

フォークの Actions は有効で、`Maven build` は有効化済みである。ワークフローには `main` を対象とする `push` と `pull_request` があり、パスフィルターは設定していない。GitHub CLI のアカウント認証を使う HTTPS プッシュでは、`push` を起点とする実行を確認できなかった。GitHub Actions の `GITHUB_TOKEN` で行うプッシュには再帰起動の制限があるが、今回の認証方式とは異なる。自動実行が起きない理由は未確定である。実装コミットに対する手動実行では、ビルドと JAR の検査が成功した。[フォークの Actions 設定](https://github.com/mituba4154/QuickShop-Reremake/settings/actions) · [実行履歴](https://github.com/mituba4154/QuickShop-Reremake/actions/workflows/maven.yml) · [成功した手動実行](https://github.com/mituba4154/QuickShop-Reremake/actions/runs/46154942430) · [GitHub のイベント起動仕様](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)

## Kotlin runtime / Kotlin ランタイム

`kotlin-stdlib` 2.4.21 is bundled without relocation. NegiLib Runtime bundles its own unrelocated Kotlin standard library. Paper loads each plugin's own classes first, and no Kotlin standard library type appears in the NegiLib API methods that QuickShop calls or implements (checked with `javap`), so the two copies do not meet at a shared type. Relocating the standard library was not adopted because it would rename Kotlin types in any future NegiLib call that uses them. OkHttp's transitive Kotlin 1.5 `kotlin-stdlib-jdk7`/`jdk8`/`common` artifacts are excluded because their classes are part of `kotlin-stdlib` since Kotlin 1.8.

`kotlin-stdlib` 2.4.21 を relocation せずに同梱する。NegiLib Runtime も独自の Kotlin 標準ライブラリを relocation せずに同梱している。Paper は各プラグインのクラスを自分の JAR から先に読み込み、QuickShop が呼び出す・実装する NegiLib API のメソッドには Kotlin 標準ライブラリの型が現れない（`javap` で確認）。そのため 2 つのコピーが共有の型として出会うことはない。標準ライブラリの relocation は採用しなかった。今後 Kotlin の型を使う NegiLib API を呼んだ場合に、型名が変わって互換性が壊れるためである。OkHttp が推移的に持ち込む Kotlin 1.5 の `kotlin-stdlib-jdk7`・`jdk8`・`common` は、Kotlin 1.8 以降 `kotlin-stdlib` に統合されているので除外した。

## ライセンスと配布

QuickShop は GPL-3.0-or-later、NegiLib API は LGPL-3.0-only である。QuickShop 単体の JAR は NegiLib Runtime なしで起動する。QuickShop のバイナリを配布する場合は、対応ソースとビルドに必要な情報を揃える。

QuickShop と非公開の NegiLib Runtime を組み合わせて配布する場合は、両者が同一 JVM 内で UI のデータやコールバックを交換する構成について、対応ソースの範囲を別途判断する必要がある。正式配布の判断はリポジトリ所有者に委ねる。[GPLv3 本文](https://www.gnu.org/licenses/gpl-3.0.html) · [GNU GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html)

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
