# Fork status / フォークの状況

This page records how this fork of QuickShop-Reremake was verified and what remains unverified. The README keeps the upstream content and links here for details.

このページは、QuickShop-Reremake の本フォークで実施した確認と、未確認の事項を記録する。README は上流の内容を維持し、詳細はこのページに置く。

## Verification record / 確認記録

The JAR built from commit `1654a9e4f` (`target/QuickShop.jar`) was placed unchanged in each server. Each server started, reached `Done`, and was stopped with `stop`. The logs contained no `ERROR` lines or exceptions.

コミット `1654a9e4f` からビルドした `target/QuickShop.jar` を、変更せずに各サーバーへ配置した。いずれのサーバーも起動して `Done` に達し、`stop` で停止した。ログに `ERROR` 行と例外は無かった。

| Environment / 環境 | Plugins / 同時導入 | Result / 結果 |
|---|---|---|
| Paper 1.20.6, Java 25 | NegiLib 1.22, PacketEvents 2.14.0, EssentialsX, VaultUnlocked | Started and stopped; database initialized; EssentialsX economy selected / 起動・停止、DB 初期化、EssentialsX 経済を選択 |
| Paper 26.3, Java 25 | NegiLib 1.22, PacketEvents 2.14.0, ExyliaEconomy, VaultUnlocked | Started and stopped with real and virtual (`display-type: 2`) displays / 実表示・仮想表示（`display-type: 2`）の両方で起動・停止 |
| Folia 26.3 build 28, Java 25 | NegiLib 1.22, PacketEvents 2.14.0, ExyliaEconomy, VaultUnlocked | Started and stopped with the release JAR and no compatibility layer; NegiLib reported `enabled on FOLIA` / 配布用 JAR のまま互換レイヤーなしで起動・停止。NegiLib は `enabled on FOLIA` |
| Paper 1.20.6 without NegiLib / NegiLib なし | PacketEvents, EssentialsX, VaultUnlocked | Paper refused to load QuickShop with `Unknown/missing dependency plugins: [NegiLib]` / Paper が `Unknown/missing dependency plugins: [NegiLib]` で QuickShop を読み込まない |

GitHub Actions (`Maven build`) builds the plugin, runs `ListenerContainerTest`, `InteractUtilTest` and `UtilTest`, and checks the JAR and its compile dependencies for Minecraft server implementation references.

GitHub Actions の `Maven build` は、プラグインのビルド、`ListenerContainerTest`・`InteractUtilTest`・`UtilTest` の実行、JAR とコンパイル依存に Minecraft サーバー実装への参照が無いかの検査を行う。

## Not verified / 未確認

- Shop creation, buying, selling and the NegiLib inventory UI with real Java Edition or Bedrock Edition clients.
- Minecraft versions other than 1.20.6 and 26.3, including other 1.20.x releases.
- Upgrading from existing QuickShop data, MySQL databases, and the external protection and economy plugin integrations.
- Behaviour of trades on Folia under load or across region boundaries.

- 実際の Java Edition・Bedrock Edition クライアントによるショップ作成・購入・売却と NegiLib インベントリ UI の操作。
- 1.20.6 と 26.3 以外の Minecraft バージョン（他の 1.20.x を含む）。
- 既存の QuickShop データからの更新、MySQL、外部の保護・経済プラグイン連携。
- Folia 上での負荷時やリージョン境界をまたぐ取引の挙動。

## Known limits / 既知の制約

- NegiLib 1.22 supports Paper 1.20.1 or newer, so Minecraft 1.20 (1.20.0) cannot run this fork.
- Trades run only when the player is within five blocks of the shop and the shop and player are owned by the same region thread. Otherwise the trade is refused rather than split across regions.
- Economy calls are serialized by a lock. A provider that does not respond can hold a region thread for up to 10 seconds, and the thread safety of third-party economy plugins on Folia is not guaranteed.
- On Folia, real item displays in regions not owned by the stopping thread are left in the world at shutdown and removed as duplicates on the next start.
- The ClearLag and OpenInv integrations are not Folia-aware.

- NegiLib 1.22 の対応は Paper 1.20.1 以降なので、Minecraft 1.20（1.20.0）ではこのフォークを使えない。
- 取引は、プレイヤーがショップから 5 ブロック以内にいて、ショップとプレイヤーが同じリージョンスレッドに属する場合だけ実行する。条件を満たさない取引は、リージョンをまたいで分割せずに拒否する。
- 経済処理はロックで直列化する。応答しない経済プラグインがあると、リージョンスレッドが最大 10 秒止まる。他プラグインの経済処理が Folia 上でスレッド安全かは保証しない。
- Folia の停止時、停止処理のスレッドが所有しないリージョンの実アイテム表示はワールドに残り、次回起動時に重複として除去される。
- ClearLag と OpenInv の連携は Folia に対応していない。

## Distribution / 配布

Binary releases are on hold. QuickShop-Reremake is licensed under GPL-3.0-or-later by its upstream copyright holders. This fork requires the non-public NegiLib Runtime at startup. GPLv3 section 1 counts the source of dynamically linked subprograms that a work is specifically designed to require as part of its Corresponding Source. Whether distributing QuickShop object code with a required non-public runtime meets that condition has not been determined, and the LGPL-3.0-only license of the NegiLib API alone does not settle it. The source code remains available in this repository under the GPL.

バイナリの配布は保留している。QuickShop-Reremake は上流の著作権者により GPL-3.0-or-later で提供されており、本フォークは起動時に非公開の NegiLib Runtime を必須とする。GPLv3 第1条は、作品が必要とするよう特に設計された動的リンクのサブプログラムのソースを、対応ソースに含めている。非公開 Runtime を必須とする QuickShop のオブジェクトコード配布がこの条件を満たすかは確定しておらず、NegiLib API が LGPL-3.0-only であることだけでは判断できない。ソースコードは本リポジトリで GPL の条件のもと公開している。
