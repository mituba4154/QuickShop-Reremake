/*
 * This file is a part of project QuickShop, the name is WorldListener.kt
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
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.world.WorldLoadEvent
import org.bukkit.event.world.WorldUnloadEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopChunk
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.concurrent.ConcurrentHashMap

class WorldListener(plugin: QuickShop) : AbstractQSListener(plugin) {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onWorldLoad(e: WorldLoadEvent) {
        /* *************************************
         * This listener fixes any broken world references. Such as hashmap
         * lookups will fail, because the World reference is different, but the
         * world value is the same.
         *  ************************************
         */
        val world = e.world
        plugin.shopLoader.loadShops(world.name)
        // Old world data
        // Nothing in the old world, therefore we don't care. No locations to update.
        val oldInWorld = plugin.shopManager.getShops(world.name) ?: return
        // New world data
        val inWorld: MutableMap<ShopChunk, MutableMap<Location, Shop>> = ConcurrentHashMap(1)
        for ((shopChunk, oldInChunk) in oldInWorld) {
            val inChunk: MutableMap<Location, Shop> = ConcurrentHashMap(1)
            // Put the new chunk were the old chunk was
            inWorld[shopChunk] = inChunk
            for (shop in oldInChunk.values) {
                shop.location.world = world
                inChunk[shop.location] = shop
            }
        }
        // Done - Now we can store the new world dataz!
        plugin.shopManager.shops[world.name] = inWorld
        // This is a workaround, because I don't get parsed chunk events when a
        // world first loads....
        // So manually tell all of these shops they're loaded.
        for (chunk in loadedChunksOrEmpty(world)) {
            runInChunkRegion(chunk) {
                plugin.shopManager.getShops(chunk)?.values?.forEach { it.onLoad() }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onWorldUnload(e: WorldUnloadEvent) {
        // FIXME: 24/11/2019 It's not necessary but ok.
        // This is a workaround, because I don't get parsed chunk events when a
        // world unloads, I think...
        // So manually tell all of these shops they're unloaded.
        for (chunk in loadedChunksOrEmpty(e.world)) {
            runInChunkRegion(chunk) {
                plugin.shopManager.getShops(chunk)?.values?.forEach { shop ->
                    if (shop.isLoaded) { // Don't unload already unloaded shops.
                        shop.onUnload()
                    }
                }
            }
        }
    }

    /**
     * チャンクを所有するスレッド上ならその場で、そうでなければそのリージョン（Folia）で実行する
     */
    private fun runInChunkRegion(chunk: Chunk, action: Runnable) {
        val world = chunk.world
        if (Bukkit.isOwnedByCurrentRegion(world, chunk.x, chunk.z)) {
            action.run()
        } else if (plugin.isEnabled) {
            Bukkit.getRegionScheduler().execute(plugin, world, chunk.x, chunk.z) { if (plugin.isEnabled) action.run() }
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()

    /**
     * 読み込み済みチャンクの一覧。Folia では全体走査の API が非対応として例外を出すことがあるので、その場合は空を返し、
     * 各チャンクの読み込み・解放イベント（所有リージョンで発火する）の処理に任せる。
     */
    private fun loadedChunksOrEmpty(world: org.bukkit.World): Array<org.bukkit.Chunk> = try {
        world.loadedChunks
    } catch (failure: UnsupportedOperationException) {
        Util.debugLog("World#getLoadedChunks is unavailable on this server: ${failure.message}")
        emptyArray()
    }
}
