# 経済プロバイダーの実行条件

QuickShop は登録済みの Vault 1 サービスに対応する Vault 2 サービスを探す。サービス登録元のプラグインとプロバイダー名の一致を確認し、`supportsAsync()` と `async()` が有効な場合に VaultUnlocked の非同期 API を選ぶ。Vault 1 の従来の口座指定と互換性を保つため、UUID を指定し、デフォルトのワールド・通貨を使う。公式 API が提供する Future を待つのは非同期キューのワーカーだけである。[VaultUnlocked API](https://github.com/TheNewEconomy/VaultUnlockedAPI) · [AsyncEconomy](https://github.com/TheNewEconomy/VaultUnlockedAPI/blob/master/src/main/java/net/milkbowl/vault2/economy/AsyncEconomy.java)

| 構成 | 残高確認・入出金の実行条件 | 確認範囲 |
|---|---|---|
| VaultUnlocked、非同期対応サービスあり | UUID に対する残高照会・入金・出金を AsyncEconomy に委譲する。税口座が無ければ公開の口座作成 API を使う | API 定義を確認。プロバイダーとの売買は未検証 |
| Vault または VaultUnlocked の同期プロバイダー | Paper のメインスレッド。同期 API の Folia 実行条件を確認できない構成では、型付き決済キューが操作を拒否する | Paper の起動・サービス選択を確認 |
| EssentialsX | Vault 経由。Paper の同期経路を使う。オフライン口座の入出金はプロバイダーの仕様に従う | Paper の起動・サービス選択を確認 |
| ExyliaEconomy 1.4.0 | Vault 1 を登録する。同期 Vault の引き落としは残高をローカルに読み込んだ口座を要求する。この版を使った Folia 構成では有料決済の経路を選べない | 起動と Vault 1 選択を確認。[Vault 連携の実装](https://github.com/Exylia-Plugins/ExyliaEconomy/blob/v1.4.0/src/main/java/net/exylia/exyliaEconomy/manager/VaultBridge.java) |
| OpenEco 1.7.0 | VaultUnlocked AsyncEconomy を使う。税なしで支払者・受取者が異なる取引は公開の送金 API を呼ぶ。課税ありでは入金を事前確認し、課税の成否を取引結果に反映する | Folia 26.3 で非同期サービス選択を確認。実クライアントでの売買は未検証。[非同期 API 実装](https://github.com/Alexteens24/OpenEco/blob/v1.7.0/src/main/java/dev/alexisbinh/openeco/economy/OpenEcoAsyncEconomy.java) · [残高更新処理](https://github.com/Alexteens24/OpenEco/blob/v1.7.0/src/main/java/dev/alexisbinh/openeco/service/EconomyOperations.java) |
| TheNewEconomy 0.1.1 | 直接アダプターは Paper の同期経路。Vault 経由の場合は、実際に提供された Vault 2 サービスで判定する | 直接アダプターの Folia 実行契約は未確認 |
| GemsEconomy | 直接アダプターは Paper の同期経路。設定する通貨・ワールドの既存仕様を使う | Folia の安全な実行契約は未確認 |
| 外部アドオンの経済コア | 既存の同期インターフェースを維持する。QuickShop 内の型付き決済キューは Folia の契約を確認できない実装を拒否する | アドオンごとの確認が必要 |

決済キューは待機256件・実行1件とする。非同期プロバイダーも同じキューで順番を保つ。呼び出しが30秒を超えた場合は新規受付を止め、まだ実行していない処理を取り消す。実行中の処理には、再試行やタイムアウトに基づく返金を行わない。Vault サービスの登録解除・交換が発生した場合は、古い取引の補償を新しいプロバイダーへ送らない。

出金、入金、課税を個別に呼ぶプロバイダーでは、他の操作と処理が重なる可能性がある。OpenEco 1.7.0 の二者間送金も、Minecraft の在庫操作と一体の永続トランザクションにはならない。非同期 Future の待機は最大30秒とする。待機期限を超えた場合は、Future が実際に完了するまで同じプロバイダーの新規受付を止める。各操作の実行結果が確定できない場合は管理者による照合が必要になる。専用スレッドを要求するプロバイダーと、安全な同期グローバル実行を明示するプロバイダーへの個別対応は未実装である。
