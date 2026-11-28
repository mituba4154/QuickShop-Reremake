/*
 * This file is a part of project QuickShop, the name is EnhanceDisplayProtectionListener.kt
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

import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Furnace
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockPistonEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.inventory.BrewingStandFuelEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.FurnaceBurnEvent
import org.bukkit.event.inventory.FurnaceSmeltEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCreativeEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerItemHeldEvent
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class EnhanceDisplayProtectionListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache), Listener {

    private fun sendAlert(msg: String) {
        if (plugin.config.getBoolean("send-display-item-protection-alert")) {
            MsgUtil.sendGlobalAlert(msg)
        }
    }

    private fun isGuarded(itemStack: ItemStack?): Boolean = AbstractDisplayItem.checkIsGuardItemStack(itemStack)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: BlockFromToEvent) {
        val targetBlock = event.toBlock
        val shop = getShopNature(targetBlock.getRelative(BlockFace.DOWN).location, true) ?: return
        event.isCancelled = true
        shop.display?.remove()
        sendAlert("[DisplayGuard] Liuqid ${targetBlock.location} trying flow to top of shop, QuickShop already cancel it.")
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: BlockPistonExtendEvent) {
        val block = event.block.getRelative(event.direction).getRelative(BlockFace.DOWN)
        val shop = getShopRedstone(block.location, true)
            ?: findShopUnderMovedBlocks(event.blocks, event)
            ?: return
        event.isCancelled = true
        sendAlert("[DisplayGuard] Piston  ${event.block.location} trying push somethings on the shop top, QuickShop already cancel it.")
        shop.display?.remove()
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: BlockPistonRetractEvent) {
        val block = event.block.getRelative(event.direction).getRelative(BlockFace.DOWN)
        val direct = getShopNature(block.location, true)
        val shop = direct ?: findShopUnderMovedBlocks(event.blocks, event) ?: return
        event.isCancelled = true
        val action = if (direct != null) "pull" else "push"
        sendAlert("[DisplayGuard] Piston  ${event.block.location} trying $action somethings on the shop top, QuickShop already cancel it.")
        shop.display?.remove()
    }

    /**
     * ピストンで動かされるブロックの移動先の真下にあるショップを探す
     */
    private fun findShopUnderMovedBlocks(blocks: List<Block>, event: BlockPistonEvent): Shop? {
        for (moved in blocks) {
            val otherBlock = moved.getRelative(event.direction).getRelative(BlockFace.DOWN)
            if (Util.canBeShop(otherBlock)) {
                getShopNature(otherBlock.location, true)?.let { return it }
            }
        }
        return null
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: BrewingStandFuelEvent) {
        if (isGuarded(event.fuel)) {
            event.isCancelled = true
            sendAlert("[DisplayGuard] Block  ${event.block.location} trying fuel the BrewingStand with DisplayItem.")
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: FurnaceBurnEvent) {
        if (isGuarded(event.fuel)) {
            event.isCancelled = true
            val furnace = event.block.getState(false) as? Furnace ?: return
            sendAlert("[DisplayGuard] Block  ${event.block.location} trying burn with DisplayItem.")
            Util.inventoryCheck(furnace.inventory)
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun block(event: FurnaceSmeltEvent) {
        if (isGuarded(event.source) || isGuarded(event.result)) {
            event.isCancelled = true
            val furnace = event.block.getState(false) as? Furnace ?: return
            sendAlert("[DisplayGuard] Block  ${event.block.location} trying smelt with DisplayItem.")
            Util.inventoryCheck(furnace.inventory)
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun entity(e: EntityPickupItemEvent) {
        if (!isGuarded(e.item.itemStack)) {
            return
        }
        e.isCancelled = true
        // You shouldn't be able to pick up that...
        e.item.remove()
        sendAlert("[DisplayGuard] Entity ${e.entity.name} # ${e.entity.location} pickedup the displayItem, QuickShop already removed it.")
        (e.entity as? InventoryHolder)?.let { Util.inventoryCheck(it.inventory) }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun inventory(event: InventoryClickEvent) {
        val current = event.currentItem
        if (!isGuarded(current)) {
            return
        }
        val clicked = event.clickedInventory ?: return
        val location = clicked.location ?: return
        event.isCancelled = true
        sendAlert("[DisplayGuard] Inventory ${clicked.holder} at$location was clicked the displayItem, QuickShop already removed it.")
        current?.type = Material.AIR
        event.result = Event.Result.DENY
        Util.inventoryCheck(event.inventory)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun inventory(event: InventoryDragEvent) {
        if (isGuarded(event.cursor) || isGuarded(event.oldCursor)) {
            event.isCancelled = true
            Util.inventoryCheck(event.inventory)
            sendAlert("[DisplayGuard] Player  ${event.whoClicked.name} trying use DisplayItem crafting.")
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun inventory(event: InventoryCreativeEvent) {
        if (isGuarded(event.cursor) || isGuarded(event.currentItem)) {
            event.isCancelled = true
            Util.inventoryCheck(event.inventory)
            sendAlert("[DisplayGuard] Player  ${event.whoClicked.name} trying use DisplayItem crafting.")
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun item(e: PlayerItemHeldEvent) {
        val inventory = e.player.inventory
        val heldMain = isGuarded(inventory.itemInMainHand)
        val heldOff = isGuarded(inventory.itemInOffHand)
        if (heldMain) {
            inventory.setItemInMainHand(ItemStack(Material.AIR, 0))
        }
        if (heldOff) {
            inventory.setItemInOffHand(ItemStack(Material.AIR, 0))
        }
        if (heldMain || heldOff) {
            // You shouldn't be able to pick up that...
            sendAlert("[DisplayGuard] Player ${e.player.name} helded the displayItem, QuickShop already cancelled and removed it.")
            e.isCancelled = true
            Util.inventoryCheck(inventory)
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun player(event: CraftItemEvent) {
        if (isGuarded(event.currentItem) || isGuarded(event.cursor)) {
            event.isCancelled = true
            Util.inventoryCheck(event.inventory)
            sendAlert("[DisplayGuard] Player  ${event.whoClicked.name} trying use DisplayItem crafting.")
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun player(event: PlayerBucketEmptyEvent) {
        val waterBlock = event.blockClicked.getRelative(event.blockFace)
        getShopPlayer(waterBlock.getRelative(BlockFace.DOWN).location, true) ?: return
        event.isCancelled = true
        sendAlert("[DisplayGuard] Player  ${event.player.name} trying use water to move somethings on the shop top, QuickShop already remove it.")
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
}
