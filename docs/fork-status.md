# Fork status / フォークの状況

This repository is a further fork of [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake). The README keeps the upstream description. This page records what differs in this fork, how it was verified, and what remains unverified.

本リポジトリは [QuickShop-Reremake](https://github.com/PotatoCraft-Studio/QuickShop-Reremake) をさらにフォークした派生プロジェクトである。README は上流の説明を維持する。このページには、本フォークで異なる点、確認した内容、未確認の事項を記録する。

## Summary / 概要

| Item / 項目 | Status / 状況 |
|---|---|
| Language / 言語 | Kotlin only. The project has no Java sources and no Lombok. / Kotlin のみ。Java ソースと Lombok は無い |
| Minecraft | 1.20.1 to 26.3 (target range). Startup verified on 1.20.1, 1.20.6 and 26.3. / 1.20.1〜26.3 が対応目標。起動は 1.20.1・1.20.6・26.3 で確認 |
| Servers / サーバー | Paper and Folia. The release JAR declares `folia-supported: true` and needs no compatibility layer. / Paper と Folia。配布用 JAR は `folia-supported: true` を宣言し、互換レイヤーを必要としない |
| Server internals / 内部実装 | No NMS or CraftBukkit references. CI checks the JAR and its compile dependencies. / NMS・CraftBukkit を参照しない。CI が JAR とコンパイル依存を検査する |
| UI | NegiLib API 1.22 inventory documents for Java and Bedrock clients. / NegiLib API 1.22 のインベントリ表示を Java・Bedrock 共通で使う |
| Required plugins / 必須プラグイン | NegiLib (`depend`). QuickShop does not load without it. / NegiLib（`depend`）。無い場合は読み込まれない |
| Optional plugins / 任意プラグイン | PacketEvents for virtual item displays (`display-type: 2`). Without it, shops use real item displays. / 仮想アイテム表示（`display-type: 2`）には PacketEvents。無い場合は実アイテム表示 |

## Build / ビルド

Use JDK 25 and Maven. The output targets Java 17 bytecode.

JDK 25 と Maven を使う。出力は Java 17 向けのバイトコードとする。

```bash
mvn -DskipTests clean package
```

The plugin is `target/QuickShop.jar`. The repository no longer contains third-party JARs under `lib/`. Spartan is resolved from Modrinth Maven. BlocksHub and TheNewEconomy 0.1.1 have no usable Maven artifacts, so their public APIs are looked up at runtime.

生成物は `target/QuickShop.jar`。リポジトリの `lib/` に第三者 JAR は無い。Spartan は Modrinth Maven から取得する。BlocksHub と TheNewEconomy 0.1.1 は利用できる Maven 成果物が無いため、公開 API を実行時に解決する。

## Trades on Folia / Folia での取引

A trade runs as a staged session with a trade ID. The player's inventory is handled on the player's entity scheduler, the shop chest on the shop's region scheduler, and economy calls on a single economy queue. Trades work when the player and the shop are in different regions. The distance limit is still checked when the trade starts.

取引は取引 ID を持つ段階的なセッションとして実行する。プレイヤーのインベントリはプレイヤーのエンティティスケジューラ、ショップのチェストはショップのリージョンスケジューラ、経済処理は単一の経済キューで扱う。プレイヤーとショップが別のリージョンにあっても取引できる。距離制限は取引開始時に確認する。

- Items taken from the chest or the player are held in escrow until the trade completes or is reversed. Each shop and each player has at most one trade in progress.
- The economy queue runs on the global region scheduler. On Paper this is the main thread, which Vault-style economy plugins expect. On Folia it serializes economy calls without blocking region threads.
- If the economy has not answered after 30 seconds, the player is told the trade is still processing. The trade is not treated as failed and is not refunded or retried because of the timeout.
- Each stage is appended to `plugins/QuickShop/trade-journal/`. Items that cannot be returned to an offline player are stored under `trade-journal/pending/` and delivered on the next join. Unresolved trades found at startup are moved to `trade-journal/unresolved/` and reported with a SEVERE log entry.
- Full atomicity across the economy plugin and world inventories is not possible. When a reversal fails, the journal and a SEVERE log entry record the details for an administrator.

- チェストまたはプレイヤーから取り出した品物は、取引の完了または取り消しまで預かる。進行中の取引は、ショップごと・プレイヤーごとに 1 件までとする。
- 経済キューはグローバルリージョンのスケジューラで動く。Paper ではメインスレッドで動き、Vault 系の経済プラグインの前提に合う。Folia ではリージョンスレッドを止めずに経済処理を直列化する。
- 30 秒経っても経済処理が終わらない場合は、処理中であることをプレイヤーに通知する。タイムアウトを理由に失敗扱い・返金・再試行はしない。
- 各段階は `plugins/QuickShop/trade-journal/` に追記する。オフラインのプレイヤーへ返せない品物は `trade-journal/pending/` に保存し、次回参加時に渡す。起動時に見つかった未解決の取引は `trade-journal/unresolved/` へ移し、SEVERE ログで通知する。
- 経済プラグインとワールドのインベントリにまたがる完全な原子性は保証できない。取り消しに失敗した場合は、ジャーナルと SEVERE ログに管理者向けの詳細を残す。

## Verification record / 確認記録

The same release JAR was placed unchanged in each server, started until `Done`, and stopped with `stop`, using Java 25. QuickShop wrote no `ERROR` lines or exceptions in any of these runs.

同一の配布用 JAR を変更せずに各サーバーへ配置し、Java 25 で `Done` まで起動して `stop` で停止した。いずれの実行でも QuickShop の `ERROR` 行と例外は無かった。

| Environment / 環境 | Other plugins / 同時導入 | Result / 結果 |
|---|---|---|
| Paper 1.20.1 build 196 | NegiLib 1.22, PacketEvents 2.14.0, EssentialsX 2.22.0, VaultUnlocked 2.20.3 | Started and stopped; EssentialsX economy selected. EssentialsX itself reported the server version as unsupported. / 起動・停止。EssentialsX 経済を選択。EssentialsX 自身が非対応バージョンの警告を出した |
| Paper 1.20.6 | Same as above / 同上 | Started and stopped / 起動・停止 |
| Paper 26.3 | NegiLib 1.22, PacketEvents 2.14.0, ExyliaEconomy, VaultUnlocked 2.20.3 | Started and stopped with virtual displays (`display-type: 2`) / 仮想表示（`display-type: 2`）で起動・停止 |
| Folia 26.3 build 28 | Same as Paper 26.3 / Paper 26.3 と同じ | Started and stopped without a compatibility layer; NegiLib reported `enabled on FOLIA` / 互換レイヤーなしで起動・停止。NegiLib は `enabled on FOLIA` |
| Paper 1.20.1 without NegiLib / NegiLib なし | PacketEvents, EssentialsX, VaultUnlocked | Paper refused to load QuickShop with `Unknown/missing dependency plugins: [NegiLib]` / Paper が `Unknown/missing dependency plugins: [NegiLib]` で読み込みを拒否 |

GitHub Actions (`Maven build`) builds the plugin, runs `ListenerContainerTest`, `InteractUtilTest` and `UtilTest`, checks the plugin descriptor in the JAR, and checks the JAR and its compile dependencies for Minecraft server implementation references. It does not upload the JAR.

GitHub Actions の `Maven build` は、プラグインのビルド、`ListenerContainerTest`・`InteractUtilTest`・`UtilTest` の実行、JAR 内の記述子の確認、JAR とコンパイル依存に Minecraft サーバー実装への参照が無いかの検査を行う。JAR はアップロードしない。

## Not verified / 未確認

- Shop creation, buying, selling and the NegiLib inventory UI with real Java Edition or Bedrock Edition clients, including cross-region trades on Folia.
- Minecraft versions other than 1.20.1, 1.20.6 and 26.3.
- Upgrading from existing QuickShop data, MySQL databases, and the external protection and economy plugin integrations.
- Behaviour under load, during server crashes, and with economy plugins that do not answer.

- 実際の Java Edition・Bedrock Edition クライアントによるショップ作成・購入・売却と NegiLib インベントリ UI の操作（Folia でのリージョン間取引を含む）。
- 1.20.1・1.20.6・26.3 以外の Minecraft バージョン。
- 既存の QuickShop データからの更新、MySQL、外部の保護・経済プラグイン連携。
- 負荷時、サーバーのクラッシュ時、応答しない経済プラグインがある場合の挙動。

## Known limits / 既知の制約

- NegiLib 1.22 supports Paper 1.20.1 or newer, so Minecraft 1.20 (1.20.0) cannot run this fork.
- An economy plugin call that never returns stops the single economy queue, and the affected shop and player stay locked. Timed-out trades are recorded as unknown and are not refunded automatically.
- Economy plugins that must run on a specific player's thread do not work correctly from the Folia global region. The external economy APIs used here (Vault, TheNewEconomy, GemsEconomy) did not show such a requirement.
- On Folia, these integrations are not used because their APIs read data that is only safe on the main thread: GriefPrevention, PlotSquared, Factions, FabledSkyblock, IridiumSkyblock, SuperiorSkyblock2, LWC, BlocksHub and ClearLag. If one of the protection integrations is enabled in the configuration, shop creation and trading are refused until it is disabled with `integration.<name>.enable: false`. OpenInv ender chest shops cannot trade on Folia.
- Shop creation still requires the player and the clicked block to be in the same region, because the block and protection checks run on the clicking player's thread.
- Real item displays are not saved with the world. Displays left by older versions are removed on the next load.
- If several server processes share one data folder, pending trade items can be delivered twice. This layout is not supported.

- NegiLib 1.22 の対応は Paper 1.20.1 以降なので、Minecraft 1.20（1.20.0）ではこのフォークを使えない。
- 応答しない経済プラグインがあると、単一の経済キューが止まり、該当するショップとプレイヤーのロックも解けない。タイムアウトした取引は「不明」として記録し、自動では返金しない。
- 特定のプレイヤーのスレッドで動く必要がある経済プラグインは、Folia のグローバルリージョンからは正しく動かない。本フォークが使う外部経済 API（Vault、TheNewEconomy、GemsEconomy）にはそのような要件は見当たらなかった。
- Folia では、メインスレッドでしか安全に読めないデータを扱うため、次の連携を使わない: GriefPrevention、PlotSquared、Factions、FabledSkyblock、IridiumSkyblock、SuperiorSkyblock2、LWC、BlocksHub、ClearLag。保護連携が設定で有効になっている場合、`integration.<name>.enable: false` で無効にするまでショップの作成と取引を拒否する。OpenInv のエンダーチェストショップは Folia では取引できない。
- ショップ作成では、クリックしたブロックとプレイヤーが同じリージョンにある必要がある。ブロックと保護の確認をクリックしたプレイヤーのスレッドで行うためである。
- 実アイテム表示はワールドと一緒に保存しない。旧バージョンが残した表示は次回の読み込み時に除去する。
- 複数のサーバープロセスで 1 つのデータフォルダを共有すると、受け取り待ちの品物が二重に渡されることがある。この構成は対象外とする。

## Kotlin runtime / Kotlin ランタイム

`kotlin-stdlib` 2.4.21 is bundled without relocation. NegiLib Runtime bundles its own unrelocated Kotlin standard library. Paper loads each plugin's own classes first, and no Kotlin standard library type appears in the NegiLib API methods that QuickShop calls or implements (checked with `javap`), so the two copies do not meet at a shared type. Relocating the standard library was not adopted because it would rename Kotlin types in any future NegiLib call that uses them. OkHttp's transitive Kotlin 1.5 `kotlin-stdlib-jdk7`/`jdk8`/`common` artifacts are excluded because their classes are part of `kotlin-stdlib` since Kotlin 1.8.

`kotlin-stdlib` 2.4.21 を relocation せずに同梱する。NegiLib Runtime も独自の Kotlin 標準ライブラリを relocation せずに同梱している。Paper は各プラグインのクラスを自分の JAR から先に読み込み、QuickShop が呼び出す・実装する NegiLib API のメソッドには Kotlin 標準ライブラリの型が現れない（`javap` で確認）。そのため 2 つのコピーが共有の型として出会うことはない。標準ライブラリの relocation は採用しなかった。今後 Kotlin の型を使う NegiLib API を呼んだ場合に、型名が変わって互換性が壊れるためである。OkHttp が推移的に持ち込む Kotlin 1.5 の `kotlin-stdlib-jdk7`・`jdk8`・`common` は、Kotlin 1.8 以降 `kotlin-stdlib` に統合されているので除外した。

## License and distribution / ライセンスと配布

Binary releases are on hold. The final decision belongs to the repository owner. This section records the findings and the options. It is not a legal opinion.

バイナリの配布は保留している。最終判断はリポジトリ所有者が行う。この節は調査結果と選択肢の記録であり、法的な見解ではない。

### Findings / 調査結果

- **QuickShop and the NegiLib API.** QuickShop compiles against `org.mituba01:negilib-api:1.22` as a `provided` dependency and does not bundle it. The API is LGPL-3.0-only. LGPLv3 is GPLv3 with additional permissions, so using the API from a GPL-3.0-or-later program raises no conflict by itself.
- **QuickShop and NegiLib Runtime.** At runtime QuickShop obtains NegiLib's `NegiLibService` from Bukkit's ServicesManager, passes it UI documents, and receives callbacks through `UiSessionListener`. The two share a JVM and exchange data structures and control flow. QuickShop declares `depend: [NegiLib]` and does not start without it.
- **GPLv3 section 1.** Corresponding Source includes the source of "shared libraries and dynamically linked subprograms that the work is specifically designed to require, such as by intimate data communication or control flow between those subprograms and other parts of the work." A required, non-public NegiLib Runtime is a case where this definition may apply.
- **GPLv3 sections 5 and 6.** Conveying modified source (section 5) and object code (section 6) both require the work to be licensed as a whole under GPLv3, and object code must be accompanied by its Corresponding Source. Whether NegiLib Runtime counts as part of the work or as a separate program has not been determined.
- **GPLv3 section 7.** Additional permissions, such as a linking exception, can only be granted by the copyright holders of the material concerned. The upstream LICENSE, README and source contain no additional permission. The fork owner can grant permissions only for code they wrote, not for upstream code.
- **Alternative implementation.** Because the NegiLib API is public, a free (GPL-compatible) implementation of the API could be written. If QuickShop could run on such an implementation, it would be less clearly "specifically designed to require" the non-public runtime. No such implementation exists today.

- **QuickShop と NegiLib API。** QuickShop は `org.mituba01:negilib-api:1.22` を `provided` 依存としてコンパイルし、同梱しない。API は LGPL-3.0-only である。LGPLv3 は GPLv3 に追加の許可を加えたものなので、GPL-3.0-or-later のプログラムから API を使うこと自体は抵触しない。
- **QuickShop と NegiLib Runtime。** 実行時、QuickShop は Bukkit の ServicesManager から NegiLib の `NegiLibService` を取得し、UI ドキュメントを渡し、`UiSessionListener` 経由でコールバックを受け取る。両者は同じ JVM 上でデータ構造と制御を受け渡す。QuickShop は `depend: [NegiLib]` を宣言し、NegiLib が無いと起動しない。
- **GPLv3 第1条。** 対応ソースには「作品が必要とするよう特に設計された共有ライブラリおよび動的リンクのサブプログラム（そのサブプログラムと作品の他の部分との間の密接なデータのやり取りや制御の流れによるもの等）」のソースが含まれる。必須かつ非公開の NegiLib Runtime は、この定義が当てはまり得る場合にあたる。
- **GPLv3 第5条・第6条。** 改変したソースの頒布（第5条）とオブジェクトコードの頒布（第6条）は、いずれも作品全体を GPLv3 で許諾することを求め、オブジェクトコードには対応ソースを添える必要がある。NegiLib Runtime が作品の一部か、別個のプログラムかは確定していない。
- **GPLv3 第7条。** リンク例外などの追加の許可は、その部分の著作権者だけが与えられる。上流の LICENSE・README・ソースには追加の許可が無い。フォークの所有者が許可を与えられるのは自分が書いたコードだけで、上流のコードには与えられない。
- **代替実装。** NegiLib API は公開されているので、GPL と両立する自由な API 実装を作ることはできる。QuickShop がそのような実装でも動くなら、非公開 Runtime を「必要とするよう特に設計された」とは言いにくくなる。現時点でそのような実装は無い。

### Options for the owner / 所有者が選べる選択肢

1. Keep binary distribution on hold and publish source only (current state).
2. Publish the NegiLib Runtime source under a GPL-compatible license.
3. Provide a free implementation of the NegiLib API that QuickShop can run on, and document it as a supported runtime.
4. Ask the upstream copyright holders for a linking exception. This is impractical because QuickShop-Reremake has many contributors.
5. Seek legal advice before distributing binaries.

Making NegiLib optional again is excluded by the project's requirements.

1. バイナリ配布を保留し、ソースのみ公開する（現状）。
2. NegiLib Runtime のソースを GPL と両立するライセンスで公開する。
3. QuickShop が動作する自由な NegiLib API 実装を用意し、対応ランタイムとして明記する。
4. 上流の著作権者にリンク例外を求める。QuickShop-Reremake は貢献者が多く、現実的ではない。
5. バイナリ配布の前に法的助言を受ける。

NegiLib を任意依存へ戻すことは、本プロジェクトの要件により選択肢から除く。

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
