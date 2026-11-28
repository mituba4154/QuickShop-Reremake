/*
 * This file is a part of project QuickShop, the name is DisplayProtectionListener.kt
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

import org.bukkit.entity.Item
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.entity.EntityPortalEvent
import org.bukkit.event.entity.ItemDespawnEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerFishEvent
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.DisplayType
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class DisplayProtectionListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache) {

    private val useEnhanceProtection = plugin.config.getBoolean("shop.enchance-display-protect")

    init {
        if (useEnhanceProtection) {
            plugin.server.pluginManager.registerEvents(EnhanceDisplayProtectionListener(plugin, cache), plugin)
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        val status = if (useEnhanceProtection == plugin.config.getBoolean("shop.enchance-display-protect")) {
            ReloadStatus.SUCCESS
        } else {
            ReloadStatus.REQUIRE_RESTART
        }
        return ReloadResult.builder().status(status).build()
    }

    private fun sendAlert(msg: String) {
        if (plugin.config.getBoolean("send-display-item-protection-alert")) {
            MsgUtil.sendGlobalAlert(msg)
        }
    }

    private val usingRealItem: Boolean
        get() = AbstractDisplayItem.getNowUsing() == DisplayType.REALITEM

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun portal(event: EntityPortalEvent) {
        if (!usingRealItem) {
            return
        }
        val item = event.entity as? Item ?: return
        if (AbstractDisplayItem.checkIsGuardItemStack(item.itemStack)) {
            event.isCancelled = true
            item.remove()
            sendAlert("[DisplayGuard] Somebody want dupe the display by Portal at ${event.from} , QuickShop already cancel it.")
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun inventory(event: InventoryOpenEvent) {
        Util.inventoryCheck(event.inventory)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun inventory(event: InventoryPickupItemEvent) {
        if (!usingRealItem) {
            return
        }
        if (!AbstractDisplayItem.checkIsGuardItemStack(event.item.itemStack)) {
            return // We didn't care that
        }
        val loc = event.inventory.location
        val holder = event.inventory.holder
        event.isCancelled = true
        sendAlert("[DisplayGuard] Something  $holder at $loc trying pickup the DisplayItem,  you should teleport to that location and to check detail..")
        Util.inventoryCheck(event.inventory)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun item(event: ItemDespawnEvent) {
        if (!usingRealItem) {
            return
        }
        if (AbstractDisplayItem.checkIsGuardItemStack(event.entity.itemStack)) {
            event.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun player(event: PlayerFishEvent) {
        if (!usingRealItem) {
            return
        }
        if (event.state != PlayerFishEvent.State.CAUGHT_ENTITY) {
            return
        }
        val item = event.caught as? Item ?: return
        if (!AbstractDisplayItem.checkIsGuardItemStack(item.itemStack)) {
            return
        }
        event.hook.remove()
        event.isCancelled = true
        sendAlert("[DisplayGuard] Player ${event.player.name} trying hook item use Fishing Rod, QuickShop already removed it.")
        Util.inventoryCheck(event.player.inventory)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun player(event: PlayerArmorStandManipulateEvent) {
        if (!AbstractDisplayItem.checkIsGuardItemStack(event.armorStandItem)) {
            return
        }
        if (!usingRealItem) {
            return
        }
        event.isCancelled = true
        Util.inventoryCheck(event.player.inventory)
        sendAlert("[DisplayGuard] Player  ${event.player.name} trying mainipulate armorstand contains displayItem.")
    }
}
