/*
 * This file is a part of project QuickShop, the name is ShopInventoryTransfer.kt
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

import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.logging.Level
import java.util.logging.Logger

internal object ShopInventoryTransfer {
    @JvmStatic
    fun move(shop: ContainerShop, playerInventory: Inventory, quantity: Int, playerReceives: Boolean, logger: Logger): Boolean {
        val prototype = shop.item
        var remaining = Math.multiplyExact(quantity, prototype.amount)
        if (remaining <= 0) return false
        val unlimited = shop.isUnlimited && !shop.isAlwaysCountingContainer
        val chest = if (unlimited) null else (shop.inventory ?: return false)
        val source = if (playerReceives) chest else playerInventory
        val destination = if (playerReceives) playerInventory else chest
        if (source != null && source === destination) return false

        val sourceBefore = source?.let(::snapshot)
        val sourceAfter = sourceBefore?.map { it?.clone() }?.toTypedArray()
        val items = mutableListOf<ItemStack>()
        if (sourceAfter != null) {
            for (slot in sourceAfter.indices) {
                val stack = sourceAfter[slot] ?: continue
                if (stack.type.isAir || stack.amount <= 0 || !shop.matches(stack)) continue
                val taken = minOf(remaining, stack.amount)
                items += stack.clone().apply { amount = taken }
                stack.amount -= taken
                if (stack.amount == 0) sourceAfter[slot] = null
                remaining -= taken
                if (remaining == 0) break
            }
            if (remaining != 0) return false
        }

        val destinationBefore = destination?.let(::snapshot)
        var inserted = false
        try {
            if (destination != null) {
                if (source == null) {
                    val stackLimit = minOf(prototype.type.maxStackSize, destination.maxStackSize)
                    if (stackLimit <= 0) return false
                    while (remaining > 0) {
                        val units = minOf(remaining, stackLimit)
                        val stack = prototype.clone().apply { amount = units }
                        if (destination.addItem(stack).isNotEmpty()) return false
                        remaining -= units
                    }
                } else if (items.any { destination.addItem(it).isNotEmpty() }) {
                    return false
                }
            }
            if (source != null && sourceAfter != null) source.storageContents = sourceAfter
            inserted = true
            return true
        } finally {
            if (!inserted) {
                restore(destination, destinationBefore, logger)
                restore(source, sourceBefore, logger)
            }
        }
    }

    private fun snapshot(inventory: Inventory): Array<ItemStack?> =
        inventory.storageContents.map { it?.clone() }.toTypedArray()

    private fun restore(inventory: Inventory?, contents: Array<ItemStack?>?, logger: Logger) {
        if (inventory == null || contents == null) return
        try {
            inventory.storageContents = contents
        } catch (failure: RuntimeException) {
            logger.log(Level.SEVERE, "Could not restore inventory after a failed shop trade", failure)
        }
    }
}
