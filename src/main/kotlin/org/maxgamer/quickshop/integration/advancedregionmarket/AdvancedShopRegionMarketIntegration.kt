/*
 * This file is a part of project QuickShop, the name is AdvancedShopRegionMarketIntegration.kt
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

package org.maxgamer.quickshop.integration.advancedregionmarket

import net.alex9849.arm.events.RemoveRegionEvent
import net.alex9849.arm.events.RestoreRegionEvent
import net.alex9849.arm.regions.Region
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class AdvancedShopRegionMarketIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {

    /**
     * Return the integrated plugin name.
     * For example, Residence
     *
     * @return integrated plugin
     */
    override val name: String
        get() = "AdvancedShopRegionMarket"

    /**
     * Check if a player can create shop here
     *
     * @param player   the player want to create shop
     * @param location shop location
     * @return If you can create shop here
     */
    override fun canCreateShopHere(player: Player, location: Location): Boolean = true

    /**
     * Check if a player can trade with shop here
     *
     * @param player   the player want to trade with shop
     * @param location shop location
     * @return If you can trade with shop here
     */
    override fun canTradeShopHere(player: Player, location: Location): Boolean = true

    /**
     * Loading logic
     * Execute Stage defined by IntegrationStage
     */
    override fun load() {
        registerListener()
    }

    /**
     * Unloding logic
     * Will execute when Quickshop unloading
     */
    override fun unload() {
        unregisterListener()
    }

    private fun handleDeletion(region: Region) {
        val selection = region.region
        val minPoint = selection.minPoint
        val maxPoint = selection.maxPoint
        val worldName = region.regionworld?.name ?: return
        // チャンクを読み込まないよう、チャンク座標からショップの索引だけを引く
        val shops = HashMap<Location, Shop>()
        for (chunkX in (minPoint.blockX shr 4)..(maxPoint.blockX shr 4)) {
            for (chunkZ in (minPoint.blockZ shr 4)..(maxPoint.blockZ shr 4)) {
                plugin.shopManager.getShops(worldName, chunkX, chunkZ)?.let { shops.putAll(it) }
            }
        }
        for ((shopLocation, shop) in shops) {
            if (!selection.contains(shopLocation.blockX, shopLocation.blockY, shopLocation.blockZ)) {
                continue
            }
            val location = shopLocation.clone()
            // ショップのブロックを所有するリージョンで削除する（Folia）
            Util.mainThreadRun(location) {
                if (shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop) {
                    return@mainThreadRun
                }
                shop.onUnload()
                shop.delete(false)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onShopNeedDeletion(event: RestoreRegionEvent) {
        handleDeletion(event.region)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onShopNeedDeletion(event: RemoveRegionEvent) {
        handleDeletion(event.region)
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
}
