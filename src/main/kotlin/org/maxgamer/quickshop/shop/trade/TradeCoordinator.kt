/*
 * This file is a part of project QuickShop, the name is TradeCoordinator.kt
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

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import org.maxgamer.quickshop.api.event.ShopSuccessPurchaseEvent
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.localization.LocalizedMessagePair
import org.maxgamer.quickshop.shop.ContainerShop
import org.maxgamer.quickshop.shop.ShopInventoryTransfer
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.util.CalculateUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * プレイヤーとショップが別々のリージョン（Folia）にあっても成立する、段階的な取引の進行役。
 *
 * 取引は次の段階に分かれ、各段階を対象の所有スレッドで実行し、実行時に前提を確認し直す。同期待機はしない。
 * - プレイヤー段（EntityScheduler）: プレイヤーのインベントリの確認と、預かり（escrow）の取り出し・受け渡し
 * - ショップ段（RegionScheduler）: ショップの存在・スナップショットとの一致・在庫/空き・ShopPurchaseEvent・チェストの出し入れ
 * - 経済段（EconomyDispatcher）: 決済と、その取り消し（補償）
 *
 * プレイヤーが販売ショップから買う: プレイヤー段 → ショップ段（チェストから預かる）→ 経済段 → プレイヤー段（受け渡し）→ ショップ段（通知・イベント・看板）
 * プレイヤーが買い取りショップへ売る: プレイヤー段（インベントリから預かる）→ ショップ段 → 経済段 → ショップ段（チェストへ入れる・通知・イベント）→ プレイヤー段（結果表示）
 *
 * 決済前に失敗したら預かりを元に戻す。決済後に失敗したら決済を取り消してから戻す。取り消し自体が失敗した場合は、
 * 支払った側に品物が渡るように振り分けて（通貨と品物の対応を保つ）SEVERE ログとジャーナルに残す。
 * ワールドのインベントリと外部の経済プラグインにまたがるため、完全な原子性は保証できない。
 *
 * ショップ単位・プレイヤー単位でそれぞれ同時に一件までに制限する（取り合いになったら待たずに断る）。
 */
class TradeCoordinator(private val plugin: QuickShop, private val manager: SimpleShopManager) {
    val journal = TradeJournal(plugin)
    private val byShop = ConcurrentHashMap<UUID, TradeSession>()
    private val byTrader = ConcurrentHashMap<UUID, TradeSession>()
    private val delivering: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    /** 受け取り待ちから取り出し、まだプレイヤーへ渡していない品物 */
    private val claimed = ConcurrentHashMap<UUID, List<TradeJournal.PendingItem>>()

    @Volatile
    private var stopping = false

    fun open() {
        journal.open()
    }

    /**
     * 取引を始める。[inventory] がプレイヤー本人のものならプレイヤー段はそのプレイヤーのスレッドで、
     * アドオンが渡した独自のインベントリならショップのスレッドで扱う。
     */
    fun start(kind: TradeKind, trader: UUID, inventory: Inventory, economy: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        if (stopping || !journal.accepting) {
            plugin.text().of(trader, "purchase-failed").send()
            return
        }
        // 前回の異常終了で照合待ちになった取引のショップは、管理者が照合を終えるまで取引しない
        if (journal.isUnderReview(shop.location)) {
            plugin.text().of(trader, "trade-under-review").send()
            return
        }
        val usesPlayerInventory = inventory is PlayerInventory && inventory.holder?.uniqueId == trader
        OwnerThreads.atLocation(plugin, shop.location, {
            if (!isValidTradeAmount(amount, shop.item.amount)) {
                plugin.text().of(trader, if (amount < 1) "negative-amount" else "purchase-failed").send()
                return@atLocation
            }
            val session = TradeSession(kind, trader, inventory, usesPlayerInventory, shop, info, economy, amount)
            session.legacyTransfer = shop !is ContainerShop
            if (!claim(session)) {
                plugin.text().of(trader, "trade-in-progress").send()
                return@atLocation
            }
            record(session)
            val next = {
                onTraderSide(session, { tradingInventory -> playerCheck(session, tradingInventory) },
                    { fail(session, "trader went offline") })
            }
            OwnerThreads.forPlayer(plugin, trader, { player ->
                session.taxExemptions = manager.taxExemptions(player)
                if (session.legacyTransfer && !Bukkit.isOwnedByCurrentRegion(session.location) && usesPlayerInventory) {
                    fail(session, "the add-on shop and player inventory require the same owning region")
                } else {
                    next()
                }
            }, {
                if (usesPlayerInventory) fail(session, "trader went offline") else next()
            })
        }, { plugin.text().of(trader, "chest-was-removed").send() })
    }

    // ---------------------------------------------------------------- 段階

    /** プレイヤー段: 所持数・空きの確認。売る場合はここでインベントリから預かる */
    private fun playerCheck(session: TradeSession, inventory: Inventory) {
        val shop = session.shop
        val prototype = session.snapshot.item
        val matches: (ItemStack) -> Boolean = if (session.legacyTransfer) shop::matches else { stack ->
            val template = prototype.clone().apply { amount = 1 }
            val item = stack.clone().apply { amount = 1 }
            plugin.itemMatcher.matches(template, item)
        }
        if (session.kind == TradeKind.PLAYER_BUYS) {
            val space = Util.countSpace(inventory, prototype, matches)
            if (session.amount > space) {
                plugin.text().of(session.trader, "not-enough-space", space.toString()).send()
                fail(session, "not enough space in the trader inventory")
                return
            }
        } else {
            val count = inventory.storageContents.sumOf {
                if (it == null || it.type.isAir || !matches(it)) 0 else it.amount
            } / prototype.amount
            if (session.amount > count) {
                plugin.text().of(session.trader, "you-dont-have-that-many-items", count.toString(),
                    MsgUtil.getTranslateText(prototype)).send()
                fail(session, "trader does not have the items")
                return
            }
            if (!session.legacyTransfer) {
                val reservation = ShopInventoryTransfer.planTake(inventory, session.units, matches)
                if (reservation == null) {
                    plugin.text().of(session.trader, "you-dont-have-that-many-items", count.toString(),
                        MsgUtil.getTranslateText(prototype)).send()
                    fail(session, "could not take the items from the trader")
                    return
                }
                session.playerReservation = reservation
            }
        }
        startShopCheck(session)
    }

    private fun startShopCheck(session: TradeSession) {
        onShop(session, { shopCheck(session) }, { returnEscrowAndFail(session, "the shop region is unavailable", "chest-was-removed") })
    }

    /** ショップ段: ショップの確認、在庫/空き、ShopPurchaseEvent と金額確定。買う場合はここでチェストから預かる */
    private fun shopCheck(session: TradeSession) {
        transition(session, TradeStage.SHOP_CHECK)
        val shop = session.shop
        val problem = shopProblem(session)
        if (problem != null) {
            returnEscrowAndFail(session, "shop check failed: $problem", problem)
            return
        }
        val buys = session.kind == TradeKind.PLAYER_BUYS
        if (shop is ContainerShop) {
            shop.withTradeCapacity(buys) { capacity ->
                onShop(session, { prepareShopTrade(session, capacity) },
                    { returnEscrowAndFail(session, "the shop region is unavailable", "chest-was-removed") })
            }
        } else {
            prepareShopTrade(session, if (buys) shop.remainingStock else shop.remainingSpace)
        }
    }

    private fun prepareShopTrade(session: TradeSession, available: Int) {
        val shop = session.shop
        val problem = shopProblem(session)
        if (problem != null) {
            returnEscrowAndFail(session, "shop changed while checking capacity", problem)
            return
        }
        val buys = session.kind == TradeKind.PLAYER_BUYS
        val capacity = if (available == -1) 10000 else available
        if (capacity < session.amount) {
            val key = if (buys) "shop-stock-too-low" else "shop-has-no-space"
            plugin.text().of(session.trader, key, capacity.toString(), MsgUtil.getTranslateText(shop.item)).send()
            returnEscrowAndFail(session, "shop capacity $capacity is below ${session.amount}", null)
            return
        }
        session.shopCapacityBefore = capacity
        val taxModifier = manager.getTax(shop, session.trader, session.taxExemptions)
        // ShopPurchaseEvent はショップのスレッドで発火する（アドオンが金額を変更できる）
        val total = manager.purchaseTotal(shop, session.trader, session.inventory, session.amount, taxModifier)
        if (total == null) {
            returnEscrowAndFail(session, "purchase cancelled or invalid", null)
            return
        }
        session.taxModifier = taxModifier
        session.total = total
        val ownerPaid = if (manager.paysOwner(shop)) shop.owner else null
        session.payer = if (buys) session.trader else ownerPaid
        session.payee = if (buys) ownerPaid else session.trader
        session.taxAccount = manager.taxAccountFor(shop)
        if (buys && !session.legacyTransfer && !session.snapshot.virtualStock) {
            reserveStock(session)
            return
        }
        checkDestination(session)
    }

    private fun reserveStock(session: TradeSession) {
        val shop = session.shop
        val unavailable = { returnEscrowAndFail(session, "the shop inventory is unavailable", "shop-has-changed") }
        onStockInventory(session, { chest ->
            val reservation = ShopInventoryTransfer.planTake(chest, session.units, shop::matches)
            if (reservation == null) {
                val available = Util.countItems(chest, shop)
                plugin.text().of(session.trader, "shop-stock-too-low", available.toString(), MsgUtil.getTranslateText(shop.item)).send()
                fail(session, "could not take the items from the shop")
                return@onStockInventory
            }
            session.planEscrow(EscrowOrigin.SHOP, reservation.items)
            checkpoint(session, { returnEscrowAndFail(session, "could not journal the shop reservation", "purchase-failed") }) {
                onStockInventory(session, { current ->
                    if (!reservation.apply(current)) {
                        returnEscrowAndFail(session, "shop inventory changed before reservation", "shop-has-changed")
                    } else {
                        session.escrowHeld = true
                        refreshSigns(shop)
                        checkDestination(session)
                    }
                }, unavailable)
            }
        }, unavailable)
    }

    private fun checkDestination(session: TradeSession) {
        if (session.legacyTransfer) {
            settle(session)
        } else if (session.kind == TradeKind.PLAYER_BUYS) {
            onTraderSide(session, { inventory ->
                if (ShopInventoryTransfer.canPut(inventory, itemsForTrader(session))) {
                    settle(session)
                } else {
                    returnEscrowAndFail(session, "the trader cannot fit the reserved items", "purchase-failed")
                }
            }, { returnEscrowAndFail(session, "the trader is unavailable before payment", "purchase-failed") })
        } else {
            val reservation = requireNotNull(session.playerReservation)
            if (session.snapshot.virtualStock) {
                reserveTraderItems(session, reservation)
                return
            }
            val unavailable = { returnEscrowAndFail(session, "the shop cannot fit the reserved items", "purchase-failed") }
            onStockInventory(session, { chest ->
                if (ShopInventoryTransfer.canPut(chest, reservation.items)) reserveTraderItems(session, reservation) else unavailable()
            }, unavailable)
        }
    }

    private fun reserveTraderItems(session: TradeSession, reservation: ShopInventoryTransfer.Reservation) {
        session.planEscrow(EscrowOrigin.PLAYER, reservation.items)
        checkpoint(session, { returnEscrowAndFail(session, "could not journal the player reservation", "purchase-failed") }) {
            onTraderSide(session, { inventory ->
                if (inventory !== session.inventory || !reservation.apply(inventory)) {
                    returnEscrowAndFail(session, "player inventory changed before reservation", "purchase-failed")
                } else {
                    session.escrowHeld = true
                    settle(session)
                }
            }, { returnEscrowAndFail(session, "trader went offline before reservation", "purchase-failed") })
        }
    }

    /** 経済段: 決済。結果は経済キューのスレッドで返るので、続きは所有スレッドへ回す */
    private fun settle(session: TradeSession) {
        synchronized(session.lock) {
            session.stage = TradeStage.SETTLING
            session.settlement = Settlement.PENDING
        }
        checkpoint(session, { returnEscrowAndFail(session, "could not journal the payment intent", "purchase-failed") }) {
            onShop(session, {
                val problem = shopProblem(session)
                if (problem != null) {
                    returnEscrowAndFail(session, "shop changed before payment: $problem", problem)
                    return@onShop
                }
                if (session.total == 0.0) {
                    onSettled(session, commitOnQueue(session), null)
                    return@onShop
                }
                val future = plugin.economyDispatcher.submit(session.economy, "trade ${session.id}") { commitOnQueue(session) }
                if (!future.isDone) watchTimeout(session, future)
                future.whenComplete { result, failure ->
                    guarded(session) { onSettled(session, result, unwrap(failure)) }
                }
            }, { returnEscrowAndFail(session, "the shop region is unavailable before payment", "chest-was-removed") })
        }
    }

    private fun checkpoint(session: TradeSession, unavailable: () -> Unit, next: () -> Unit) {
        journal.recordDurably(session).whenComplete { _, failure ->
            if (!stopping && !session.terminal) {
                guarded(session) { if (failure == null) next() else unavailable() }
            }
        }
    }

    private fun recoveryRequired(session: TradeSession, note: String) {
        synchronized(session.lock) {
            session.needsAttention = true
            session.note = note
        }
        plugin.logger.severe("Trade ${session.id} requires manual reconciliation: $note")
        plugin.text().of(session.trader, "purchase-failed").send()
        fail(session, note)
    }

    private fun commitOnQueue(session: TradeSession): SettleResult {
        session.economyStarted = true
        check(!stopping && plugin.economy === session.economy) { "Economy changed before payment" }
        val world = requireNotNull(session.location.world) { "The shop world is not loaded" }
        val transaction = EconomyTransaction.builder()
            .allowLoan(session.kind == TradeKind.PLAYER_BUYS && plugin.config.getBoolean("shop.allow-economy-loan", false))
            .core(session.economy)
            .from(session.payer)
            .to(session.payee)
            .amount(session.total)
            .taxModifier(session.taxModifier)
            .taxAccount(session.taxAccount)
            .world(world)
            .currency(session.snapshot.currency)
            .build()
        transaction.requireTaxPayment = true
        session.transaction = transaction
        val succeeded = transaction.failSafeCommit()
        synchronized(session.lock) {
            session.settlement = when {
                succeeded -> Settlement.SUCCEEDED
                transaction.hasUnreconciledFailure -> Settlement.UNKNOWN
                else -> Settlement.FAILED
            }
            session.economyFinished = true
        }
        // 残高不足の通知に使う残高は、同じキューの中で読む
        val balance = if (!succeeded && transaction.insufficientFunds) {
            val account = if (session.kind == TradeKind.PLAYER_BUYS) session.trader else session.snapshot.owner
            session.economy.getBalance(account, world, session.snapshot.currency)
        } else {
            null
        }
        return SettleResult(succeeded, transaction, balance)
    }

    private fun onSettled(session: TradeSession, result: SettleResult?, failure: Throwable?) {
        if (stopping) return
        record(session)
        if (failure != null || result == null) {
            val transaction = session.transaction
            val executed = session.economyStarted && transaction != null &&
                transaction.steps != EconomyTransaction.TransactionSteps.WAIT &&
                transaction.steps != EconomyTransaction.TransactionSteps.CHECK
            if (executed) {
                // 例外で終わった決済は結果が分からない。品物は元に戻し、照合が必要な取引として残す
                synchronized(session.lock) {
                    session.settlement = Settlement.UNKNOWN
                    session.needsAttention = true
                }
                plugin.logger.log(Level.SEVERE, "The payment result of trade ${session.id} is unknown; manual reconciliation is required. $session", failure)
            } else {
                synchronized(session.lock) { session.settlement = Settlement.FAILED }
            }
            if (executed) recoveryRequired(session, "economy failure: ${failure ?: "no result"}")
            else returnEscrowAndFail(session, "economy failure: ${failure ?: "no result"}", "purchase-failed")
            return
        }
        if (result.transaction.hasUnreconciledFailure) {
            recoveryRequired(session, "unreconciled payment: ${result.transaction.lastError}")
            return
        }
        if (!result.succeeded) {
            notifyPaymentFailure(session, result)
            returnEscrowAndFail(session, "payment failed: ${result.transaction.lastError}", null)
            return
        }
        transition(session, TradeStage.DELIVERING)
        checkpoint(session, { recoveryRequired(session, "could not journal confirmed payment before delivery") }) {
            if (session.kind == TradeKind.PLAYER_BUYS) {
                onTraderSide(session, { inventory -> deliverToTrader(session, inventory) }, { deliverToOfflineTrader(session) })
            } else {
                onShop(session, { deliverToShop(session) }, { compensate(session, "the shop region is unavailable") })
            }
        }
    }

    /** プレイヤー段（買う）: 預かりをインベントリへ。入らなければ決済を取り消す */
    private fun deliverToTrader(session: TradeSession, inventory: Inventory) {
        transition(session, TradeStage.DELIVERING)
        if (session.legacyTransfer) {
            onShop(session, { legacyTransfer(session) }, { compensate(session, "the shop region is unavailable") })
            return
        }
        if (!ShopInventoryTransfer.deliver(inventory, itemsForTrader(session))) {
            compensate(session, "the trader inventory is full")
            return
        }
        session.releaseEscrow()
        session.delivered(GoodsDestination.TRADER)
        record(session)
        showResult(session)
        onShop(session, { finishOnShop(session) }, { complete(session, "the shop region is unavailable for notifications") })
    }

    /** 決済後に買い手が切断した: 支払いは済んでいるので、品物を受け取り待ちに入れて取引を成立させる */
    private fun deliverToOfflineTrader(session: TradeSession) {
        if (session.legacyTransfer) {
            compensate(session, "the trader went offline")
            return
        }
        toPending(session, session.trader, itemsForTrader(session).map { Util.serialize(it) }, "trader went offline after paying") {
            onShop(session, { finishOnShop(session) }, { complete(session, "the shop region is unavailable for notifications") })
        }
    }

    /** ショップ段（売る）: 預かりをチェストへ。入らない・ショップが変わった場合は決済を取り消す */
    private fun deliverToShop(session: TradeSession) {
        transition(session, TradeStage.DELIVERING)
        val problem = shopProblem(session)
        if (problem != null) {
            compensate(session, "the shop changed before delivery: $problem")
            return
        }
        if (session.legacyTransfer) {
            legacyTransfer(session)
            return
        }
        if (session.snapshot.virtualStock) {
            completeShopDelivery(session)
        } else {
            val unavailable = { compensate(session, "the shop has no space or the inventory is unavailable") }
            onStockInventory(session, { chest ->
                if (ShopInventoryTransfer.deliver(chest, session.escrow)) completeShopDelivery(session) else unavailable()
            }, unavailable)
        }
    }

    private fun completeShopDelivery(session: TradeSession) {
        // 在庫を数えない無制限ショップは、従来どおり品物を受け取って消費する
        session.releaseEscrow()
        session.delivered(if (session.snapshot.virtualStock) GoodsDestination.CONSUMED else GoodsDestination.SHOP)
        record(session)
        onShop(session, { finishOnShop(session) }, {
            complete(session, "the shop region is unavailable for notifications")
            showResult(session)
        })
    }

    /**
     * ContainerShop 以外（アドオン独自の Shop）は預かりを使えないので、従来の Shop#sell/buy で移動する。
     * プレイヤーのインベントリも同じスレッドが所有している場合だけ実行でき、そうでなければ決済を取り消す。
     */
    private fun legacyTransfer(session: TradeSession) {
        val shop = session.shop
        val player = Bukkit.getPlayer(session.trader)
        if (session.usesPlayerInventory && (player == null || !Bukkit.isOwnedByCurrentRegion(player))) {
            compensate(session, "the trader is not on the shop thread")
            return
        }
        val inventory = if (session.usesPlayerInventory) requireNotNull(player).inventory else session.inventory
        try {
            val dropLocation = player?.takeIf { Bukkit.isOwnedByCurrentRegion(it) }?.location ?: shop.location
            if (session.kind == TradeKind.PLAYER_BUYS) {
                shop.sell(session.trader, inventory, dropLocation, session.amount)
            } else {
                shop.buy(session.trader, inventory, dropLocation, session.amount)
            }
        } catch (failure: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Item transfer failed for shop at ${shop.location}", failure)
            compensate(session, "the item transfer failed")
            return
        }
        session.delivered(if (session.kind == TradeKind.PLAYER_BUYS) GoodsDestination.TRADER else GoodsDestination.SHOP)
        finishOnShop(session)
        if (session.kind == TradeKind.PLAYER_BUYS) showResult(session)
    }

    /** ショップ段: 成立後の通知・ShopSuccessPurchaseEvent・看板の更新 */
    private fun finishOnShop(session: TradeSession) {
        val shop = session.shop
        val traderName = Bukkit.getPlayer(session.trader)?.name ?: session.trader.toString()
        val position = session.location
        val full = session.shopCapacityBefore == session.amount
        if (session.kind == TradeKind.PLAYER_BUYS) {
            val itemCount = (session.amount * session.snapshot.item.amount).toString()
            val ownerIncome = manager.format(CalculateUtil.multiply(CalculateUtil.subtract(1.0, session.taxModifier), session.total), shop).orEmpty()
            val message = if (plugin.config.getBoolean("show-tax")) {
                LocalizedMessagePair.of("player-bought-from-your-store-tax", traderName, itemCount,
                    MsgUtil.getTranslateText(shop.item), ownerIncome,
                    manager.format(CalculateUtil.multiply(session.taxModifier, session.total), shop).orEmpty())
            } else {
                LocalizedMessagePair.of("player-bought-from-your-store", traderName, itemCount,
                    MsgUtil.getTranslateText(shop.item), ownerIncome)
            }
            manager.notifyStaff(shop, message)
            if (full) {
                manager.notifyStaff(shop, LocalizedMessagePair.of("shop-out-of-stock",
                    position.blockX.toString(), position.blockY.toString(), position.blockZ.toString(),
                    MsgUtil.getTranslateText(shop.item)))
            }
        } else {
            manager.notifyStaff(shop, LocalizedMessagePair.of("player-sold-to-your-store",
                traderName, session.amount.toString(), MsgUtil.getTranslateText(shop.item)))
            if (full) {
                manager.notifyStaff(shop, LocalizedMessagePair.of("shop-out-of-space",
                    position.blockX.toString(), position.blockY.toString(), position.blockZ.toString()))
            }
        }
        plugin.server.pluginManager.callEvent(
            ShopSuccessPurchaseEvent(shop, session.trader, session.inventory, session.amount, session.total, session.taxModifier))
        if (!shop.isDeleted) refreshSigns(shop)
        complete(session, null)
        if (session.kind == TradeKind.PLAYER_SELLS) showResult(session)
    }

    // ---------------------------------------------------------------- 失敗と補償

    /** 決済を取り消してから預かりを戻す。取り消せなかった場合は支払った側に品物が渡るよう振り分ける */
    private fun compensate(session: TradeSession, reason: String) {
        val transaction = session.transaction
        if (transaction == null || session.total == 0.0) {
            returnEscrowAndFail(session, reason, "purchase-failed")
            return
        }
        synchronized(session.lock) {
            session.stage = TradeStage.COMPENSATING
            session.compensation = Compensation.PENDING
            session.note = reason
        }
        checkpoint(session, { recoveryRequired(session, "could not journal compensation intent") }) {
            val future = plugin.economyDispatcher.submit(session.economy, "compensate trade ${session.id}") {
                session.compensationStarted = true
                val reversed = transaction.compensateCompletedTransaction()
                synchronized(session.lock) {
                    session.compensation = if (reversed) Compensation.SUCCEEDED else Compensation.FAILED
                    if (!reversed) session.needsAttention = true
                    session.compensationFinished = true
                }
                reversed
            }
            if (!future.isDone) watchTimeout(session, future)
            future.whenComplete { reversed, failure ->
                checkpoint(session, { recoveryRequired(session, "could not journal compensation result") }) {
                    onCompensated(session, reason, reversed == true && failure == null, unwrap(failure))
                }
            }
        }
    }

    private fun onCompensated(session: TradeSession, reason: String, reversed: Boolean, failure: Throwable?) {
        if (stopping) return
        if (session.transaction?.outcomeUnknown == true || (failure != null && session.compensationStarted)) {
            recoveryRequired(session, "the result of compensation is unknown")
            return
        }
        if (reversed) {
            returnEscrowAndFail(session, reason, "purchase-failed")
            return
        }
        synchronized(session.lock) {
            session.compensation = Compensation.FAILED
            session.needsAttention = true
        }
        plugin.logger.log(Level.SEVERE, "Could not fully reverse the payment of trade ${session.id} ($reason); manual correction " +
            "is required. Items are given to the side that paid. $session", failure)
        plugin.text().of(session.trader, "purchase-failed").send()
        val transaction = session.transaction
        // 支払った側に品物を渡す（買う: 買い手へ返金できていなければ買い手へ / 売る: 売り手から回収できていなければショップへ）
        val traderKeepsPayment = when (session.kind) {
            TradeKind.PLAYER_BUYS -> transaction?.withdrawalRefunded != true
            TradeKind.PLAYER_SELLS -> transaction?.depositReclaimed != true
        }
        if (session.kind == TradeKind.PLAYER_BUYS) {
            if (traderKeepsPayment && session.legacyTransfer) {
                // アドオン独自のショップは在庫を預かっていない。見本から作ると在庫を減らさずに品物が増えるので、
                // 停止時（abort）と同じく照合待ちとしてだけ残す
                fail(session, "$reason; the trader paid but the add-on shop did not hand over the items")
            } else if (traderKeepsPayment) {
                toPending(session, session.trader, itemsForTrader(session).map { Util.serialize(it) }, "payment could not be reversed") {
                    fail(session, reason)
                }
            } else {
                returnEscrowAndFail(session, reason, null)
            }
        } else {
            if (traderKeepsPayment) {
                if (session.snapshot.virtualStock) {
                    session.releaseEscrow()
                    session.delivered(GoodsDestination.CONSUMED)
                    fail(session, "$reason; the items were consumed by the unlimited shop")
                } else {
                    toPending(session, session.snapshot.owner, session.escrowYaml, "payment could not be reversed") {
                        fail(session, reason)
                    }
                }
            } else {
                returnEscrowAndFail(session, reason, null)
            }
        }
    }

    /** 預かりを元の持ち主へ戻してから失敗として閉じる。[messageKey] があれば取引者へ通知する */
    private fun returnEscrowAndFail(session: TradeSession, reason: String, messageKey: String?) {
        if (messageKey != null) plugin.text().of(session.trader, messageKey).send()
        if (!session.escrowHeld) {
            fail(session, reason)
            return
        }
        transition(session, TradeStage.RETURNING)
        when (session.escrowOrigin) {
            EscrowOrigin.PLAYER -> onTraderSide(session, { inventory ->
                if (ShopInventoryTransfer.put(inventory, session.escrow, plugin.logger)) {
                    session.releaseEscrow()
                    session.goodsTo = GoodsDestination.TRADER
                    fail(session, reason)
                } else {
                    toPending(session, session.trader, session.escrowYaml, "the trader inventory was full") { fail(session, reason) }
                }
            }, {
                toPending(session, session.trader, session.escrowYaml, "the trader went offline") { fail(session, reason) }
            })

            EscrowOrigin.SHOP -> onStockInventory(session, { chest ->
                if (ShopInventoryTransfer.put(chest, session.escrow, plugin.logger)) {
                    session.releaseEscrow()
                    session.goodsTo = GoodsDestination.SHOP
                    refreshSigns(session.shop)
                    fail(session, reason)
                } else {
                    toPending(session, session.snapshot.owner, session.escrowYaml, "the shop container was unavailable") { fail(session, reason) }
                }
            }, {
                toPending(session, session.snapshot.owner, session.escrowYaml, "the shop region was unavailable") { fail(session, reason) }
            }, checkTerms = false)

            EscrowOrigin.NONE -> fail(session, reason)
        }
    }

    private fun notifyPaymentFailure(session: TradeSession, result: SettleResult) {
        val world = session.location.world ?: return
        val currency = session.snapshot.currency
        val transaction = result.transaction
        if (result.balance != null) {
            val key = if (session.kind == TradeKind.PLAYER_BUYS) "you-cant-afford-to-buy" else "the-owner-cant-afford-to-buy-from-you"
            plugin.text().of(session.trader, key,
                manager.format(session.total, world, currency).orEmpty(),
                manager.format(result.balance ?: 0.0, world, currency).orEmpty()).send()
            return
        }
        plugin.text().of(session.trader, "purchase-failed").send()
        plugin.logger.severe("EconomyTransaction Failed, last error:" + transaction.lastError)
        if (session.kind == TradeKind.PLAYER_SELLS) {
            plugin.logger.severe("Tips: If you see any economy plugin name appears above, please don't ask QuickShop support. Contact with developer of economy plugin. QuickShop didn't process the transaction, we only receive the transaction result from your economy plugin.")
        }
    }

    // ---------------------------------------------------------------- 終了処理

    private fun complete(session: TradeSession, note: String?) {
        synchronized(session.lock) {
            if (session.terminal) return
            session.stage = TradeStage.COMPLETED
            if (note != null) session.note = note
        }
        record(session)
        release(session)
    }

    private fun fail(session: TradeSession, reason: String) {
        synchronized(session.lock) {
            if (session.terminal) return
            session.stage = TradeStage.FAILED
            if (session.note == null) session.note = reason
        }
        Util.debugLog("Trade ${session.id} failed: $reason")
        record(session)
        release(session)
    }

    /**
     * 停止時（onDisable）に呼ぶ。新しい段階を動かさず、進行中の取引を「中断」として記録する。
     * 他のリージョンには触れず、手元の預かりは決済結果に応じて受け取り待ちへ回す。結果が不明なものはジャーナルにだけ残す。
     */
    fun beginShutdown() {
        stopping = true
    }

    fun abortActive() = abortActive(closeJournal = true)

    internal fun abortActive(closeJournal: Boolean) {
        stopping = true
        val sessions = LinkedHashSet<TradeSession>().apply {
            addAll(byTrader.values)
            addAll(byShop.values)
        }
        var aborted = 0
        for (session in sessions) {
            try {
                if (abort(session)) aborted++
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.SEVERE, "Could not record the interrupted trade ${session.id}: $session", failure)
            }
        }
        byTrader.clear()
        byShop.clear()
        restoreClaimedPending()
        if (aborted > 0) plugin.logger.warning("Recorded $aborted interrupted trades in the trade journal.")
        if (closeJournal) journal.close()
    }

    private fun abort(session: TradeSession): Boolean {
        var pendingTarget: UUID? = null
        var pendingItems: List<String> = emptyList()
        synchronized(session.lock) {
            if (session.terminal) return false
            // 経済キューで実行されなかった決済は「未実行」、実行中に止まったものは「不明」
            if (session.settlement == Settlement.PENDING || session.settlement == Settlement.UNKNOWN) {
                session.settlement = when {
                    !session.economyStarted -> Settlement.NOT_EXECUTED
                    !session.economyFinished || session.transaction?.hasUnreconciledFailure == true -> Settlement.UNKNOWN
                    session.transaction?.steps == EconomyTransaction.TransactionSteps.DONE -> Settlement.SUCCEEDED
                    else -> Settlement.FAILED
                }
            }
            if (session.compensation == Compensation.PENDING) {
                session.compensation = when {
                    !session.compensationStarted -> Compensation.NONE
                    !session.compensationFinished -> Compensation.FAILED.also { session.needsAttention = true }
                    else -> session.compensation
                }
            }
            // 決済が有効に残っているか（null は分からない）
            val paid: Boolean? = when (session.settlement) {
                Settlement.UNKNOWN -> null
                Settlement.SUCCEEDED -> when (session.compensation) {
                    Compensation.NONE -> true
                    Compensation.SUCCEEDED -> false
                    else -> null
                }
                else -> false
            }
            session.stage = TradeStage.ABORTED
            session.note = "server stopped while the trade was in progress"
            if (session.pendingWrite || session.inventoryOutcomeUnknown) session.needsAttention = true
            if (!session.itemsDelivered && !session.pendingWrite && !session.inventoryOutcomeUnknown) {
                if (paid == null) {
                    // 誰のものか決められない。預かり品はジャーナルにだけ残し、管理者に任せる
                    session.needsAttention = true
                } else if (session.kind == TradeKind.PLAYER_BUYS) {
                    if (paid) {
                        pendingTarget = session.trader
                        pendingItems = when {
                            session.escrowHeld -> session.escrowYaml
                            session.snapshot.virtualStock && !session.legacyTransfer ->
                                ShopInventoryTransfer.generate(session.snapshot.item, session.units).map { Util.serialize(it) }
                            else -> emptyList()
                        }
                        if (session.legacyTransfer) session.needsAttention = true
                    } else if (session.escrowHeld) {
                        pendingTarget = session.snapshot.owner
                        pendingItems = session.escrowYaml
                    }
                } else if (session.escrowHeld) {
                    if (!paid) {
                        pendingTarget = session.trader
                        pendingItems = session.escrowYaml
                    } else if (!session.snapshot.virtualStock) {
                        pendingTarget = session.snapshot.owner
                        pendingItems = session.escrowYaml
                    } else {
                        // 在庫を数えない無制限ショップは、成立した取引と同じく品物を消費する。記録に残す
                        session.releaseEscrow()
                        session.delivered(GoodsDestination.CONSUMED)
                    }
                } else if (paid && session.legacyTransfer) {
                    session.needsAttention = true
                }
            }
        }
        val target = pendingTarget
        if (target != null && pendingItems.isNotEmpty()) {
            journal.recordShutdownDelivery(session, target, pendingItems)
        } else {
            record(session)
        }
        return true
    }

    // ---------------------------------------------------------------- 受け取り待ち

    /**
     * 参加したプレイヤーへ受け取り待ちのアイテムを渡す。入りきらない分は次回へ持ち越す。
     *
     * 受け取り待ちはファイル上で予約し、[claimed] に預けてから渡す。渡せなかった分・切断・停止の場合は戻す。
     * [claimed] から取り除けた側だけがその品物を扱う（停止処理と配達が同じ品物を二重に扱わない）。
     */
    fun deliverPending(player: Player) {
        if (stopping) return
        val playerId = player.uniqueId
        if (!delivering.add(playerId)) return
        journal.claimPending(playerId) { items ->
            if (items.isEmpty()) {
                delivering.remove(playerId)
                return@claimPending true
            }
            claimed[playerId] = items
            if (stopping) {
                // 停止処理と入れ違いになった。停止処理が戻していなければ、ここで戻す（ジャーナルのスレッド上なので即時）
                delivering.remove(playerId)
                return@claimPending !claimed.remove(playerId, items)
            }
            OwnerThreads.forPlayer(plugin, playerId, { online ->
                try {
                    if (!claimed.remove(playerId, items)) return@forPlayer
                    if (online.isDead) {
                        journal.restorePending(playerId, items)
                        return@forPlayer
                    }
                    val kept = ArrayList<TradeJournal.PendingItem>()
                    var delivered = 0
                    for (entry in items) {
                        val stack = try {
                            Util.deserialize(entry.item)
                        } catch (failure: Exception) {
                            plugin.logger.log(Level.WARNING, "Could not read a pending trade item for $playerId; it is kept.", failure)
                            null
                        }
                        if (stack != null && ShopInventoryTransfer.put(online.inventory, listOf(stack), plugin.logger)) {
                            delivered++
                        } else {
                            kept += entry
                        }
                    }
                    journal.finishClaim(playerId, items, kept)
                    if (delivered > 0) plugin.text().of(online, "trade-items-returned", delivered.toString()).send()
                    if (kept.isNotEmpty()) plugin.text().of(online, "trade-items-pending", kept.size.toString()).send()
                } finally {
                    delivering.remove(playerId)
                }
            }, {
                if (claimed.remove(playerId, items)) journal.restorePending(playerId, items)
                delivering.remove(playerId)
            })
            true
        }
    }

    /** 停止時に、取り出したまま渡していない受け取り待ちをファイルへ戻す */
    private fun restoreClaimedPending() {
        for ((playerId, items) in claimed.entries.toList()) {
            if (claimed.remove(playerId, items)) journal.restorePending(playerId, items)
        }
    }

    private fun toPending(session: TradeSession, owner: UUID, items: List<String>, reason: String, next: () -> Unit) {
        synchronized(session.lock) {
            if (session.terminal || session.pendingWrite) return
            session.pendingWrite = true
        }
        journal.recordDurably(session).thenCompose {
            journal.addPendingDurably(owner, session.id, items, reason)
        }.whenComplete { _, failure ->
            synchronized(session.lock) {
                session.pendingWrite = false
                if (failure == null) {
                    session.releaseEscrow()
                    session.delivered(if (owner == session.trader) GoodsDestination.TRADER else GoodsDestination.SHOP)
                    session.note = "items saved as pending delivery for $owner: $reason"
                }
            }
            if (failure != null) {
                recoveryRequired(session, "could not save pending delivery for $owner")
            } else if (!stopping) {
                record(session)
                if (owner == session.trader && items.isNotEmpty()) {
                    plugin.text().of(owner, "trade-items-pending", items.size.toString()).send()
                }
                guarded(session, next)
            }
        }
    }

    // ---------------------------------------------------------------- 補助

    /**
     * 決済・補償の結果が一定時間返らない場合は「処理中」を通知し、結果を「不明」として記録するだけにする。
     * タイムアウトを理由に失敗扱い・返金・再試行はしない。遅れて結果が返れば、その結果に従って続行または補償する。
     */
    private fun watchTimeout(session: TradeSession, future: CompletableFuture<*>) {
        try {
            Bukkit.getAsyncScheduler().runDelayed(plugin, {
                if (stopping || future.isDone) return@runDelayed
                synchronized(session.lock) {
                    if (session.settlement == Settlement.PENDING) session.settlement = Settlement.UNKNOWN
                    session.note = "economy result has not arrived within $TIMEOUT_SECONDS seconds"
                }
                plugin.logger.warning("The economy has not answered trade ${session.id} within $TIMEOUT_SECONDS seconds; waiting for the result. $session")
                record(session)
                plugin.text().of(session.trader, "trade-processing").send()
            }, TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (failure: RuntimeException) {
            Util.debugLog("Could not schedule the trade timeout notice: $failure")
        }
    }

    private fun onTraderSide(session: TradeSession, task: (Inventory) -> Unit, gone: () -> Unit) {
        if (stopping) return
        if (!session.usesPlayerInventory) {
            // アドオンが渡した独自のインベントリは、従来どおりショップのスレッドで扱う
            onShop(session, { task(session.inventory) }, gone)
            return
        }
        OwnerThreads.forPlayer(plugin, session.trader,
            { player -> if (!stopping) guarded(session) { if (player.isDead) gone() else task(player.inventory) } },
            { if (!stopping) guarded(session) { gone() } })
    }

    private fun onShop(session: TradeSession, task: () -> Unit, unavailable: () -> Unit) {
        if (stopping) return
        OwnerThreads.atLocation(plugin, session.location,
            { if (!stopping) guarded(session) { task() } },
            { if (!stopping) guarded(session) { unavailable() } })
    }

    private fun onStockInventory(session: TradeSession, task: (Inventory) -> Unit,
                                 unavailable: () -> Unit, checkTerms: Boolean = true) {
        onShop(session, {
            val available = if (checkTerms) shopProblem(session) == null
                else shopStillHere(session) && session.shop.owner == session.snapshot.owner && Util.isLoaded(session.location)
            if (!available) unavailable() else (session.shop as ContainerShop).withTradeInventory({ inventory ->
                if (!stopping) guarded(session) { task(inventory) }
            }, { if (!stopping) guarded(session, unavailable) })
        }, unavailable)
    }

    /** 段階の中で予期しない例外が出た場合も、取引を宙に浮かせない */
    private inline fun guarded(session: TradeSession, block: () -> Unit) {
        try {
            block()
        } catch (failure: Throwable) {
            plugin.logger.log(Level.SEVERE, "Unexpected error in trade ${session.id}; the trade is closed for manual review. $session", failure)
            synchronized(session.lock) {
                session.needsAttention = true
                session.note = "unexpected error: $failure"
                if (failure is ShopInventoryTransfer.OutcomeUnknown) session.inventoryOutcomeUnknown = true
            }
            if (failure !is ShopInventoryTransfer.OutcomeUnknown && session.escrowHeld &&
                session.settlement != Settlement.UNKNOWN && session.compensation != Compensation.PENDING) {
                // 預かり品は持ち主の受け取り待ちへ逃がす（決済済みなら支払った側へ）
                val paid = session.settlement == Settlement.SUCCEEDED && session.compensation != Compensation.SUCCEEDED
                val target = when (session.escrowOrigin) {
                    EscrowOrigin.SHOP -> if (paid) session.trader else session.snapshot.owner
                    EscrowOrigin.PLAYER -> if (paid) session.snapshot.owner else session.trader
                    EscrowOrigin.NONE -> null
                }
                if (target != null) {
                    toPending(session, target, session.escrowYaml, "unexpected error") { fail(session, "unexpected error: $failure") }
                    return
                }
            }
            fail(session, "unexpected error: $failure")
        }
    }

    /** ショップの存在とスナップショットの一致を確認する。問題があれば通知に使う言語キー */
    private fun shopProblem(session: TradeSession): String? {
        val shop = session.shop
        if (plugin.economy !== session.economy) return "purchase-failed"
        if (!Util.isLoaded(session.location) || !shopStillHere(session) || !Util.canBeShop(session.location.block)) return "chest-was-removed"
        if (!shop.price.isFinite() || shop.price < 0) return "purchase-failed"
        if (session.info.hasChanged(shop) || !session.snapshot.matches(shop)) return "shop-has-changed"
        return null
    }

    private fun shopStillHere(session: TradeSession): Boolean =
        !session.shop.isDeleted && manager.getShop(session.location, true) === session.shop

    private fun itemsForTrader(session: TradeSession): List<ItemStack> =
        if (session.escrowHeld || session.escrowOrigin == EscrowOrigin.SHOP) session.escrow
        else ShopInventoryTransfer.generate(session.snapshot.item, session.units)

    private fun showResult(session: TradeSession) {
        OwnerThreads.forPlayer(plugin, session.trader, { player ->
            if (session.kind == TradeKind.PLAYER_BUYS) {
                manager.showTradeResult(player, session.shop, session.amount, session.total, "menu.successful-purchase", emptyList())
            } else {
                val details = ArrayList<String>()
                if (plugin.config.getBoolean("show-tax") && session.taxModifier != 0.0) {
                    details += if (session.trader == session.snapshot.owner) {
                        plugin.text().of(player, "menu.sell-tax-self").forLocale()
                    } else {
                        plugin.text().of(player, "menu.sell-tax", manager.format(session.taxModifier * session.total, session.shop)).forLocale()
                    }
                }
                manager.showTradeResult(player, session.shop, session.amount, session.total, "menu.successfully-sold", details)
            }
        }, {})
    }

    private fun refreshSigns(shop: Shop) {
        shop.setSignText()
        if (shop is ContainerShop) shop.attachedShop?.setSignText()
    }

    private fun transition(session: TradeSession, stage: TradeStage) {
        synchronized(session.lock) { session.stage = stage }
        record(session)
    }

    private fun record(session: TradeSession) {
        journal.record(session)
    }

    private fun claim(session: TradeSession): Boolean {
        if (byShop.putIfAbsent(session.shopKey, session) != null) return false
        if (byTrader.putIfAbsent(session.trader, session) != null) {
            byShop.remove(session.shopKey, session)
            return false
        }
        return true
    }

    private fun release(session: TradeSession) {
        byShop.remove(session.shopKey, session)
        byTrader.remove(session.trader, session)
    }

    private fun unwrap(failure: Throwable?): Throwable? =
        if (failure is CompletionException && failure.cause != null) failure.cause else failure

    private class SettleResult(val succeeded: Boolean, val transaction: EconomyTransaction, val balance: Double?)

    companion object {
        const val TIMEOUT_SECONDS = 30L

        @JvmStatic
        fun isValidTradeAmount(quantity: Int, bundleSize: Int): Boolean =
            quantity > 0 && bundleSize > 0 && quantity <= Int.MAX_VALUE / bundleSize
    }
}
