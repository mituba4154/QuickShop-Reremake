/*
 * This file is a part of project QuickShop, the name is SuperiorSkyblock2Integration.kt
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

package org.maxgamer.quickshop.integration.superiorskyblock

import com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI
import com.bgsoftware.superiorskyblock.api.events.IslandChunkResetEvent
import com.bgsoftware.superiorskyblock.api.events.IslandKickEvent
import com.bgsoftware.superiorskyblock.api.events.IslandQuitEvent
import com.bgsoftware.superiorskyblock.api.events.IslandUncoopPlayerEvent
import com.bgsoftware.superiorskyblock.api.island.Island
import com.bgsoftware.superiorskyblock.api.island.IslandPrivilege
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class SuperiorSkyblock2Integration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin), Listener {
    private var onlyOwnerCanCreateShop = false
    private var deleteShopOnMemberLeave = false

    @Volatile
    private var createNeedsPrivilege: List<IslandPrivilege> = emptyList()

    @Volatile
    private var tradeNeedsPrivilege: List<IslandPrivilege> = emptyList()
    private var whitelist = false

    init {
        plugin.reloadManager.register(this)
        init()
    }

    private fun getIslandPrivilege(name: String): IslandPrivilege? = try {
        IslandPrivilege.getByName(name)
    } catch (exception: NullPointerException) {
        null
    }

    private fun readPrivileges(path: String, kind: String): List<IslandPrivilege> =
        plugin.config.getStringList(path).mapNotNull { s ->
            getIslandPrivilege(s).also {
                if (it == null) {
                    plugin.logger.log(Level.WARNING, "[SuperiorSkyblock2Integration] Invalid $kind island privilege: $s")
                }
            }
        }

    private fun init() {
        val config = plugin.config
        whitelist = config.getBoolean("integration.superiorskyblock.whitelist-mode")
        onlyOwnerCanCreateShop = config.getBoolean("integration.superiorskyblock.owner-create-only")
        deleteShopOnMemberLeave = config.getBoolean("integration.superiorskyblock.delete-shop-on-member-leave")
        createNeedsPrivilege = readPrivileges("integration.superiorskyblock.create-privilege-needs-list", "create")
        tradeNeedsPrivilege = readPrivileges("integration.superiorskyblock.trade-privilege-needs-list", "trade")
        if (deleteShopOnMemberLeave) {
            registerListener()
        }
    }

    /**
     * Return the integrated plugin name.
     * For example, Residence
     *
     * @return integrated plugin
     */
    override val name: String
        get() = "SuperiorSkyblock"

    /**
     * Check if a player can create shop here
     *
     * @param player   the player want to create shop
     * @param location shop location
     * @return If you can create shop here
     */
    override fun canCreateShopHere(player: Player, location: Location): Boolean {
        val island = SuperiorSkyblockAPI.getIslandAt(location) ?: return !whitelist
        val superiorPlayer = SuperiorSkyblockAPI.getPlayer(player)
        if (createNeedsPrivilege.any { !island.hasPermission(superiorPlayer, it) }) {
            return false
        }
        if (island.owner == superiorPlayer) {
            return true
        }
        return !onlyOwnerCanCreateShop && island.isMember(superiorPlayer)
    }

    /**
     * Check if a player can trade with shop here
     *
     * @param player   the player want to trade with shop
     * @param location shop location
     * @return If you can trade with shop here
     */
    override fun canTradeShopHere(player: Player, location: Location): Boolean {
        // Allow trading outside the island area
        val island = SuperiorSkyblockAPI.getIslandAt(location) ?: return true
        val superiorPlayer = SuperiorSkyblockAPI.getPlayer(player)
        return tradeNeedsPrivilege.all { island.hasPermission(superiorPlayer, it) }
    }

    /**
     * Loading logic
     * Execute Stage defined by IntegrationStage
     */
    override fun load() {
        if (deleteShopOnMemberLeave) {
            registerListener()
        }
    }

    /**
     * Unloding logic
     * Will execute when Quickshop unloading
     */
    override fun unload() {
        unregisterListener()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerQuitIsland(event: IslandQuitEvent) {
        val owner = event.player.uniqueId
        removeOwnerShopsOnIsland(event.island, owner, owner, "ShopOwnerQuitFromIsland")
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerKickedFromIsland(event: IslandKickEvent) {
        removeOwnerShopsOnIsland(event.island, event.target.uniqueId, event.player?.uniqueId ?: Util.getNilUniqueId(),
            "ShopOwnerKickedFromIsland")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerUnCooped(event: IslandUncoopPlayerEvent) {
        removeOwnerShopsOnIsland(event.island, event.target.uniqueId, event.player?.uniqueId ?: Util.getNilUniqueId(),
            "IslandUncoopPlayerEvent")
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onIslandChunkReset(event: IslandChunkResetEvent) {
        val shops = plugin.shopManager.getShops(event.world.name, event.chunkX, event.chunkZ) ?: return
        for (shop in shops.values.toList()) {
            scheduleRemoval(shop, Util.getNilUniqueId(), "[$name Integration]Shop $shop deleted caused by IslandChunkReset")
        }
    }

    /**
     * 島の範囲内にある、指定プレイヤー所有のショップを削除する。
     * 島の全チャンクを読み込まないよう、所有者のショップ一覧を島の範囲で絞り込む。
     */
    private fun removeOwnerShopsOnIsland(island: Island, owner: UUID, actor: UUID, cause: String) {
        for (shop in plugin.shopManager.getPlayerAllShops(owner)) {
            if (island.isInside(shop.location)) {
                scheduleRemoval(shop, actor, "[$name Integration]Shop $shop deleted caused by $cause")
            }
        }
    }

    /**
     * ショップのブロックを所有するリージョンで削除する（Folia）
     */
    private fun scheduleRemoval(shop: Shop, actor: UUID, reason: String) {
        val location = shop.location.clone()
        Util.mainThreadRun(location) {
            if (shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop) {
                return@mainThreadRun
            }
            plugin.logEvent(ShopRemoveLog(actor, reason, shop.saveToInfoStorage()))
            shop.delete()
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }
}
