/*
 * This file is a part of project QuickShop, the name is BukkitItemMatcherImpl.kt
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

package org.maxgamer.quickshop.util.matcher.item

import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.ItemMatcher

/**
 * A simple impl for ItemMatcher
 *
 * @author Ghost_chu
 */
class BukkitItemMatcherImpl(private val quickShop: QuickShop) : ItemMatcher {
    /**
     * Gets the ItemMatcher provider name
     *
     * @return Provider name
     */
    override val name: String
        get() = quickShop.name

    /**
     * Gets the ItemMatcher provider plugin instance
     *
     * @return Provider Plugin instance
     */
    override val plugin: Plugin
        get() = quickShop

    /**
     * Tests ItemStacks is matches
     * BEWARE: Different order of itemstacks you might will got different results
     *
     * @param original The original ItemStack
     * @param tester   The ItemStack will test matches with original itemstack.
     * @return The result of tests
     */
    override fun matches(original: ItemStack?, tester: ItemStack?): Boolean {
        if (original == null || tester == null) {
            return original == null && tester == null
        }
        val require = original.clone().apply { amount = 1 }
        val given = tester.clone().apply { amount = 1 }
        return ShopItemIds.matches(quickShop, require, given) || given.isSimilar(require)
    }
}
