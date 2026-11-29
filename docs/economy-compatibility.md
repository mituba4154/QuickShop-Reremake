# 経済プロバイダーの実行条件

QuickShop は、残高照会・入金・出金・二者間送金・税・ショップ作成費・削除返金・維持費・管理者返金を、すべて共通の決済キュー（`EconomyDispatcher`）と `EconomyTransaction` で処理する。各アダプターの成功・拒否・例外は、共通の結果（成功、失敗、結果不明）に変換する。

## サービスの選び方

Vault 1 の登録済みサービスについては、対応する Vault 2 サービスを探す。サービス登録元のプラグインとプロバイダー名が一致し、`supportsAsync()` と `async()` が有効な場合は、VaultUnlocked の非同期 API を選ぶ。Vault 1 の従来の口座指定と互換性を保つため、口座は UUID で指定し、デフォルトのワールド・通貨を使う。公式 API が返す Future を待つのは、非同期キューのワーカーだけである。[VaultUnlocked API](https://github.com/TheNewEconomy/VaultUnlockedAPI) · [AsyncEconomy](https://github.com/TheNewEconomy/VaultUnlockedAPI/blob/master/src/main/java/net/milkbowl/vault2/economy/AsyncEconomy.java)

取引の生成時に、使う経済サービスを確定する。記録する識別情報は、アダプター、提供プラグインとそのバージョン、提供クラス、非同期経路の有無である。照合には、再起動後も変わらない部分（アダプター、提供プラグイン、提供クラス）を使う。動的プロキシで登録されたサービスは、クラス名が起動ごとに変わり得るので、実装するインターフェース名で識別する。プロバイダーの登録解除・交換が起きた場合は、古い取引の補償・返金を新しいプロバイダーへ送らない。起動時の自動復旧と管理者返金も、記録されたサービスと現在のサービスが一致する場合だけ実行する。

## 構成ごとの実行条件

| 構成 | 残高確認・入出金の実行条件 | 確認範囲 |
|---|---|---|
| VaultUnlocked、非同期対応サービスあり | UUID に対する残高照会・入金・出金を AsyncEconomy に委譲する。税口座が無ければ公開の口座作成 API を使う | API 定義を確認。プロバイダーとの売買は未検証 |
| Vault または VaultUnlocked の同期プロバイダー | Paper のメインスレッドで実行する。Folia では、版ごとに実装を確認した同期実行契約（`ProviderContracts`）を持つプロバイダーだけを決済キューから呼び、それ以外は拒否する | Paper の起動とサービス選択を確認 |
| EssentialsX | Vault 経由で、Paper の同期経路を使う。オフライン口座の入出金はプロバイダーの仕様に従う。EssentialsX は Folia 対応を宣言しておらず、Folia では起動しない | Paper 1.20.1・1.20.6 の起動とサービス選択を確認 |
| ExyliaEconomy 1.4.x | Vault 1 を動的プロキシで登録し、非同期 API は無い。`StoredCurrency` は残高の変更を自身のモニターで排他し、`ConcurrentHashMap` に保持し、DB への書き込みは非同期のキュー（`StoredEconomy.queue`）で行う。Vault 連携はワールド・エンティティ・リージョンの状態に触れない。この確認に基づき、Folia でも決済キュー（グローバルリージョンの単一スレッド）から同期 API を呼ぶ。読み込まれていない口座（オフライン）からの引き落としは、プロバイダー自身が拒否する | Paper 26.3・Folia 26.3 で選択を確認。Folia 26.3 で入金の成功を確認。[Vault 連携の実装](https://github.com/Exylia-Plugins/ExyliaEconomy/blob/v1.4.0/src/main/java/net/exylia/exyliaEconomy/manager/VaultBridge.java) |
| OpenEco 1.7.0 | VaultUnlocked AsyncEconomy を使う。税なしで支払者と受取者が異なる取引は、公開の送金 API を呼ぶ。課税ありでは入金を事前確認し、課税の成否を取引結果に反映する | Paper 26.3 と Folia 26.3 で非同期サービスの選択を確認。実クライアントでの売買は未検証。[非同期 API 実装](https://github.com/Alexteens24/OpenEco/blob/v1.7.0/src/main/java/dev/alexisbinh/openeco/economy/OpenEcoAsyncEconomy.java) · [残高更新処理](https://github.com/Alexteens24/OpenEco/blob/v1.7.0/src/main/java/dev/alexisbinh/openeco/service/EconomyOperations.java) |
| TheNewEconomy 0.1.1 | 直接アダプターは、実行時に公開 API を解決して Paper の同期経路で使う。Vault 経由の場合は、実際に提供された Vault 2 サービスで判定する | 直接アダプターの Folia 実行契約は確認できないため、Folia では拒否する |
| GemsEconomy | 直接アダプターは Paper の同期経路を使う。通貨・ワールドは既存の設定どおり | Folia の安全な実行契約は確認できないため、Folia では拒否する |
| 外部アドオンの経済コア | 既存の同期インターフェースを維持する。QuickShop 内の決済キューは、Folia の実行契約を確認できない実装を拒否する | アドオンごとの確認が必要 |

## 金額の検証

- 負数、NaN、無限大は、取引の生成時に拒否する。
- 経済サービスが表せない金額も拒否する。基準は、小数桁数を公開するサービスはその桁、それ以外は2桁として、倍精度で1単位未満を表せなくなる金額（2^53 / 10^桁）とする。
- 丸め方は従来どおりである。小数桁数を公開するサービスでは、税を丸め、その差額を受取額にする。

## 決済キュー

決済キューは待機256件、実行1件とする。非同期プロバイダーも同じキューで順番を保つ。これにより、同じ口座への並行操作と、残高確認から出金までの間の割り込みを防ぐ。並列化しないのは、外部プロバイダーが同じ口座への並列呼び出しを許すことを確認できないためである。

- 呼び出しが30秒を超えた場合は、新規受付を止め、まだ実行していない処理を取り消す。
- 実行中の処理には、再試行も、タイムアウトを理由とする返金も行わない。
- 非同期 Future の待機は最大30秒とする。待機期限を超えた場合は、Future が実際に完了するまで、同じプロバイダーの新規受付を止める。

維持費は、グローバルリージョンから1ティックあたり64件ずつショップのリージョンへ振り分ける。同時に経済処理中にするのは32件までとし、前の周期が終わっていなければ次の周期は見送る。

## 原子性の制約

出金・入金・課税を個別に呼ぶプロバイダーでは、他の操作と処理が重なる可能性がある。OpenEco 1.7.0 の二者間送金も、Minecraft の在庫操作と一体の永続トランザクションにはならない。各操作の結果を確定できない場合は、管理者による照合が必要になる。外部の経済サービスと Minecraft の保存データにまたがる完全な原子性は、QuickShop だけでは保証できない。

同期実行契約の追加には、そのプロバイダーの版の実装（残高の排他、永続化の方法、Bukkit の状態への依存）を確認する必要がある。宣言だけでは追加しない。TheNewEconomy 0.1.1（旧 TNE-Bukkit、アーカイブ済み）は Folia 対応を宣言しておらず、Folia では起動しない。GemsEconomy は Folia 対応の版と実行契約を確認できていない。いずれも直接アダプターの Folia 経路は拒否のままであり、QuickShop 単体では Folia に対応させられない。
