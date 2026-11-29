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
import org.bukkit.entity.Item
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class ChunkListener(plugin: QuickShop) : AbstractQSListener(plugin) {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onChunkLoad(e: ChunkLoadEvent) {
        if (e.isNewChunk) {
            return
        }
        val chunk = e.chunk
        // 未ロードのワールドで削除したショップの看板が残っていれば、チャンクを所有するリージョンで撤去する
        val cleanup = (plugin.shopManager as? org.maxgamer.quickshop.shop.SimpleShopManager)?.pendingSignCleanup
        if (cleanup != null && cleanup.hasPending) {
            Bukkit.getRegionScheduler().runDelayed(plugin, chunk.world, chunk.x, chunk.z, {
                if (plugin.isEnabled && chunk.isLoaded) cleanup.onChunkLoad(chunk)
            }, 1)
        }
        if (plugin.shopManager.getShops(chunk) == null) {
            return
        }
        // チャンクを所有するリージョンで 1 tick 後にショップを読み込む
        Bukkit.getRegionScheduler().runDelayed(plugin, chunk.world, chunk.x, chunk.z, {
            if (plugin.isEnabled && chunk.isLoaded) {
                plugin.shopManager.getShops(chunk)?.values?.forEach { shop ->
                    if (!shop.isDeleted && !shop.isLoaded) {
                        shop.onLoad()
                    }
                }
            }
        }, 1)
    }

    /**
     * 実アイテム表示は永続化しない（RealDisplayItem）ため、ディスクから読み込まれた保護フラグ付きのアイテムは
     * 永続化していた旧バージョンの表示か片付け損ねの残留物。ショップの表示はショップの読み込み時に作り直されるので除去する。
     * イベントはチャンクを所有するスレッドで発火する。除去は次の tick にエンティティの所有スレッドで行う。
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onEntitiesLoad(e: EntitiesLoadEvent) {
        if (!plugin.isEnabled) return
        for (entity in e.entities) {
            if (entity !is Item || !AbstractDisplayItem.checkIsGuardItemStack(entity.itemStack)) continue
            Util.debugLog("Removing a stale display item ${entity.uniqueId} loaded from disk at ${entity.location}")
            entity.scheduler.run(plugin, { if (entity.isValid) entity.remove() }, null)
        }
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
