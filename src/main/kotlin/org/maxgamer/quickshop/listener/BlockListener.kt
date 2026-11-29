/*
 * This file is a part of project QuickShop, the name is BlockListener.kt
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

import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Sign
import org.bukkit.block.data.Directional
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.SignChangeEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.command.runOnShopThread
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PermissionChecker
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

/**
 * BlockListener to listening events about block events
 *
 * @author KaiNoMood, Ghost_chu, sandtechnology
 */
class BlockListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache) {
    private var updateSignWhenInventoryMoving = readConfig()

    private fun readConfig(): Boolean = plugin.config.getBoolean("shop.update-sign-when-inventory-moving", true)

    /*
     * Removes chests when they're destroyed.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun onBreak(e: BlockBreakEvent) {
        if (e is PermissionChecker.FakeBlockBreakEvent) {
            return
        }
        val b = e.block
        val p = e.player
        if (Util.canBeShop(b)) {
            // If the shop was a chest
            val shop = getShopPlayer(b.location, false) ?: return
            // If they're either survival or the owner, they can break it
            if (p.gameMode == GameMode.CREATIVE && p.uniqueId != shop.owner) {
                // Check SuperTool
                if (p.inventory.itemInMainHand.type == Material.GOLDEN_AXE) {
                    if (plugin.config.getBoolean("shop.disable-super-tool")) {
                        e.isCancelled = true
                        plugin.text().of(p, "supertool-is-disabled").send()
                        return
                    }
                    plugin.text().of(p, "break-shop-use-supertool").send()
                    return
                }
                e.isCancelled = true
                plugin.text().of(p, "no-creative-break", MsgUtil.getItemi18n(Material.GOLDEN_AXE.name)).send()
                return
            }
            // Cancel their current menu... Doesnt cancel other's menu's.
            plugin.shopManager.actions[p.uniqueId]?.action = ShopAction.CANCELLED
            plugin.logEvent(ShopRemoveLog(p.uniqueId, "BlockBreak(player)", shop.saveToInfoStorage()))
            shop.delete()
            plugin.text().of(p, "success-removed-shop").send()
        } else if (Util.isWallSign(b.type)) {
            if (isLocketteSign(b)) {
                // Ignore break lockette sign
                return
            }
            val shop = getShopAttachedToSign(b.location) ?: return
            // If they're in creative and not the owner, don't let them
            // (accidents happen)
            if (p.gameMode == GameMode.CREATIVE && p.uniqueId != shop.owner) {
                // Check SuperTool
                if (p.inventory.itemInMainHand.type == Material.GOLDEN_AXE) {
                    if (plugin.config.getBoolean("shop.disable-super-tool")) {
                        e.isCancelled = true
                        plugin.text().of(p, "supertool-is-disabled").send()
                        return
                    }
                    plugin.text().of(p, "break-shop-use-supertool").send()
                    val playerId = p.uniqueId
                    plugin.runOnShopThread(shop) {
                        plugin.logEvent(ShopRemoveLog(playerId, "BlockBreak(player)", shop.saveToInfoStorage()))
                        shop.onUnload()
                        shop.delete()
                    }
                    return
                }
                e.isCancelled = true
                plugin.text().of(p, "no-creative-break", MsgUtil.getItemi18n(Material.GOLDEN_AXE.name)).send()
                return
            }
            // Allow Shop owner break the shop sign(for sign replacement)
            if (plugin.config.getBoolean("shop.allow-owner-break-shop-sign") && p.uniqueId == shop.owner) {
                return
            }
            Util.debugLog("Player cannot break the shop infomation sign.")
            e.isCancelled = true
        }
    }

    private fun isLocketteSign(block: Block): Boolean {
        val sign = block.getState(false) as? Sign ?: return false
        @Suppress("DEPRECATION")
        val header = sign.getLine(0)
        return header == plugin.config.getString("lockette.private") || header == plugin.config.getString("lockette.more_users")
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    fun onInventoryMove(event: InventoryMoveItemEvent) {
        if (!updateSignWhenInventoryMoving) {
            return
        }
        val destShop = event.destination.location?.let { getShopRedstone(Util.getBlockLocation(it), true) }
        val sourceShop = event.source.location?.let { getShopRedstone(Util.getBlockLocation(it), true) }
        if (destShop != null) {
            plugin.signUpdateWatcher.scheduleSignUpdate(destShop)
        }
        if (sourceShop != null) {
            plugin.signUpdateWatcher.scheduleSignUpdate(sourceShop)
        }
    }

    /*
     * Listens for sign update to prevent other plugin or Purpur to edit the sign
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    fun onSignUpdate(event: SignChangeEvent) {
        val posShopBlock = Util.getAttached(event.block) ?: return
        val shop = plugin.shopManager.getShopIncludeAttached(posShopBlock.location) ?: return
        val player = event.player
        if (!shop.moderator.isModerator(player.uniqueId)) {
            plugin.text().of(player, "not-managed-shop").send()
            event.isCancelled = true
        }
    }

    /*
     * Listens for chest placement, so a doublechest shop can't be created.
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    fun onPlace(e: BlockPlaceEvent) {
        val placingBlock = e.block
        if (placingBlock.type != Material.CHEST) {
            return
        }
        val player = e.player
        val chest = findCombiningChest(e, placingBlock, player) ?: return
        val shop = getShopPlayer(chest.location, false) ?: return
        if (!QuickShop.getPermissionManager().hasPermission(player, "quickshop.create.double")) {
            e.isCancelled = true
            plugin.text().of(player, "no-double-chests").send()
        } else if (!shop.moderator.isModerator(player.uniqueId)) {
            e.isCancelled = true
            plugin.text().of(player, "not-managed-shop").send()
        }
    }

    /**
     * 設置したチェストが結合する相手のチェストを返す（チェストの結合仕様に基づく判定）
     */
    private fun findCombiningChest(e: BlockPlaceEvent, placingBlock: Block, player: Player): Block? {
        if (player.isSneaking) {
            val blockAgainst = e.blockAgainst
            val face = placingBlock.getFace(blockAgainst)
            return if (blockAgainst.type == Material.CHEST && face != BlockFace.UP && face != BlockFace.DOWN
                && !Util.isDoubleChest(blockAgainst.blockData)) blockAgainst else null
        }
        // Get all chest in vertical Location
        val placingChestFacing = (placingBlock.blockData as Directional).facing
        var chest: Block? = null
        for (face in Util.getVerticalFacing()) {
            // just check the right side and left side
            if (face == placingChestFacing || face == placingChestFacing.oppositeFace) {
                continue
            }
            val nearByBlock = placingBlock.getRelative(face)
            val nearByBlockData = nearByBlock.blockData
            if (nearByBlock.type == Material.CHEST
                // non double chest
                && !Util.isDoubleChest(nearByBlockData)
                // same facing
                && placingChestFacing == (nearByBlockData as Directional).facing
            ) {
                // when multiply chests competed, minecraft will always combine with right side
                if (chest == null || placingBlock.getFace(nearByBlock) == Util.getRightSide(placingChestFacing)) {
                    chest = nearByBlock
                }
            }
        }
        return chest
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        updateSignWhenInventoryMoving = readConfig()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }
}
