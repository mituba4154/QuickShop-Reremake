/*
 * This file is a part of project QuickShop, the name is AbstractProtectionListener.kt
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

import org.bukkit.Location
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.Util

abstract class AbstractProtectionListener(plugin: QuickShop, val cache: Cache?) : AbstractQSListener(plugin) {

    fun getPlugin(): QuickShop = plugin

    /**
     * Get shop for redstone events, will caching if caching enabled
     *
     * @param location        The block location
     * @param includeAttached whether to include the attached shop
     * @return The shop object
     */
    fun getShopRedstone(location: Location, includeAttached: Boolean): Shop? {
        if (cache != null) {
            return cache.find(location, includeAttached)
        }
        return if (includeAttached) {
            plugin.shopManager.getShopIncludeAttached(location)
        } else {
            plugin.shopManager.getShop(location)
        }
    }

    /**
     * Get shop for player events, won't be caching
     *
     * @param location        The block location
     * @param includeAttached whether to include the attached shop
     * @return The shop object
     */
    fun getShopPlayer(location: Location, includeAttached: Boolean): Shop? =
        if (includeAttached) plugin.shopManager.getShopIncludeAttached(location, false) else plugin.shopManager.getShop(location)

    /**
     * Get shop for nature events, may will caching but usually it doesn't will cached.
     * Because nature events usually won't check same block twice in shore time.
     *
     * @param location        The block location
     * @param includeAttached whether to include the attached shop
     * @return The shop object
     */
    fun getShopNature(location: Location, includeAttached: Boolean): Shop? =
        if (includeAttached) plugin.shopManager.getShopIncludeAttached(location, false) else plugin.shopManager.getShop(location)

    /**
     * 看板が貼り付いているブロックのショップを返す（キャッシュを使わない）
     */
    protected fun getShopAttachedToSign(location: Location): Shop? {
        val attached = Util.getAttached(location.block) ?: return null
        return plugin.shopManager.getShop(attached.location, true)
    }
}
