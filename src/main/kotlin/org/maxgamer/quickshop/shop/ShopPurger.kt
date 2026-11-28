/*
 * This file is a part of project QuickShop, the name is ShopPurger.kt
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

package org.maxgamer.quickshop.shop

import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level

class ShopPurger(private val plugin: QuickShop) {
    private val executing = AtomicBoolean()

    fun purge() {
        if (!plugin.config.getBoolean("purge.enabled")) {
            plugin.logger.info("[Shop Purger] Purge is disabled.")
            return
        }
        if (!executing.compareAndSet(false, true)) {
            plugin.logger.info("[Shop Purger] A purge is already running.")
            return
        }

        try {
            plugin.server.asyncScheduler.runNow(plugin) { scanAndPurge() }
        } catch (failure: RuntimeException) {
            executing.set(false)
            throw failure
        }
    }

    private fun scanAndPurge() {
        val candidates = try {
            val config = plugin.config
            val minimumDaysOffline = config.getInt("purge.days", 360).toLong() + 1
            val cutoff = Instant.now().minus(minimumDaysOffline, ChronoUnit.DAYS).toEpochMilli()
            val deleteBanned = config.getBoolean("purge.banned")
            val skipOperators = config.getBoolean("purge.skip-op")
            val players = mutableMapOf<UUID, Boolean>()
            val matching = plugin.shopManager.allShops.mapNotNull { shop ->
                val owner = shop.owner
                val shouldDelete = players.getOrPut(owner) {
                    val player = PlayerFinder.findOfflinePlayerByUUID(owner)
                    player.hasPlayedBefore() && player.lastPlayed > 0 && !player.isOnline && (!skipOperators || !player.isOp) &&
                        (player.lastPlayed <= cutoff || (deleteBanned && player.isBanned))
                }
                if (shouldDelete) Candidate(shop, owner) else null
            }
            if (matching.isNotEmpty() && config.getBoolean("purge.backup")) {
                val fileName = "shop-purge-backup-${UUID.randomUUID()}.txt"
                Util.writeExportBackup(fileName)
                plugin.logger.info("[Shop Purger] Shop backup saved to $fileName.")
            }
            matching
        } catch (failure: Exception) {
            executing.set(false)
            plugin.logger.log(Level.WARNING, "[Shop Purger] Scan or backup failed", failure)
            return
        }

        if (candidates.isEmpty()) {
            executing.set(false)
            plugin.logger.info("[Shop Purger] No shops matched the purge criteria.")
            return
        }
        val refund = plugin.config.getBoolean("shop.refund") || plugin.config.getBoolean("purge.return-create-fee")
        val remaining = AtomicInteger(candidates.size)
        val deleted = AtomicInteger()
        fun finished() {
            if (remaining.decrementAndGet() == 0) {
                executing.set(false)
                plugin.logger.info("[Shop Purger] Removed ${deleted.get()} shops.")
            }
        }

        for ((shop, owner) in candidates) {
            val location = shop.location.clone()
            if (!location.isWorldLoaded) {
                finished()
                continue
            }
            try {
                plugin.server.regionScheduler.run(plugin, location) {
                    try {
                        if (!shop.isDeleted && shop.owner == owner && plugin.server.getPlayer(owner) == null) {
                            if (shop is ContainerShop) {
                                shop.delete(false, refund)
                            } else {
                                shop.delete(false)
                            }
                            if (shop.isDeleted) deleted.incrementAndGet()
                        }
                    } catch (failure: RuntimeException) {
                        plugin.logger.log(Level.WARNING, "[Shop Purger] Could not delete a shop at $location", failure)
                    } finally {
                        finished()
                    }
                }
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "[Shop Purger] Could not schedule deletion at $location", failure)
                finished()
            }
        }
    }

    private data class Candidate(val shop: Shop, val owner: UUID)
}
