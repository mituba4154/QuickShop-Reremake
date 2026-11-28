/*
 * This file is a part of project QuickShop, the name is WorldEditBlockListener.kt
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

package org.maxgamer.quickshop.listener.worldedit

import com.sk89q.worldedit.WorldEditException
import com.sk89q.worldedit.extension.platform.Actor
import com.sk89q.worldedit.extent.AbstractDelegateExtent
import com.sk89q.worldedit.extent.Extent
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldedit.world.World
import com.sk89q.worldedit.world.block.BlockStateHolder
import org.bukkit.Bukkit
import org.bukkit.Location
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog

/**
 * Proxy class to handle WorldEdit actions
 */
class WorldEditBlockListener internal constructor(
    private val actor: Actor,
    private val world: World,
    private val originalExtent: Extent,
    private val plugin: QuickShop
) : AbstractDelegateExtent(originalExtent) {

    @Throws(WorldEditException::class)
    override fun <T : BlockStateHolder<T>> setBlock(position: BlockVector3, block: T): Boolean {
        val bukkitWorld = Bukkit.getWorld(world.name) ?: return super.setBlock(position, block)
        val previous = originalExtent.getBlock(position)
        val changed = super.setBlock(position, block)
        if (!changed || !previous.blockType.material.hasContainer() || block.blockType.material.hasContainer()) {
            return changed
        }
        val location = Location(bukkitWorld, position.blockX.toDouble(), position.blockY.toDouble(), position.blockZ.toDouble())
        val shop = plugin.shopManager.getShop(location, true) ?: return true
        // 無効化後に予約すると例外で WorldEdit の編集が失敗するため、予約しない
        if (!plugin.isEnabled) return true
        // WorldEdit は任意のスレッドから呼ばれ得るため、ショップを所有するリージョンで検証してから削除する
        Bukkit.getRegionScheduler().run(plugin, location) {
            if (!plugin.isEnabled || shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop || Util.canBeShop(location.block)) {
                return@run
            }
            plugin.logger.info("Removing shop at $location because its container was removed by WorldEdit.")
            plugin.logEvent(ShopRemoveLog(actor.uniqueId ?: Util.getNilUniqueId(), "WorldEdit", shop.saveToInfoStorage()))
            shop.delete()
        }
        return true
    }
}
