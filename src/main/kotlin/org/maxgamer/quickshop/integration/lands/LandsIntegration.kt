/*
 * This file is a part of project QuickShop, the name is LandsIntegration.kt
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

package org.maxgamer.quickshop.integration.lands

import me.angeschossen.lands.api.events.LandDeleteEvent
import me.angeschossen.lands.api.events.LandUntrustPlayerEvent
import me.angeschossen.lands.api.events.PlayerLeaveLandEvent
import me.angeschossen.lands.api.events.land.DeleteReason
import me.angeschossen.lands.api.land.Land
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import me.angeschossen.lands.api.integration.LandsIntegration as LandsApi

@IntegrationStage
class LandsIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin), Listener {
    private var ignoreDisabledWorlds = false
    private var whitelist = false
    private lateinit var landsIntegration: LandsApi
    private var deleteWhenLosePermission = false
    private var deleteWhenLandDeleted = false
    private var deleteWhenLandExpired = false

    init {
        plugin.reloadManager.register(this)
        init()
    }

    private fun init() {
        landsIntegration = LandsApi(plugin)
        val config = plugin.config
        ignoreDisabledWorlds = config.getBoolean("integration.lands.ignore-disabled-worlds")
        whitelist = config.getBoolean("integration.lands.whitelist-mode")
        deleteWhenLosePermission = config.getBoolean("integration.lands.delete-on-lose-permission")
        deleteWhenLandDeleted = config.getBoolean("integration.lands.delete-on-land-deleted")
        deleteWhenLandExpired = config.getBoolean("integration.lands.delete-on-land-expired")
    }

    override val name: String
        get() = "Lands"

    override fun canCreateShopHere(player: Player, location: Location): Boolean {
        if (landsIntegration.getLandWorld(location.world) == null) {
            return ignoreDisabledWorlds
        }
        // チャンク座標は位置から計算し、チャンクの読み込みを発生させない
        val land = landsIntegration.getLand(location.world, location.blockX shr 4, location.blockZ shr 4)
            ?: return !whitelist
        return land.ownerUID == player.uniqueId || land.isTrusted(player.uniqueId)
    }

    override fun canTradeShopHere(player: Player, location: Location): Boolean {
        if (landsIntegration.getLandWorld(location.world) == null) {
            return ignoreDisabledWorlds
        }
        return true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onLandsDelete(event: LandDeleteEvent) {
        val reason = event.reason
        val expired = reason == DeleteReason.CAMP_EXPIRED
        if (if (expired) !deleteWhenLandExpired else !deleteWhenLandDeleted) {
            return
        }
        val land = event.land
        val uuids = HashSet<UUID>(land.trustedPlayers)
        uuids.add(land.ownerUID)
        deleteShopInLand(land, uuids, if (expired) Reason.EXPIRED else Reason.DELETED)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onLandsPermissionChanges(event: LandUntrustPlayerEvent) {
        if (deleteWhenLosePermission) {
            deleteShopInLand(event.land, setOf(event.targetUID), Reason.UNTRUSTED)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onLandsMember(event: PlayerLeaveLandEvent) {
        if (deleteWhenLosePermission) {
            val target = event.landPlayer?.uid ?: return
            deleteShopInLand(event.land, setOf(target), Reason.LEAVED)
        }
    }

    private fun deleteShopInLand(land: Land, targets: Collection<UUID>, reason: Reason) {
        val reasonStr = "[Lands Integration] " + reason.message
        // Getting all shop with world-chunk-shop mapping
        for ((worldName, chunks) in plugin.shopManager.shops) {
            // Matching world
            val world = plugin.server.getWorld(worldName) ?: continue
            // Matching chunk
            for ((shopChunk, shops) in chunks) {
                if (!land.hasChunk(world, shopChunk.x, shopChunk.z)) {
                    continue
                }
                // Matching Owner and delete it
                for (shop in shops.values.filter { it.owner in targets }) {
                    scheduleRemoval(shop, reasonStr)
                }
            }
        }
    }

    /**
     * ショップのブロックを所有するリージョンで削除する（Folia）
     */
    private fun scheduleRemoval(shop: Shop, reason: String) {
        val location = shop.location.clone()
        Util.mainThreadRun(location) {
            if (shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop) {
                return@mainThreadRun
            }
            plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), reason, shop.saveToInfoStorage()))
            shop.delete()
        }
    }

    private enum class Reason(val message: String) {
        UNTRUSTED("Land member was untrusted"),
        LEAVED("Land member was leave"),
        DELETED("Land was deleted"),
        EXPIRED("Land was expired")
    }

    override fun load() {
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    override fun unload() {
        HandlerList.unregisterAll(this)
    }

    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }
}
