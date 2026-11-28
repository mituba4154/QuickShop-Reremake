/*
 * This file is a part of project QuickShop, the name is ChunkListener.kt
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
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class ChunkListener(plugin: QuickShop) : AbstractQSListener(plugin) {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onChunkLoad(e: ChunkLoadEvent) {
        if (e.isNewChunk) {
            return
        }
        val chunk = e.chunk
        if (plugin.shopManager.getShops(chunk) == null) {
            return
        }
        // チャンクを所有するリージョンで 1 tick 後にショップを読み込む
        Bukkit.getRegionScheduler().runDelayed(plugin, chunk.world, chunk.x, chunk.z, {
            if (chunk.isLoaded) {
                plugin.shopManager.getShops(chunk)?.values?.forEach { shop ->
                    if (!shop.isDeleted && !shop.isLoaded) {
                        shop.onLoad()
                    }
                }
            }
        }, 1)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onChunkUnload(e: ChunkUnloadEvent) {
        val inChunk = plugin.shopManager.getShops(e.chunk) ?: return
        for (shop in inChunk.values) {
            if (shop.isLoaded) {
                shop.onUnload()
            }
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
}
