/*
 * This file is a part of project QuickShop, the name is InternalListener.kt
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

package org.maxgamer.quickshop.listener

import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.ShopCreateEvent
import org.maxgamer.quickshop.api.event.ShopDeleteEvent
import org.maxgamer.quickshop.api.event.ShopInventoryCalculateEvent
import org.maxgamer.quickshop.api.event.ShopModeratorChangedEvent
import org.maxgamer.quickshop.api.event.ShopPriceChangeEvent
import org.maxgamer.quickshop.api.event.ShopPurchaseEvent
import org.maxgamer.quickshop.api.event.ShopSuccessPurchaseEvent
import org.maxgamer.quickshop.api.shop.BlockPosition
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.shop.SimpleShopModerator
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.PlayerEconomyPreCheckLog
import org.maxgamer.quickshop.util.logging.container.ShopCreationLog
import org.maxgamer.quickshop.util.logging.container.ShopModeratorChangedLog
import org.maxgamer.quickshop.util.logging.container.ShopPriceChangedLog
import org.maxgamer.quickshop.util.logging.container.ShopPurchaseLog
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.Locale
import java.util.UUID

class InternalListener(plugin: QuickShop) : AbstractQSListener(plugin) {
    private var loggingBalance = false
    private var loggingAction = false

    init {
        readConfig()
        register()
    }

    private fun readConfig() {
        loggingBalance = plugin.config.getBoolean("logging.log-balance")
        loggingAction = plugin.config.getBoolean("logging.log-actions")
    }

    fun isForbidden(shopMaterial: Material, itemMaterial: Material): Boolean {
        if (!shopMaterial.isBlock) return false
        // Stop players from selling shulkers in shulkers
        return shopMaterial.name.uppercase(Locale.ROOT).endsWith("SHULKER_BOX") &&
            itemMaterial.name.uppercase(Locale.ROOT).endsWith("SHULKER_BOX")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopCreate(event: ShopCreateEvent) {
        val shop = event.shop
        if (isForbidden(shop.location.block.type, shop.item.type)) {
            event.isCancelled = true
            plugin.text().of(event.creator, "forbidden-vanilla-behavior").send()
            return
        }
        if (loggingAction) {
            plugin.logEvent(ShopCreationLog(event.creator, shop.saveToInfoStorage(), BlockPosition.of(shop.location)))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopDelete(event: ShopDeleteEvent) {
        if (loggingAction) {
            plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "Shop removed", event.shop.saveToInfoStorage()))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopModeratorChanges(event: ShopModeratorChangedEvent) {
        if (loggingAction) {
            plugin.logEvent(ShopModeratorChangedLog(event.shop.saveToInfoStorage(), event.moderator as SimpleShopModerator))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopPriceChanges(event: ShopPriceChangeEvent) {
        if (loggingAction) {
            plugin.logEvent(ShopPriceChangedLog(event.shop.saveToInfoStorage(), event.oldPrice, event.newPrice))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopPrePurchase(event: ShopPurchaseEvent) {
        val shop = event.shop
        if (isForbidden(shop.location.block.type, shop.item.type)) {
            event.isCancelled = true
            plugin.text().of(event.purchaser, "forbidden-vanilla-behavior").send()
            return
        }
        if (loggingBalance) {
            logBalance(true, event.purchaser, shop)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopPurchase(event: ShopSuccessPurchaseEvent) {
        val shop = event.shop
        if (loggingAction) {
            plugin.logEvent(ShopPurchaseLog(shop.saveToInfoStorage(),
                shop.shopType,
                event.purchaser,
                Util.getItemStackName(shop.item),
                Util.serialize(shop.item),
                event.amount,
                event.balance,
                event.tax))
        }
        if (loggingBalance) {
            logBalance(false, event.purchaser, shop)
        }
        if (event.purchaser == shop.owner) {
            Bukkit.getPlayer(event.purchaser)?.let { plugin.text().of(it, "shop-owner-self-trade").send() }
        }
    }

    /**
     * 取引の前後で購入者と所有者の残高をログに残す
     */
    private fun logBalance(beforeTrading: Boolean, purchaser: UUID, shop: Shop) {
        val economy = plugin.economy ?: return
        val world = shop.location.world
        val owner = shop.owner
        val currency = shop.currency
        // 残高照会は経済キューで行う。取引の決済より先に積まれるので、取引前の残高はキューの順序どおり決済前に読まれる
        plugin.economyDispatcher.submit(economy, "balance log") {
            plugin.logEvent(PlayerEconomyPreCheckLog(beforeTrading, purchaser, economy.getBalance(purchaser, world, currency)))
            plugin.logEvent(PlayerEconomyPreCheckLog(beforeTrading, owner, economy.getBalance(owner, world, currency)))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun shopInventoryCalc(event: ShopInventoryCalculateEvent) {
        plugin.databaseHelper.updateExternalInventoryProfileCache(event.shop, event.space, event.stock)
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        readConfig()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }
}
