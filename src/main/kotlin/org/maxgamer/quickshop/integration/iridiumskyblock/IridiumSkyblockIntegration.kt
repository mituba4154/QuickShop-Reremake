/*
 * This file is a part of project QuickShop, the name is IridiumSkyblockIntegration.kt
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


package org.maxgamer.quickshop.integration.iridiumskyblock

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventException
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.Optional
import java.util.UUID
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class IridiumSkyblockIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin), Listener {
    private val api = Api(checkNotNull(plugin.server.pluginManager.getPlugin("IridiumSkyblock")))

    @Volatile
    private var onlyOwnerCanCreateShop = ownerOnly()

    init {
        plugin.reloadManager.register(this)
    }

    override val name: String
        get() = "IridiumSkyblock"

    override fun canCreateShopHere(player: Player, location: Location): Boolean {
        return try {
            val island = api.findIsland(location) ?: return false
            val owner = api.owner(island)
            player.uniqueId == owner || (!onlyOwnerCanCreateShop && player.uniqueId in api.members(island))
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "IridiumSkyblock permission check failed", exception)
            false
        }
    }

    override fun canTradeShopHere(player: Player, location: Location) = true

    override fun load() {
        if (!plugin.config.getBoolean("integration.iridiumskyblock.delete-shop-on-member-leave")) return
        try {
            registerIslandEvent("IslandDeleteEvent", false)
            registerIslandEvent("IslandRegenEvent", false)
            registerIslandEvent("UserKickEvent", true)
        } catch (exception: ReflectiveOperationException) {
            HandlerList.unregisterAll(this)
            plugin.logger.log(Level.WARNING, "Could not register IridiumSkyblock shop cleanup", exception)
        }
    }

    private fun registerIslandEvent(name: String, singleMember: Boolean) {
        val eventType = api.event(name)
        val getIsland = eventType.getMethod("getIsland")
        val getUser = if (singleMember) eventType.getMethod("getUser") else null
        Bukkit.getPluginManager().registerEvent(eventType, this, EventPriority.MONITOR, { _, event ->
            try {
                val island = getIsland.invoke(event)
                if (getUser == null) {
                    val members = api.members(island)
                    plugin.shopManager.allShops.filter { it.owner in members && api.contains(island, it.location) }
                        .forEach(::scheduleRemoval)
                } else {
                    val owner = api.uuid(getUser.invoke(event))
                    plugin.shopManager.getPlayerAllShops(owner).filter { api.contains(island, it.location) }
                        .forEach(::scheduleRemoval)
                }
            } catch (exception: ReflectiveOperationException) {
                throw EventException(exception)
            }
        }, plugin, true)
    }

    private fun scheduleRemoval(shop: Shop) {
        val location = shop.location.clone()
        if (!location.isWorldLoaded || !plugin.isEnabled) return
        Bukkit.getRegionScheduler().run(plugin, location) {
            if (!plugin.isEnabled || shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop) return@run
            plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "IridiumSkyblock island membership changed",
                shop.saveToInfoStorage()))
            shop.delete()
        }
    }

    override fun unload() = HandlerList.unregisterAll(this)

    override fun reloadModule(): ReloadResult {
        onlyOwnerCanCreateShop = ownerOnly()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private fun ownerOnly() = plugin.config.getBoolean("integration.iridiumskyblock.owner-create-only")

    private class Api(provider: Plugin) {
        private val loader = provider.javaClass.classLoader
        private fun type(name: String) = Class.forName("com.iridium.iridiumskyblock.$name", false, loader)
        fun event(name: String): Class<out Event> = type("api.$name").asSubclass(Event::class.java)

        private val instance = type("api.IridiumSkyblockAPI").getMethod("getInstance")
        private val world = instance.returnType.getMethod("isIslandWorld", World::class.java)
        private val lookup = instance.returnType.getMethod("getIslandViaLocation", Location::class.java)
        private val island = type("database.Island")
        private val owner = island.getMethod("getOwner")
        private val users = island.getMethod("getMembers")
        private val within = island.getMethod("isInIsland", Location::class.java)
        private val userId = owner.returnType.getMethod("getUuid")

        fun findIsland(location: Location): Any? {
            val current = instance.invoke(null)
            if (world.invoke(current, location.world) != true) return null
            return (lookup.invoke(current, location) as Optional<*>).orElse(null)
        }

        fun contains(island: Any, location: Location): Boolean = within.invoke(island, location) == true

        fun owner(island: Any): UUID = uuid(owner.invoke(island))

        fun members(island: Any): Set<UUID> = (users.invoke(island) as List<*>).filterNotNull().map(::uuid).toSet()

        fun uuid(user: Any): UUID = userId.invoke(user) as UUID
    }
}
