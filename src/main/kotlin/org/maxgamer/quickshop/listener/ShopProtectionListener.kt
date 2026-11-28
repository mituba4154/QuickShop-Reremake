/*
 * This file is a part of project QuickShop, the name is ShopProtectionListener.kt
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

import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Entity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockRedstoneEvent
import org.bukkit.event.block.BlockSpreadEvent
import org.bukkit.event.block.SpongeAbsorbEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.inventory.HopperInventorySearchEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.world.StructureGrowEvent
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

class ShopProtectionListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache) {
    private var useEnhanceProtection = false
    private var sendProtectionAlert = false

    init {
        readConfig()
    }

    private fun readConfig() {
        sendProtectionAlert = plugin.config.getBoolean("send-shop-protection-alert", false)
        useEnhanceProtection = plugin.config.getBoolean("shop.enchance-shop-protect", true)
    }

    override fun reloadModule(): ReloadResult {
        readConfig()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    // Prevent skulker box or shop sign being pushed, see https://github.com/PotatoCraft-Studio/QuickShop-Reremake/issues/248
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun onBlockBeingPushed(event: BlockPistonExtendEvent) {
        if (useEnhanceProtection && event.blocks.any { getShopRedstone(it.location, true) != null }) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockExplode(e: BlockExplodeEvent) {
        handleExplosion(e.blockList(), includeSigns = true) { e.isCancelled = true }
    }

    /*
     * Handles shops breaking through explosions
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onExplode(e: EntityExplodeEvent) {
        handleExplosion(e.blockList(), includeSigns = false) { e.isCancelled = true }
    }

    /**
     * 爆発に巻き込まれたショップを保護するか削除する。爆発範囲のブロックはイベントを発生させたリージョンが所有している。
     */
    private inline fun handleExplosion(blocks: List<Block>, includeSigns: Boolean, cancel: () -> Unit) {
        for (b in blocks.toList()) {
            var shop = getShopNature(b.location, true)
            if (shop == null && includeSigns) {
                shop = getShopNextTo(b)
            }
            if (shop == null) {
                continue
            }
            if (plugin.config.getBoolean("protect.explode")) {
                cancel()
            } else {
                plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "BlockBreak(explode)", shop.saveToInfoStorage()))
                shop.delete()
            }
        }
    }

    /**
     * Gets the shop a sign is attached to
     *
     * @param block The sign block
     * @return The shop
     */
    private fun getShopNextTo(block: Block): Shop? {
        val attached = Util.getAttached(block) ?: return null
        return getShopNature(attached.location, false)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockFromTo(e: BlockFromToEvent) {
        if (useEnhanceProtection && getShopNature(e.toBlock.location, true) != null) {
            e.isCancelled = true
        }
    }

    // Protect Redstone active shop
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockRedstoneChange(event: BlockRedstoneEvent) {
        if (useEnhanceProtection && getShopRedstone(event.block.location, true) != null) {
            event.newCurrent = event.oldCurrent
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockSpread(e: BlockSpreadEvent) {
        if (!useEnhanceProtection) {
            return
        }
        val newBlock = e.newState.block
        getShopNature(newBlock.location, true) ?: return
        getShopNature(newBlock.getRelative(BlockFace.DOWN).location, true) ?: return
        e.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onHopperSearch(event: HopperInventorySearchEvent) {
        if (!plugin.config.getBoolean("protect.hopper")
            || event.containerType != HopperInventorySearchEvent.ContainerType.SOURCE) {
            return
        }
        val inventory = event.inventory ?: return
        val source = inventory.location ?: event.searchBlock.location
        if (getShopRedstone(source, true) != null) {
            event.setInventory(null)
            if (sendProtectionAlert) {
                MsgUtil.sendGlobalAlert("[QuickShop] Blocked item extraction at " + event.block.location)
            }
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    fun onInventoryMove(event: InventoryMoveItemEvent) {
        if (!plugin.config.getBoolean("protect.hopper")) {
            return
        }
        val loc = event.source.location ?: return
        getShopRedstone(loc, true) ?: return
        event.isCancelled = true
        val location = event.initiator.location ?: return
        when (val holder = event.initiator.holder) {
            is Entity -> holder.remove()
            is Block -> location.block.breakNaturally()
            else -> Util.debugLog("Unknown location = $loc")
        }
        if (sendProtectionAlert) {
            MsgUtil.sendGlobalAlert("[DisplayGuard] Defend a item steal action at$location")
        }
    }

    // Protect Entity pickup shop
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onMobChangeBlock(event: EntityChangeBlockEvent) {
        val shop = getShopNature(event.block.location, true) ?: return
        if (plugin.config.getBoolean("protect.entity")) {
            event.isCancelled = true
            return
        }
        plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "EntityChanges", shop.saveToInfoStorage()))
        shop.delete()
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onStructureGrow(event: StructureGrowEvent) {
        if (useEnhanceProtection && event.blocks.any { getShopNature(it.location, true) != null }) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onSponging(event: SpongeAbsorbEvent) {
        if (useEnhanceProtection && event.blocks.any { getShopNature(it.location, true) != null }) {
            event.isCancelled = true
        }
    }
}
