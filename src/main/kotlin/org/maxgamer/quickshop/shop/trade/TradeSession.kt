/*
 * This file is a part of project QuickShop, the name is TradeSession.kt
 *  Copyright (C) PotatoCraft Studio and contributors
 *
 *  This program is free software: you can redistribute it and/or modify it
 *  under the terms of the GNU General Public License as published by the
 *  Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT
 *  ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 *  FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 *  for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <http://www.gnu.org/licenses/>.
 *
 */

package org.maxgamer.quickshop.shop.trade

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.bukkit.Location
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.shop.ShopInventoryTransfer
import org.maxgamer.quickshop.util.Util
import java.util.UUID

/** 取引の向き。名前はプレイヤーから見た動作 */
enum class TradeKind {
    /** プレイヤーが販売ショップから買う（SimpleShopManager#actionSell） */
    PLAYER_BUYS,

    /** プレイヤーが買い取りショップへ売る（SimpleShopManager#actionBuy） */
    PLAYER_SELLS
}

/** 処理段階。どのスレッドで何をしているかを表し、段階が変わるたびにジャーナルへ記録する */
enum class TradeStage {
    /** プレイヤー段: 入力・権限・距離・所持数の確認（売る場合は預かりの取り出しまで） */
    PLAYER_CHECK,

    /** ショップ段: 存在・スナップショット一致・在庫/空きの確認、ShopPurchaseEvent と金額確定（買う場合は預かりの取り出しまで） */
    SHOP_CHECK,

    /** 取り出し予定の品物を永続化し、所有スレッドで在庫を再確認する。 */
    RESERVING,

    /** 経済段: 経済キューで決済中 */
    SETTLING,

    /** 決済後、預かりを受け取り側（買う場合はプレイヤー、売る場合はチェスト）へ渡している */
    DELIVERING,

    /** 決済の取り消し中（経済キュー） */
    COMPENSATING,

    /** 預かりを元の持ち主へ戻している */
    RETURNING,

    /** 成立した */
    COMPLETED,

    /** 成立せずに終わった（預かりは戻した） */
    FAILED,

    /** サーバー停止などで途中で打ち切った */
    ABORTED
}

/** 決済結果 */
enum class Settlement {
    NOT_EXECUTED,

    /** 経済キューへ投入済みで結果待ち */
    PENDING,
    SUCCEEDED,
    FAILED,

    /** 結果が分からない（時間内に返らない、実行中に停止した、プロバイダーが例外を投げたなど）。自動では返金・再試行しない */
    UNKNOWN
}

/** 補償（決済の取り消し）の状態 */
enum class Compensation {
    NONE,
    PENDING,
    SUCCEEDED,

    /** 取り消しが一部または全部失敗した。管理者による照合が必要 */
    FAILED
}

/** 品物が最終的に渡った側。管理者返金で「支払った側が品物を受け取っていないか」を判定する */
enum class GoodsDestination {
    /** まだどこにも渡っていない（預かり中・不明を含む） */
    NONE,

    /** 取引者（インベントリまたは取引者の受け取り待ち） */
    TRADER,

    /** ショップ側（チェストまたは所有者の受け取り待ち） */
    SHOP,

    /** 在庫を数えない無制限ショップが品物を消費した */
    CONSUMED
}

/**
 * 決済の状態（指示書の 7 区分）。[Settlement] と [Compensation]、照合要否から導く。
 * タイムアウト・例外・キャンセルは FAILED ではなく UNKNOWN として扱う。
 */
enum class SettlementState {
    NOT_EXECUTED, RUNNING, SUCCEEDED, FAILED, UNKNOWN, REFUNDED, RECONCILE
}

/** 預かり品の出どころ */
enum class EscrowOrigin {
    NONE,

    /** チェストから取り出した（プレイヤーが買う） */
    SHOP,

    /** プレイヤーのインベントリから取り出した（プレイヤーが売る） */
    PLAYER
}

/**
 * 取引開始時のショップの状態。段階ごとにこれと比べ、取引中の価格変更・差し替えなどを検出する。
 */
class ShopSnapshot(shop: Shop) {
    val owner: UUID = shop.owner
    val type: ShopType = shop.shopType
    val price: Double = shop.price
    val currency: String? = shop.currency
    val unlimited: Boolean = shop.isUnlimited
    val counting: Boolean = shop.isAlwaysCountingContainer
    val item: ItemStack = shop.item.clone()

    /** 在庫を数えない無制限ショップ（チェストを使わない） */
    val virtualStock: Boolean
        get() = unlimited && !counting

    fun matches(shop: Shop): Boolean =
        owner == shop.owner && type == shop.shopType && price == shop.price && currency == shop.currency &&
            unlimited == shop.isUnlimited && counting == shop.isAlwaysCountingContainer &&
            item == shop.item
}

/**
 * 一件の取引の状態。段階はプレイヤー・ショップ・経済キューの各スレッドを順に渡り歩くが、同時に複数のスレッドが
 * 触ることはない（ハンドオフはスケジューラ経由）。停止処理だけが別スレッドから読むので、変更は [lock] の中で行う。
 *
 * 複数の外部システム（ワールドのインベントリと経済プラグイン）にまたがる取引は完全な原子性を保証できない。
 * 代わりに各段階の前提を所有スレッドで確認し直し、失敗したら補償し、補償できなかったものはジャーナルに残す。
 */
class TradeSession(
    val kind: TradeKind,
    val trader: UUID,
    /**
     * 開始時に渡されたインベントリ。イベント（ShopPurchaseEvent など）にはこれを渡す。
     * Folia でプレイヤーと別リージョンのショップの取引では、ショップのスレッドからこの中身に触れてはいけない。
     */
    val inventory: Inventory,
    /** プレイヤー本人のインベントリを使う取引か（false ならアドオンから渡された独自のインベントリで、ショップのスレッドで扱う） */
    val usesPlayerInventory: Boolean,
    val shop: Shop,
    val info: Info,
    val economy: AbstractEconomy,
    val amount: Int
) {
    val id: UUID = UUID.randomUUID()
    val location: Location = shop.location.clone()
    val shopKey: UUID = shop.runtimeRandomUniqueId
    val snapshot = ShopSnapshot(shop)
    val createdAt: Long = System.currentTimeMillis()
    val lock = Any()

    /** 移動するアイテムの総数（商品のまとまり数 × 1 まとまりの個数） */
    val units: Int = Math.multiplyExact(amount, snapshot.item.amount)

    @Volatile
    var stage: TradeStage = TradeStage.PLAYER_CHECK

    @Volatile
    var settlement: Settlement = Settlement.NOT_EXECUTED

    @Volatile
    var compensation: Compensation = Compensation.NONE

    @Volatile
    var escrowOrigin: EscrowOrigin = EscrowOrigin.NONE

    /** 預かり品がどのインベントリにも入っておらず、このセッションだけが持っている */
    @Volatile
    var escrowHeld: Boolean = false

    @Volatile
    var escrow: List<ItemStack> = emptyList()
        private set

    /** ジャーナル用に Util.serialize した預かり品（取り出したスレッドで作る） */
    @Volatile
    var escrowYaml: List<String> = emptyList()
        private set

    @Volatile
    var total: Double = 0.0

    internal var taxExemptions: org.maxgamer.quickshop.shop.SimpleShopManager.TaxExemptions? = null

    @Volatile
    var taxModifier: Double = 0.0

    @Volatile
    var transaction: EconomyTransaction? = null

    /** 経済キューで決済を実行し始めたか（停止時に「未実行」と「不明」を見分ける） */
    @Volatile
    var economyStarted = false

    @Volatile
    var economyFinished = false

    @Volatile
    var compensationStarted = false

    @Volatile
    var compensationFinished = false

    /** 決済で使う口座（ショップのスレッドで解決する。ShopTaxAccountGettingEvent を発火するため） */
    @Volatile
    var payer: UUID? = null

    @Volatile
    var payee: UUID? = null

    @Volatile
    var taxAccount: org.maxgamer.quickshop.economy.Trader? = null

    /** 開始時の在庫（買う場合）または空き（売る場合）。在庫切れ・満杯の通知に使う */
    @Volatile
    var shopCapacityBefore = 0

    /** 管理者による照合が必要な状態になった */
    @Volatile
    var needsAttention = false

    @Volatile
    var note: String? = null

    /** Shop が ContainerShop 以外（アドオン独自）の場合は預かりを使わず、ショップ段で従来の移動を行う */
    @Volatile
    var legacyTransfer = false

    internal var playerReservation: ShopInventoryTransfer.Reservation? = null

    fun planEscrow(origin: EscrowOrigin, items: List<ItemStack>) {
        val stacks = items.map { it.clone() }
        val serialized = stacks.map { Util.serialize(it) }
        synchronized(lock) {
            stage = TradeStage.RESERVING
            escrow = stacks
            escrowYaml = serialized
            escrowOrigin = origin
        }
    }

    /** 品物が最終的な行き先（インベントリ・チェスト・受け取り待ち）に渡った */
    @Volatile
    var itemsDelivered = false

    @Volatile
    var goodsTo: GoodsDestination = GoodsDestination.NONE

    /** 品物を渡した。行き先を記録してから itemsDelivered を立てる */
    fun delivered(destination: GoodsDestination) {
        synchronized(lock) {
            goodsTo = destination
            itemsDelivered = true
        }
    }

    val settlementState: SettlementState
        get() = when {
            compensation == Compensation.SUCCEEDED -> SettlementState.REFUNDED
            settlement == Settlement.UNKNOWN || transaction?.outcomeUnknown == true -> SettlementState.UNKNOWN
            needsAttention || compensation == Compensation.FAILED -> SettlementState.RECONCILE
            settlement == Settlement.PENDING -> SettlementState.RUNNING
            settlement == Settlement.SUCCEEDED -> SettlementState.SUCCEEDED
            settlement == Settlement.FAILED -> SettlementState.FAILED
            else -> SettlementState.NOT_EXECUTED
        }

    @Volatile
    internal var pendingWrite = false

    @Volatile
    internal var inventoryOutcomeUnknown = false

    fun releaseEscrow() {
        synchronized(lock) { escrowHeld = false }
    }

    val terminal: Boolean
        get() = stage == TradeStage.COMPLETED || stage == TradeStage.FAILED || stage == TradeStage.ABORTED

    /** ジャーナルの一行分。最後の行だけで状態を復元できるよう、毎回すべての項目を書く */
    fun toJournal(): JsonObject = synchronized(lock) {
        JsonObject().apply {
            addProperty("time", System.currentTimeMillis())
            addProperty("id", id.toString())
            addProperty("kind", kind.name)
            addProperty("stage", stage.name)
            addProperty("settlement", settlement.name)
            addProperty("compensation", compensation.name)
            addProperty("trader", trader.toString())
            addProperty("shopOwner", snapshot.owner.toString())
            addProperty("world", location.world?.name)
            addProperty("x", location.blockX)
            addProperty("y", location.blockY)
            addProperty("z", location.blockZ)
            addProperty("amount", amount)
            addProperty("units", units)
            addProperty("price", snapshot.price)
            addProperty("total", total)
            addProperty("taxModifier", taxModifier)
            addProperty("currency", snapshot.currency)
            addProperty("escrowOrigin", escrowOrigin.name)
            addProperty("escrowHeld", escrowHeld)
            addProperty("itemsDelivered", itemsDelivered)
            addProperty("goodsTo", goodsTo.name)
            addProperty("settlementState", settlementState.name)
            addProperty("payer", payer?.toString())
            addProperty("payee", payee?.toString())
            addProperty("inventoryOutcomeUnknown", inventoryOutcomeUnknown)
            addProperty("pendingDeliveryIntent", pendingWrite)
            addProperty("virtualStock", snapshot.virtualStock)
            add("escrow", JsonArray().apply { escrowYaml.forEach { add(it) } })
            transaction?.let { transaction ->
                add("payment", transaction.toJournal())
                addProperty("economyStep", transaction.steps.name)
                addProperty("economyError", transaction.lastError)
                addProperty("economyOutcomeUnknown", transaction.outcomeUnknown)
                addProperty("withdrawalRefunded", transaction.withdrawalRefunded)
                addProperty("depositReclaimed", transaction.depositReclaimed)
                addProperty("taxReclaimed", transaction.taxReclaimed)
            }
            addProperty("closed", terminal)
            addProperty("resolved", terminal && !needsAttention && settlement != Settlement.UNKNOWN)
            note?.let { addProperty("note", it) }
        }
    }

    override fun toString(): String =
        "TradeSession(id=$id, kind=$kind, trader=$trader, shop=$location, amount=$amount, stage=$stage, " +
            "settlement=$settlement, compensation=$compensation, escrowOrigin=$escrowOrigin, escrowHeld=$escrowHeld)"
}
