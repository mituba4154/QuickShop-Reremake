/*
 * This file is a part of project QuickShop, the name is LockListener.kt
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
import org.bukkit.block.Sign
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.PermissionChecker
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class LockListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache) {

    override fun register() {
        if (plugin.config.getBoolean("shop.lock")) {
            super.register()
        } else {
            super.unregister()
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        register()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    /*
     * Removes sign when shop owner destroyed.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onBreak(e: BlockBreakEvent) {
        if (e is PermissionChecker.FakeBlockBreakEvent) {
            return
        }
        val b = e.block
        val sign = b.getState(false) as? Sign
        if (sign != null) {
            @Suppress("DEPRECATION")
            val header = sign.getLine(0)
            if (header == plugin.config.getString("lockette.private") || header == plugin.config.getString("lockette.more_users")) {
                // Ignore break lockette sign
                Util.debugLog("Skipped a dead-lock shop sign.(Lockette or other sign-lock plugin)")
                return
            }
        }
        val p = e.player
        val shop = when {
            // If the chest was a chest
            Util.canBeShop(b) -> getShopPlayer(b.location, true) ?: return // Wasn't a shop
            Util.isWallSign(b.type) -> getShopAttachedToSign(b.location) ?: return
            else -> return
        }
        // If they owned it or have bypass perms, they can destroy it
        denyUnlessOwner(e, p, shop)
    }

    private fun denyUnlessOwner(e: BlockBreakEvent, p: Player, shop: Shop) {
        if (shop.owner != p.uniqueId && !QuickShop.getPermissionManager().hasPermission(p, "quickshop.other.destroy")) {
            e.isCancelled = true
            plugin.text().of(p, "no-permission").send()
        }
    }

    /*
     * Listens for sign placement to prevent placing sign for creating protection
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    fun onSignPlace(event: BlockPlaceEvent) {
        val placedBlock = event.block
        if (placedBlock.getState(false) !is Sign) {
            return
        }
        val posShopBlock = Util.getAttached(placedBlock) ?: return
        val shop = plugin.shopManager.getShopIncludeAttached(posShopBlock.location) ?: return
        val player = event.player
        if (!shop.moderator.isOwner(player.uniqueId)) {
            plugin.text().of(player, "that-is-locked").send()
            event.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onClick(e: PlayerInteractEvent) {
        val b = e.clickedBlock ?: return
        if (!Util.canBeShop(b)) {
            return
        }
        if (e.action != Action.RIGHT_CLICK_BLOCK) {
            return // Didn't right click it, we dont care.
        }
        // Make sure they're not using the non-shop half of a double chest.
        val shop = getShopPlayer(b.location, true) ?: return
        val p = e.player
        if (!shop.moderator.isModerator(p.uniqueId)) {
            if (QuickShop.getPermissionManager().hasPermission(p, "quickshop.other.open")) {
                plugin.text().of(p, "bypassing-lock").send()
                return
            }
            plugin.text().of(p, "that-is-locked").send()
            e.isCancelled = true
        }
    }

    /*
     * Handles hopper placement
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onPlace(e: BlockPlaceEvent) {
        val b = e.block
        if (b.type != Material.HOPPER) {
            return
        }
        val p = e.player
        if (!Util.isOtherShopWithinHopperReach(b, p)) {
            return
        }
        if (QuickShop.getPermissionManager().hasPermission(p, "quickshop.other.open")) {
            plugin.text().of(p, "bypassing-lock").send()
            return
        }
        plugin.text().of(p, "that-is-locked").send()
        e.isCancelled = true
    }
}
