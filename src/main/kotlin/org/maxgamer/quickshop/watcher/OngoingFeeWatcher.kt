/*
 * This file is a part of project QuickShop, the name is OngoingFeeWatcher.kt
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

package org.maxgamer.quickshop.watcher

import org.bukkit.Bukkit
import org.bukkit.Location
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import org.maxgamer.quickshop.api.event.ShopOngoingFeeEvent
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.economy.Trader
import org.maxgamer.quickshop.localization.LocalizedMessagePair
import org.maxgamer.quickshop.shop.ShopTransactionMessageContainer
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.shop.trade.OwnerThreads
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.WarningSender
import com.google.gson.JsonObject
import org.maxgamer.quickshop.economy.EconomyIdentity
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 維持費の徴収。周期ごとに全ショップの一覧を取り、グローバルリージョンから 1 ティックあたり [DISPATCH_PER_TICK] 件ずつ
 * 各ショップのリージョンへ振り分ける。経済処理中の件数は [MAX_IN_FLIGHT] 件までとし、前の周期が終わっていなければ
 * 次の周期は見送る（タスクと経済キューを無制限に増やさない）。
 */
class OngoingFeeWatcher(private val plugin: QuickShop) : Runnable {
    private val warnings = WarningSender(plugin, 6000)
    private val running = AtomicBoolean()
    private val inFlight = AtomicInteger()

    override fun run() {
        val cost = plugin.config.getDouble("shop.ongoing-fee.cost-per-shop")
        if (!cost.isFinite() || cost < 0) {
            warnings.sendWarn("The ongoing shop fee must be finite and non-negative.")
            return
        }
        if (!running.compareAndSet(false, true)) {
            warnings.sendWarn("The previous ongoing fee cycle has not finished; skipping this cycle.")
            return
        }
        val allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
        val ignoreUnlimited = plugin.config.getBoolean("shop.ongoing-fee.ignore-unlimited")
        val pending = ArrayDeque(plugin.shopManager.allShops)
        dispatch(pending, cost, allowLoan, ignoreUnlimited)
    }

    /** グローバルリージョンで、上限の範囲でショップのリージョンへ振り分ける */
    private fun dispatch(pending: ArrayDeque<Shop>, cost: Double, allowLoan: Boolean, ignoreUnlimited: Boolean) {
        if (!plugin.isEnabled) {
            running.set(false)
            return
        }
        var sent = 0
        while (sent < DISPATCH_PER_TICK && inFlight.get() < MAX_IN_FLIGHT) {
            val shop = pending.pollFirst() ?: break
            val location = shop.location.clone()
            if (!location.isWorldLoaded || shop.isDeleted) continue
            sent++
            try {
                // 実行中の件数はタスクが始まってから数える（Folia で未ロードのリージョンへ予約したタスクは、
                // そのチャンクが読み込まれるまで実行されないことがあり、予約時に数えると上限が埋まったままになる）
                Bukkit.getRegionScheduler().execute(plugin, location) {
                    if (!shop.isDeleted && (!shop.isUnlimited || !ignoreUnlimited)) {
                        inFlight.incrementAndGet()
                        try {
                            charge(shop, location, cost, allowLoan)
                        } catch (failure: RuntimeException) {
                            // 同期部分で例外が出た場合は、経済処理を始めていないので件数だけ戻す
                            finished()
                            warnings.sendWarn("Could not charge the ongoing fee for the shop at $location: $failure")
                        }
                    }
                }
            } catch (failure: RuntimeException) {
                warnings.sendWarn("Could not schedule the ongoing fee for the shop at $location: $failure")
            }
        }
        if (pending.isEmpty()) {
            running.set(false)
            return
        }
        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, { dispatch(pending, cost, allowLoan, ignoreUnlimited) }, 1)
    }

    private fun finished() {
        inFlight.decrementAndGet()
    }

    /**
     * ショップ段（このメソッド）→ 経済段（残高照会）→ ショップ段（払えなければ削除、払えればイベント）→ 経済段（徴収）の順に進む。
     * どの段でも待たない。
     */
    private fun charge(shop: Shop, location: Location, cost: Double, allowLoan: Boolean) {
        val economy = plugin.economy
        val world = location.world
        if (economy == null || world == null) {
            finished()
            return
        }
        val owner = shop.owner
        val currency = shop.currency
        if (allowLoan) {
            chargeOnShop(shop, location, economy, owner, cost, allowLoan)
            return
        }
        plugin.economyDispatcher.submit(economy, "ongoing fee balance check at $location") { economy.getBalance(owner, world, currency) }
            .whenComplete { balance, failure ->
                if (failure != null || balance == null) {
                    warnings.sendWarn("Could not check the balance for the ongoing shop fee: $failure")
                    finished()
                    return@whenComplete
                }
                OwnerThreads.atLocation(plugin, location, {
                    // 照会の間に削除・所有者の変更があれば今回は見送る
                    if (shop.isDeleted || shop.owner != owner) {
                        finished()
                    } else if (balance < cost) {
                        removeOnOwningRegion(shop, location)
                        finished()
                    } else {
                        chargeOnShop(shop, location, economy, owner, cost, allowLoan)
                    }
                }, ::finished)
            }
    }

    /** ショップのスレッドで ShopOngoingFeeEvent を発火し、確定した額を経済キューで徴収する */
    private fun chargeOnShop(shop: Shop, location: Location, economy: AbstractEconomy, owner: UUID, cost: Double, allowLoan: Boolean) {
        val world = location.world
        if (world == null) {
            finished()
            return
        }
        val event = ShopOngoingFeeEvent(shop, owner, cost)
        if (!event.callEvent()) {
            finished()
            return
        }
        if (!event.cost.isFinite() || event.cost < 0) {
            warnings.sendWarn("A shop fee event supplied an invalid amount.")
            finished()
            return
        }
        val amount = event.cost
        val currency = shop.currency
        // ShopTaxAccountGettingEvent を発火することがあるので、ショップのスレッドで解決する
        val taxAccount = shop.taxAccount?.let { Trader.adapt(PlayerFinder.findOfflinePlayerByUUID(it)) }
            ?: (plugin.shopManager as SimpleShopManager).cacheTaxAccount
        val journal = (plugin.shopManager as SimpleShopManager).tradeCoordinator.journal
        val id = UUID.randomUUID()
        val identity = EconomyIdentity.of(economy)
        val started = AtomicBoolean()
        fun record(state: String, payment: JsonObject?, resolved: Boolean) = JsonObject().apply {
            addProperty("id", id.toString())
            addProperty("time", System.currentTimeMillis())
            addProperty("kind", "ONGOING_FEE")
            addProperty("settlement", state)
            addProperty("shopOwner", owner.toString())
            addProperty("world", world.name)
            addProperty("x", location.blockX)
            addProperty("y", location.blockY)
            addProperty("z", location.blockZ)
            addProperty("total", amount)
            addProperty("currency", currency)
            identity?.let { add("economy", it.toJson()) }
            payment?.let { add("payment", it) }
            addProperty("closed", resolved || state != "PAYMENT_PENDING")
            addProperty("resolved", resolved)
        }
        // 記録を保存してから徴収する。保存できなければ今回は徴収しない
        journal.recordDurably(record("PAYMENT_PENDING", null, false)).thenCompose {
            plugin.economyDispatcher.submit(economy, "ongoing fee $id at $location") {
                started.set(true)
                val transaction = EconomyTransaction.builder()
                    .core(economy)
                    .world(world)
                    .currency(currency)
                    .allowLoan(allowLoan)
                    .amount(amount)
                    .from(owner)
                    .to(taxAccount?.uniqueId)
                    .build()
                transaction to transaction.failSafeCommit()
            }
        }.whenComplete { result, failure ->
            finished()
            val transaction = result?.first
            val state = when {
                result?.second == true -> "SUCCEEDED"
                !started.get() -> "NOT_EXECUTED"
                failure != null || transaction?.hasUnreconciledFailure == true -> "UNKNOWN"
                else -> "FAILED"
            }
            // 未実行・失敗（何も変わっていない）・成功は確定。不明だけが照合を要する。結果も書き出しを待つ
            if (plugin.isEnabled) journal.recordDurably(record(state, transaction?.toJournal(), state != "UNKNOWN"))
            if (state != "SUCCEEDED") {
                warnings.sendWarn("Could not charge the ongoing shop fee $id ($state): ${transaction?.lastError ?: failure}")
            }
        }
    }

    fun removeShop(shop: Shop) {
        val location = shop.location.clone()
        if (!location.isWorldLoaded) return
        Bukkit.getRegionScheduler().execute(plugin, location) { removeOnOwningRegion(shop, location) }
    }

    private fun removeOnOwningRegion(shop: Shop, location: Location) {
        if (shop.isDeleted) return
        val owner = shop.owner
        shop.delete()
        if (!shop.isDeleted) return
        val position = "World:${location.world?.name} X:${location.blockX} Y:${location.blockY} Z:${location.blockZ}"
        val message = LocalizedMessagePair.of("shop-removed-cause-ongoing-fee", position)
        MsgUtil.send(shop, owner, ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, null, null))
    }

    private companion object {
        const val DISPATCH_PER_TICK = 64
        const val MAX_IN_FLIGHT = 32
    }
}
