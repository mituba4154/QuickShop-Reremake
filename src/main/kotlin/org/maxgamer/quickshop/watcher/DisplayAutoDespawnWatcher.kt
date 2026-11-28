/*
 * This file is a part of project QuickShop, the name is DisplayAutoDespawnWatcher.kt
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
import org.bukkit.plugin.IllegalPluginAccessException
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

open class DisplayAutoDespawnWatcher(private val plugin: QuickShop, @Volatile private var range: Int) : Runnable, Reloadable {
    private val collecting = AtomicBoolean()

    constructor(plugin: QuickShop) : this(plugin, plugin.config.getInt("shop.display-despawn-range")) {
        plugin.reloadManager.register(this)
    }

    override fun reloadModule(): ReloadResult {
        range = plugin.config.getInt("shop.display-despawn-range")
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    override fun run() {
        if (plugin.shopManager.loadedShops.isEmpty() || !collecting.compareAndSet(false, true)) return
        val players = Bukkit.getOnlinePlayers().toList()
        if (players.isEmpty()) {
            finishScan(emptyList())
            return
        }

        val locations = ConcurrentLinkedQueue<ViewerPosition>()
        val pending = AtomicInteger(players.size)
        fun collected() {
            if (pending.decrementAndGet() == 0) finishScan(locations.toList())
        }
        for (player in players) {
            val finished = AtomicBoolean()
            val complete = Runnable { if (finished.compareAndSet(false, true)) collected() }
            try {
                val scheduled = player.scheduler.run(plugin, {
                    try {
                        if (player.isOnline) {
                            val position = player.location
                            locations.add(ViewerPosition(player.world.uid, position.x, position.y, position.z))
                        }
                    } finally {
                        complete.run()
                    }
                }, complete)
                if (scheduled == null) complete.run()
            } catch (_: IllegalPluginAccessException) {
                complete.run()
            }
        }
    }

    private fun finishScan(locations: List<ViewerPosition>) {
        try {
            if (!plugin.isEnabled) return
            val byWorld = locations.groupBy(ViewerPosition::world)
            val distance = range.toDouble()
            val rangeSquared = distance * distance
            for (shop in plugin.shopManager.loadedShops) {
                val position = shop.location.clone()
                if (!position.isWorldLoaded) continue
                val nearby = distance >= 0 &&
                    byWorld[position.world?.uid]?.any { it.within(position.x, position.y, position.z, rangeSquared) } == true
                Bukkit.getRegionScheduler().execute(plugin, position) {
                    if (!plugin.isEnabled || !shop.isLoaded || shop.isDeleted || shop.isDisableDisplay) return@execute
                    val display = shop.display ?: return@execute
                    if (nearby && !display.isSpawned) {
                        display.spawn()
                    } else if (!nearby && display.isSpawned) {
                        display.remove()
                    }
                }
            }
        } finally {
            collecting.set(false)
        }
    }
    private data class ViewerPosition(val world: UUID, val x: Double, val y: Double, val z: Double) {
        fun within(x: Double, y: Double, z: Double, rangeSquared: Double): Boolean {
            val dx = this.x - x
            val dy = this.y - y
            val dz = this.z - z
            return dx * dx + dy * dy + dz * dz <= rangeSquared
        }
    }
}
