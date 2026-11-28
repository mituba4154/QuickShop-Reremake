/*
 * This file is a part of project QuickShop, the name is ShopContainerWatcher.kt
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
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.shop.ContainerShop
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ShopContainerWatcher @JvmOverloads constructor(private val plugin: QuickShop = QuickShop.getInstance()) {
    private val pending = ConcurrentHashMap.newKeySet<UUID>()

    fun scheduleCheck(shop: Shop) {
        val location = shop.location
        if (!location.isWorldLoaded || !plugin.isEnabled) return
        val shopId = shop.runtimeRandomUniqueId
        if (!pending.add(shopId)) return
        try {
            Bukkit.getRegionScheduler().runDelayed(plugin, location, {
                pending.remove(shopId)
                if (shop.isLoaded && !shop.isDeleted) {
                    if (shop is ContainerShop) shop.checkContainer()
                }
            }, 1)
        } catch (_: IllegalPluginAccessException) {
            pending.remove(shopId)
        }
    }
}
