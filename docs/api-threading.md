# 公開 API のスレッド契約

Folia では、対象を所有するスレッドから同期 API を呼ぶ。位置に対しては RegionScheduler、プレイヤーやアイテムエンティティに対しては EntityScheduler を使う。所有権は呼び出し時に `Bukkit.isOwnedByCurrentRegion` で確かめる。[Paper・Folia 開発ガイド](https://docs.papermc.io/paper/dev/folia-support/)

| API | 実行条件 |
|---|---|
| `ShopManager#getShop(location, true)` | 座標による登録済みショップの検索。返却値のブロック・在庫へのアクセスには対象の所有権が必要 |
| `ShopManager#getShop(location)`、接続したショップを含む検索 | ブロックの種類などを読むため、位置と参照する隣接ブロックの所有権が必要 |
| `ShopManager#createShop` | 同期 API は対象ブロックと自動生成する看板の所有権を要求する。プレイヤー向けの作成経路は所有スレッド間で処理を引き継ぐ |
| `ShopManager#getTax` | ショップとオンラインプレイヤーを同時に所有する状態で呼ぶ。`SimpleShopManager#getTaxAsync` は権限確認をプレイヤー側で済ませ、税のイベントをショップ側で発火する |
| `ContainerShop#signs` | 現在のスレッドが所有する看板を返す。看板の更新は `setSignText` が対象リージョンへ引き継ぐ |
| `Shop#delete`、価格・在庫を変更する操作 | ショップを所有するリージョン。独自 Shop は実装がアクセスするプレイヤーと対象インベントリの所有権も必要 |
| `EconomyTransaction#commit` と `rollback` | 従来の Vault を直接呼ぶ場合は Paper のメインスレッド。Folia 上の VaultUnlocked は `commitAsync`、`failSafeCommitAsync` と `compensateCompletedTransactionAsync` を使う |
| `EconomyTransaction` の生成 | 生成時に使う経済サービスを確定し、以後の決済・補償はそのサービスでなければ実行しない。負数・NaN・無限大と、経済サービスの精度で表せない金額は拒否する（確認段階の失敗） |
| `/qs tradestatus` の返金・照合 | コンソールから実行する。記録の読み書きは取引記録の専用スレッド、入出金は決済キューで行う。完了メッセージはグローバルリージョンから送る |
| `/qs reload` | 設定ファイルの解析と検証は非同期スレッド、反映はグローバルリージョンで行う。失敗した場合は元の設定へ戻す。取引は開始時に確定した価格・税率・経済サービスで最後まで進む |

`OwnerThreads.atLocation` と `forPlayer` は、すでに所有権を持つ場合に処理を直接実行する。別スレッドへ送る場合は、チャンクの状態、ショップの差し替え、プレイヤーの切断を実行時に確認する。経済処理の Future の完了スレッドはプロバイダーの契約に依存する。完了コールバックでワールドやプレイヤーに触れる前に、対象の所有スレッドへ戻す。

`PlayerShopClickEvent` はプレイヤーのスレッドで発火する。価格・購入イベントはショップ側、看板更新イベントは看板側で発火する。イベントにプレイヤーとショップの参照が含まれる場合も、両者の所有権を取得できるとは限らない。公開イベントを利用する外部アドオンの動作確認は個別に必要である。
