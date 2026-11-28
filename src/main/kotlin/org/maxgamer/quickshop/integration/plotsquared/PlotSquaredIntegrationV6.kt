/*
 * This file is a part of project QuickShop, the name is PlotSquaredIntegrationV6.kt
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

package org.maxgamer.quickshop.integration.plotsquared

import com.google.common.eventbus.Subscribe
import com.sk89q.worldedit.regions.CuboidRegion
import org.bukkit.Location
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class PlotSquaredIntegrationV6(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    private var api: Api? = null
    @Volatile private var whitelist = false
    @Volatile private var deleteUntrusted = false

    init {
        reloadModule()
        plugin.reloadManager.register(this)
    }

    override val name: String
        get() = "PlotSquared"

    override fun canCreateShopHere(player: Player, location: Location): Boolean =
        api?.checkFlag(location, create = true) ?: !whitelist

    override fun canTradeShopHere(player: Player, location: Location): Boolean =
        api?.checkFlag(location, create = false) ?: !whitelist

    override fun load() {
        val installed = plugin.server.pluginManager.getPlugin(name) ?: return
        val loaded = Api(installed.javaClass.classLoader)
        loaded.register(this)
        api = loaded
        plugin.logger.info("Registered PlotSquared shop flags.")
    }

    override fun unload() {
        api?.unregister(this)
        api = null
    }

    @Subscribe
    fun onPlotEvent(event: Any) {
        val binding = api ?: return
        when {
            binding.isDeletion(event) -> removeShops(binding, binding.plotFromDeletion(event), null) {
                binding.isDeletionApproved(event)
            }
            deleteUntrusted && binding.isUntrust(event) -> {
                val player = binding.untrustedPlayer(event)
                removeShops(binding, binding.plotFromTrustChange(event), player)
            }
        }
    }

    private fun removeShops(binding: Api, plot: Any, owner: UUID?, stillApplies: () -> Boolean = { true }) {
        val worldName = binding.worldName(plot)
        val affected = mutableSetOf<Shop>()
        for (region in binding.regions(plot)) {
            val min = region.minimumPoint
            val max = region.maximumPoint
            for (x in (min.x shr 4)..(max.x shr 4)) {
                for (z in (min.z shr 4)..(max.z shr 4)) {
                    val shops = plugin.shopManager.getShops(worldName, x, z) ?: continue
                    for ((location, shop) in shops) {
                        if (location.blockX in min.x..max.x && location.blockZ in min.z..max.z &&
                            (owner == null || shop.owner == owner)) affected.add(shop)
                    }
                }
            }
        }

        for (shop in affected) {
            val location = shop.location.clone()
            if (!location.isWorldLoaded || !plugin.isEnabled) continue
            plugin.server.regionScheduler.execute(plugin, location) {
                if (plugin.isEnabled && !shop.isDeleted && (owner == null || shop.owner == owner) && stillApplies()) {
                    shop.delete()
                }
            }
        }
    }

    override fun reloadModule(): ReloadResult {
        whitelist = plugin.config.getBoolean("integration.plotsquared.whitelist-mode")
        deleteUntrusted = plugin.config.getBoolean("integration.plotsquared.delete-when-user-untrusted")
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private inner class Api(private val loader: ClassLoader) {
        private fun providerClass(name: String) = Class.forName("com.plotsquared.core.$name", false, loader)

        private val locationType = providerClass("location.Location")
        private val plotType = providerClass("plot.Plot")
        private val flagType = providerClass("plot.flag.PlotFlag")
        private val worldLocation = locationType.getMethod("at", String::class.java, Integer.TYPE, Integer.TYPE, Integer.TYPE)
        private val getPlot = locationType.getMethod("getPlot")
        private val getFlag = plotType.getMethod("getFlag", flagType)
        private val getWorldName = plotType.getMethod("getWorldName")
        private val getRegions = plotType.getMethod("getRegions")

        private val deletionEvent = providerClass("events.PlotDeleteEvent")
        private val untrustEvent = providerClass("events.PlayerPlotTrustedEvent")
        private val deletedPlot = deletionEvent.getMethod("getPlot")
        private val deletionResult = deletionEvent.getMethod("getEventResult")
        private val trustPlot = untrustEvent.getMethod("getPlot")
        private val wasAdded = untrustEvent.getMethod("wasAdded")
        private val getPlayer = untrustEvent.getMethod("getPlayer")

        private val plotSquared = providerClass("PlotSquared").getMethod("get").invoke(null)
        private val dispatcher = plotSquared.javaClass.getMethod("getEventDispatcher").invoke(plotSquared)
        private val addListener = dispatcher.javaClass.getMethod("registerListener", Any::class.java)
        private val removeListener = dispatcher.javaClass.getMethod("unregisterListener", Any::class.java)

        private val caption = providerClass("configuration.caption.Caption")
        private val captionOf = providerClass("configuration.caption.TranslatableCaption").getMethod("of", String::class.java)
        private val createFlag = PlotSquaredFlagFactory.create("QuickshopCreateFlag", captionOf.invoke(null, "quickshop-create"), caption)
        private val tradeFlag = PlotSquaredFlagFactory.create("QuickshopTradeFlag", captionOf.invoke(null, "quickshop-trade"), caption)

        fun register(listener: Any) {
            val flags = providerGlobalFlags
            flags.javaClass.getMethod("addAll", Collection::class.java).invoke(flags, listOf(createFlag, tradeFlag))
            addListener.invoke(dispatcher, listener)
        }

        private val providerGlobalFlags = providerClass("plot.flag.GlobalFlagContainer").getMethod("getInstance").invoke(null)

        fun unregister(listener: Any) {
            removeListener.invoke(dispatcher, listener)
        }

        fun checkFlag(location: Location, create: Boolean): Boolean {
            val world = location.world ?: return false
            val position = worldLocation.invoke(null, world.name, location.blockX, location.blockY, location.blockZ)
            val plot = getPlot.invoke(position) ?: return !whitelist
            return getFlag.invoke(plot, if (create) createFlag else tradeFlag) == true
        }

        fun isDeletion(event: Any) = deletionEvent.isInstance(event)
        fun isDeletionApproved(event: Any) = (deletionResult.invoke(event) as Enum<*>).name != "DENY"
        fun isUntrust(event: Any) = untrustEvent.isInstance(event) && wasAdded.invoke(event) == false
        fun plotFromDeletion(event: Any): Any = deletedPlot.invoke(event)
        fun plotFromTrustChange(event: Any): Any = trustPlot.invoke(event)
        fun untrustedPlayer(event: Any): UUID = getPlayer.invoke(event) as UUID
        fun worldName(plot: Any): String = getWorldName.invoke(plot) as String

        @Suppress("UNCHECKED_CAST")
        fun regions(plot: Any): Iterable<CuboidRegion> = getRegions.invoke(plot) as Iterable<CuboidRegion>
    }
}
