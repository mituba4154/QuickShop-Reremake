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
import java.util.UUID

class OngoingFeeWatcher(private val plugin: QuickShop) : Runnable {
    private val warnings = WarningSender(plugin, 6000)

    override fun run() {
        val cost = plugin.config.getDouble("shop.ongoing-fee.cost-per-shop")
        if (!cost.isFinite() || cost < 0) {
            warnings.sendWarn("The ongoing shop fee must be finite and non-negative.")
            return
        }
        val allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
        val ignoreUnlimited = plugin.config.getBoolean("shop.ongoing-fee.ignore-unlimited")
        for (shop in plugin.shopManager.allShops) {
            val location = shop.location.clone()
            if (!location.isWorldLoaded) continue
            Bukkit.getRegionScheduler().execute(plugin, location) {
                if (!shop.isDeleted && (!shop.isUnlimited || !ignoreUnlimited)) {
                    charge(shop, location, cost, allowLoan)
                }
            }
        }
    }

    /**
     * ショップ段（このメソッド）→ 経済段（残高照会）→ ショップ段（払えなければ削除、払えればイベント）→ 経済段（徴収）の順に進む。
     * どの段でも待たない。
     */
    private fun charge(shop: Shop, location: Location, cost: Double, allowLoan: Boolean) {
        val economy = plugin.economy ?: return
        val world = location.world ?: return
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
                    return@whenComplete
                }
                OwnerThreads.atLocation(plugin, location, {
                    // 照会の間に削除・所有者の変更があれば今回は見送る
                    if (shop.isDeleted || shop.owner != owner) return@atLocation
                    if (balance < cost) {
                        removeOnOwningRegion(shop, location)
                    } else {
                        chargeOnShop(shop, location, economy, owner, cost, allowLoan)
                    }
                }, {})
            }
    }

    /** ショップのスレッドで ShopOngoingFeeEvent を発火し、確定した額を経済キューで徴収する */
    private fun chargeOnShop(shop: Shop, location: Location, economy: AbstractEconomy, owner: UUID, cost: Double, allowLoan: Boolean) {
        val world = location.world ?: return
        val event = ShopOngoingFeeEvent(shop, owner, cost)
        if (!event.callEvent()) return
        if (!event.cost.isFinite() || event.cost < 0) {
            warnings.sendWarn("A shop fee event supplied an invalid amount.")
            return
        }
        val amount = event.cost
        val currency = shop.currency
        // ShopTaxAccountGettingEvent を発火することがあるので、ショップのスレッドで解決する
        val taxAccount = shop.taxAccount?.let { Trader.adapt(PlayerFinder.findOfflinePlayerByUUID(it)) }
            ?: (plugin.shopManager as SimpleShopManager).cacheTaxAccount
        plugin.economyDispatcher.submit(economy, "ongoing fee at $location") {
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
        }.whenComplete { result, failure ->
            if (failure != null || result?.second != true) {
                warnings.sendWarn("Could not charge the ongoing shop fee: ${result?.first?.lastError ?: failure}")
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
}
