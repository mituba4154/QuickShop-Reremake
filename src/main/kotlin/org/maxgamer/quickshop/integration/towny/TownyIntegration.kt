/*
 * This file is a part of project QuickShop, the name is TownyIntegration.kt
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

package org.maxgamer.quickshop.integration.towny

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
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class TownyIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin), Listener {
    private val api = Api(checkNotNull(plugin.server.pluginManager.getPlugin("Towny")))

    @Volatile
    private var rules = readRules()

    init {
        plugin.reloadManager.register(this)
    }

    override val name: String
        get() = "Towny"

    override fun canCreateShopHere(player: Player, location: Location): Boolean =
        checkFlags(player, location, rules, rules.create)

    override fun canTradeShopHere(player: Player, location: Location): Boolean =
        checkFlags(player, location, rules, rules.trade)

    private fun checkFlags(player: Player, location: Location, settings: Rules, flags: List<TownyFlags>): Boolean {
        return try {
            if (settings.ignoreDisabledWorlds && !api.enabledIn(location.world)) return true
            if (!settings.whitelist && !api.isShopPlot(location)) return true
            flags.all { flag ->
                when (flag) {
                    TownyFlags.OWN -> api.ownsPlot(player, location)
                    TownyFlags.MODIFY -> api.canModifyPlot(player, location)
                    TownyFlags.SHOPTYPE -> api.isShopPlot(location)
                }
            }
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Towny shop permission check failed", exception)
            false
        }
    }

    override fun load() {
        registerEvent("TownRemoveResidentEvent") { event ->
            val settings = rules
            if (settings.deleteOnLeave) {
                val owner = api.leavingResidentId(event) ?: return@registerEvent
                val town = api.leavingTown(event)
                plugin.shopManager.getPlayerAllShops(owner).filter { api.townAt(it.location) === town }
                    .forEach(::scheduleRemoval)
            }
        }
        registerEvent("PlotClearEvent") { event ->
            if (rules.deleteOnClear) purgePlot(api.clearedPlot(event))
        }
        registerEvent("town.TownUnclaimEvent") { event ->
            if (rules.deleteOnUnclaim) purgePlot(api.unclaimedPlot(event))
        }
    }

    private fun registerEvent(name: String, action: (Event) -> Unit) {
        try {
            Bukkit.getPluginManager().registerEvent(api.event(name), this, EventPriority.MONITOR, { _, event ->
                try {
                    action(event)
                } catch (exception: ReflectiveOperationException) {
                    throw EventException(exception)
                }
            }, plugin, true)
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Towny event $name is unavailable", exception)
        }
    }

    private fun purgePlot(plot: Any?) {
        if (plot == null) return
        val world = api.plotWorld(plot) ?: return
        plugin.shopManager.getShopsInWorld(world).filter { api.plotAt(it.location) == plot }
            .forEach(::scheduleRemoval)
    }

    private fun scheduleRemoval(shop: Shop) {
        val location = shop.location.clone()
        if (!location.isWorldLoaded || !plugin.isEnabled) return
        Bukkit.getRegionScheduler().run(plugin, location) {
            if (plugin.isEnabled && !shop.isDeleted && plugin.shopManager.getShop(location, true) === shop) shop.delete()
        }
    }

    override fun unload() = HandlerList.unregisterAll(this)

    override fun reloadModule(): ReloadResult {
        rules = readRules()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private fun readRules(): Rules {
        val config = plugin.config
        return Rules(
            TownyFlags.deserialize(config.getStringList("integration.towny.create")),
            TownyFlags.deserialize(config.getStringList("integration.towny.trade")),
            config.getBoolean("integration.towny.ignore-disabled-worlds"),
            config.getBoolean("integration.towny.whitelist-mode"),
            config.getBoolean("integration.towny.delete-shop-on-resident-leave"),
            config.getBoolean("integration.towny.delete-shop-on-plot-clear"),
            config.getBoolean("integration.towny.delete-shop-on-plot-destroy")
        )
    }

    private data class Rules(
        val create: List<TownyFlags>,
        val trade: List<TownyFlags>,
        val ignoreDisabledWorlds: Boolean,
        val whitelist: Boolean,
        val deleteOnLeave: Boolean,
        val deleteOnClear: Boolean,
        val deleteOnUnclaim: Boolean
    )

    private class Api(provider: Plugin) {
        private val loader = provider.javaClass.classLoader
        private fun type(name: String) = Class.forName("com.palmergames.bukkit.towny.$name", false, loader)
        fun event(name: String): Class<out Event> = type("event.$name").asSubclass(Event::class.java)

        private val api = type("TownyAPI").getMethod("getInstance")
        private val town = api.returnType.getMethod("getTown", Location::class.java)
        private val enabled = api.returnType.getMethod("isTownyWorld", World::class.java)
        private val playerId = api.returnType.getMethod("getPlayerUUID", type("object.Resident"))
        private val plotType = type("object.WorldCoord")
        private val plotWorld = plotType.getMethod("getBukkitWorld")
        private val parse = plotType.getMethod("parseWorldCoord", Location::class.java)
        private val blockPlot = type("object.TownBlock").getMethod("getWorldCoord")
        private val plotUtil = type("utils.ShopPlotUtil")
        private val shopPlot = plotUtil.getMethod("isShopPlot", Location::class.java)
        private val owns = plotUtil.getMethod("doesPlayerOwnShopPlot", Player::class.java, Location::class.java)
        private val modify = plotUtil.getMethod("doesPlayerHaveAbilityToEditShopPlot", Player::class.java, Location::class.java)

        fun enabledIn(world: World?) = world != null && enabled.invoke(api.invoke(null), world) == true
        fun townAt(location: Location): Any? = town.invoke(api.invoke(null), location)
        fun plotAt(location: Location): Any? = parse.invoke(null, location)
        fun plotWorld(plot: Any): World? = plotWorld.invoke(plot) as? World
        fun isShopPlot(location: Location) = shopPlot.invoke(null, location) == true
        fun ownsPlot(player: Player, location: Location) = owns.invoke(null, player, location) == true
        fun canModifyPlot(player: Player, location: Location) = modify.invoke(null, player, location) == true

        fun leavingResidentId(event: Event): UUID? {
            val resident = event.javaClass.getMethod("getResident").invoke(event)
            return playerId.invoke(api.invoke(null), resident) as? UUID
        }

        fun leavingTown(event: Event): Any? = event.javaClass.getMethod("getTown").invoke(event)

        fun clearedPlot(event: Event): Any? =
            blockPlot.invoke(event.javaClass.getMethod("getTownBlock").invoke(event))

        fun unclaimedPlot(event: Event): Any? = event.javaClass.getMethod("getWorldCoord").invoke(event)
    }
}
