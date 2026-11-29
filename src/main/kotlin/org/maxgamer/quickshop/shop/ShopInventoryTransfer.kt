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

    /**
     * 段階的な取引の預かり（escrow）用。[inventory] から一致する商品を [units] 個取り出して返す。
     * 足りなければ何も変えずに null を返す。インベントリを所有するスレッドで呼ぶこと。
     */
    fun planTake(inventory: Inventory, units: Int, matches: (ItemStack) -> Boolean): Reservation? {
        if (units <= 0) return null
        val before = snapshot(inventory)
        val after = before.map { it?.clone() }.toTypedArray()
        val taken = mutableListOf<ItemStack>()
        var remaining = units
        for (slot in after.indices) {
            val stack = after[slot] ?: continue
            if (stack.type.isAir || stack.amount <= 0 || !matches(stack)) continue
            val moved = minOf(remaining, stack.amount)
            taken += stack.clone().apply { amount = moved }
            stack.amount -= moved
            if (stack.amount == 0) after[slot] = null
            remaining -= moved
            if (remaining == 0) break
        }
        if (remaining != 0) return null
        return Reservation(before, after, taken)
    }

    class Reservation(
        private val before: Array<ItemStack?>,
        private val after: Array<ItemStack?>,
        val items: List<ItemStack>
    ) {
        private val changedSlots = before.indices.filter { before[it] != after[it] }

        fun apply(inventory: Inventory): Boolean {
            val current = snapshot(inventory)
            if (current.size != before.size || changedSlots.any { current[it] != before[it] }) return false
            for (slot in changedSlots) current[slot] = after[slot]?.clone()
            try {
                inventory.storageContents = current
            } catch (failure: RuntimeException) {
                throw OutcomeUnknown("Could not confirm that the reservation changed the inventory", failure)
            }
            return true
        }
    }

    /** 決済前に、実物のスタックをすべて受け取れるか、インベントリを変更せずに確認する。 */
    fun canPut(inventory: Inventory, items: List<ItemStack>): Boolean = planPut(inventory, items) != null

    private fun planPut(inventory: Inventory, items: List<ItemStack>): Array<ItemStack?>? {
        val slots = snapshot(inventory)
        val inventoryLimit = inventory.maxStackSize
        for (item in items) {
            val limit = minOf(inventoryLimit, item.maxStackSize)
            var remaining = item.amount
            if (limit <= 0 || remaining <= 0 || item.type.isAir) return null
            for (stack in slots) {
                if (stack == null || !stack.isSimilar(item)) continue
                val moved = minOf(remaining, (limit - stack.amount).coerceAtLeast(0))
                stack.amount += moved
                remaining -= moved
                if (remaining == 0) break
            }
            for (slot in slots.indices) {
                if (remaining == 0) break
                if (slots[slot]?.type?.isAir == false) continue
                val moved = minOf(remaining, limit)
                slots[slot] = item.clone().apply { amount = moved }
                remaining -= moved
            }
            if (remaining != 0) return null
        }
        return slots
    }

    /** 事前確認と同じ積み方で、現在の空きを使って全品を一度に入れる。 */
    fun deliver(inventory: Inventory, items: List<ItemStack>): Boolean {
        val contents = planPut(inventory, items) ?: return false
        try {
            inventory.storageContents = contents
        } catch (failure: RuntimeException) {
            throw OutcomeUnknown("Could not confirm the final inventory write", failure)
        }
        return true
    }

    /**
     * [items] をすべて [inventory] へ入れる。一部でも入らなければ元に戻して false を返す。
     * インベントリを所有するスレッドで呼ぶこと。
     */
    @JvmStatic
    fun put(inventory: Inventory, items: List<ItemStack>, logger: Logger): Boolean {
        if (items.isEmpty()) return true
        val before = snapshot(inventory)
        var inserted = false
        try {
            for (item in items) {
                if (inventory.addItem(item.clone()).isNotEmpty()) return false
            }
            inserted = true
            return true
        } finally {
            if (!inserted && !restore(inventory, before, logger)) {
                throw OutcomeUnknown("Could not restore the destination inventory after a rejected delivery")
            }
        }
    }

    class OutcomeUnknown(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

    /** 在庫を数えない無制限ショップ用に、商品の見本から [units] 個分のスタックを作る */
    @JvmStatic
    fun generate(prototype: ItemStack, units: Int): List<ItemStack> {
        val stackLimit = prototype.type.maxStackSize.coerceAtLeast(1)
        val stacks = mutableListOf<ItemStack>()
        var remaining = units
        while (remaining > 0) {
            val size = minOf(remaining, stackLimit)
            stacks += prototype.clone().apply { amount = size }
            remaining -= size
        }
        return stacks
    }

    private fun snapshot(inventory: Inventory): Array<ItemStack?> =
        inventory.storageContents.map { it?.clone() }.toTypedArray()

    private fun restore(inventory: Inventory?, contents: Array<ItemStack?>?, logger: Logger): Boolean {
        if (inventory == null || contents == null) return true
        try {
            inventory.storageContents = contents
            return true
        } catch (failure: RuntimeException) {
            logger.log(Level.SEVERE, "Could not restore inventory after a failed shop trade", failure)
            return false
        }
    }
}
