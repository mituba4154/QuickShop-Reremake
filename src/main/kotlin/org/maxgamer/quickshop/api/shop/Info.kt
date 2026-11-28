/*
 * This file is a part of project QuickShop, the name is Info.kt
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

package org.maxgamer.quickshop.api.shop

import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack

/**
 * Shop simple info, used for shop processing and shop creation.
 */
interface Info {
    /**
     * Shop action.
     */
    var action: ShopAction

    /**
     * Shop's selling/buying item's ItemStack.
     */
    val item: ItemStack

    /**
     * Shop's location.
     */
    val location: Location

    /**
     * Block of shop's sign, may return the null.
     */
    val signBlock: Block?

    /**
     * Get shop is or not has changed.
     *
     * @param shop The need checked with this shop.
     * @return hasChanged
     */
    fun hasChanged(shop: Shop): Boolean

    /**
     * Shop type to use
     */
    var shopType: ShopType

    /**
     * Pending create message, use as temporary store when creating shop needs select shop type.
     */
    var pendingCreateMessage: String?

    /**
     * Check if this Info marked as skip protection checks
     *
     * @return Bypassed Protection Checks
     */
    val isBypassed: Boolean
}
