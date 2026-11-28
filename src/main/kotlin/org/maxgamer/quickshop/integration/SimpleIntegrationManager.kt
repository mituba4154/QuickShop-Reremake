/*
 * This file is a part of project QuickShop, the name is SimpleIntegrationManager.kt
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

package org.maxgamer.quickshop.integration

import org.bukkit.Location
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegratedPlugin
import org.maxgamer.quickshop.api.integration.IntegrationManager
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.integration.InvalidIntegratedPluginClassException
import org.maxgamer.quickshop.integration.advancedregionmarket.AdvancedShopRegionMarketIntegration
import org.maxgamer.quickshop.integration.fabledskyblock.FabledIntegration
import org.maxgamer.quickshop.integration.factionsuuid.FactionsUUIDIntegration
import org.maxgamer.quickshop.integration.griefprevention.GriefPreventionIntegration
import org.maxgamer.quickshop.integration.iridiumskyblock.IridiumSkyblockIntegration
import org.maxgamer.quickshop.integration.lands.LandsIntegration
import org.maxgamer.quickshop.integration.plotsquared.PlotSquaredIntegrationV6
import org.maxgamer.quickshop.integration.residence.ResidenceIntegration
import org.maxgamer.quickshop.integration.superiorskyblock.SuperiorSkyblock2Integration
import org.maxgamer.quickshop.integration.towny.TownyIntegration
import org.maxgamer.quickshop.integration.worldguard.WorldGuardIntegration
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.holder.QuickShopInstanceHolder
import org.maxgamer.quickshop.util.holder.Result
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

class SimpleIntegrationManager(plugin: QuickShop) : QuickShopInstanceHolder(plugin), IntegrationManager {
    /** 保護判定はリージョンスレッドから並行に読まれるため、スレッド安全なマップで保持する */
    private val registered: MutableMap<String, IntegratedPlugin> = ConcurrentHashMap(11)

    override val integrationMap: Map<String, IntegratedPlugin>
        get() = Collections.unmodifiableMap(registered)

    override val integrations: List<IntegratedPlugin>
        get() = registered.values.toList()

    override fun searchAndRegisterPlugins() {
        val pluginManager = plugin.server.pluginManager
        for ((pluginName, integrationClass) in INTEGRATION_MAPPING) {
            if (pluginManager.isPluginEnabled(pluginName)
                && plugin.config.getBoolean("integration." + pluginName.lowercase(Locale.ROOT) + ".enable")) {
                try {
                    register(integrationClass)
                } catch (exception: Exception) {
                    plugin.logger.log(Level.WARNING, "Failed to register integration $pluginName!", exception)
                }
            }
        }
    }

    /**
     * Register custom integrated module to QuickShop integration system
     *
     * @param integratedPlugin custom integrated module
     */
    override fun register(integratedPlugin: IntegratedPlugin) {
        if (!isIntegrationClass(integratedPlugin.javaClass)) {
            throw InvalidIntegratedPluginClassException("Invaild Integration module: " + integratedPlugin.name)
        }
        if (!registered.containsKey(integratedPlugin.name)) {
            plugin.logger.info("Registering " + integratedPlugin.name + " integration")
            registered[integratedPlugin.name] = integratedPlugin
        }
    }

    /**
     * Register custom integrated module to QuickShop integration system from a class
     *
     * @param integratedPluginClass custom integrated module class
     */
    override fun register(integratedPluginClass: Class<out IntegratedPlugin>) {
        val integratedPlugin = try {
            integratedPluginClass.getConstructor(plugin.javaClass).newInstance(plugin)
        } catch (e: ReflectiveOperationException) {
            throw InvalidIntegratedPluginClassException("Invalid Integration module class: $integratedPluginClass", e)
        } catch (e: NullPointerException) {
            throw InvalidIntegratedPluginClassException("Invalid Integration module class: $integratedPluginClass", e)
        }
        register(integratedPlugin)
    }

    /**
     * Register custom integrated module to QuickShop integration system from a plugin name
     *
     * @param integratedPluginName custom integrated module name
     */
    override fun register(integratedPluginName: String) {
        val integratedPluginClass = INTEGRATION_MAPPING[integratedPluginName]
            ?: throw InvalidIntegratedPluginClassException("Invalid Integration module name: $integratedPluginName")
        register(integratedPluginClass)
    }

    private fun isIntegrationClass(clazz: Class<*>): Boolean = clazz.getDeclaredAnnotation(IntegrationStage::class.java) != null

    /**
     * Unregister integrated plugin from Integration system
     *
     * @param integratedPluginName plugin name
     */
    override fun unregister(integratedPluginName: String) {
        registered[integratedPluginName]?.let { unregister(it) }
    }

    /**
     * Unregister all integrated plugin from Integration system
     */
    override fun unregisterAll() {
        for (integratedPlugin in registered.values.toList()) {
            unregister(integratedPlugin)
        }
    }

    /**
     * Unregister integrated plugin from Integration system
     *
     * @param integratedPlugin plugin
     */
    override fun unregister(integratedPlugin: IntegratedPlugin) {
        if (!isIntegrationClass(integratedPlugin.javaClass)) {
            throw InvalidIntegratedPluginClassException()
        }
        plugin.logger.info("Unregistering " + integratedPlugin.name + " integration")
        Util.debugLog("Unregistering " + integratedPlugin.name + " integration")
        registered.remove(integratedPlugin.name)
    }

    override fun isRegistered(integrationName: String): Boolean = registered.containsKey(integrationName)

    fun callIntegrationsLoad(stage: IntegrateStage) {
        for (integratedPlugin in registered.values) {
            if (integratedPlugin.javaClass.getDeclaredAnnotation(IntegrationStage::class.java).loadStage == stage) {
                Util.debugLog("Calling for load " + integratedPlugin.name)
                integratedPlugin.load()
            }
        }
    }

    fun callIntegrationsUnload(stage: IntegrateStage) {
        for (integratedPlugin in registered.values) {
            if (integratedPlugin.javaClass.getDeclaredAnnotation(IntegrationStage::class.java).unloadStage == stage) {
                Util.debugLog("Calling for unload " + integratedPlugin.name)
                integratedPlugin.unload()
            }
        }
    }

    fun callIntegrationsCanCreate(player: Player, location: Location): Result {
        for (integratedPlugin in registered.values) {
            if (!integratedPlugin.canCreateShopHere(player, location)) {
                Util.debugLog("Cancelled by " + integratedPlugin.name)
                return Result(integratedPlugin.name)
            }
        }
        return Result.SUCCESS
    }

    fun callIntegrationsCanTrade(player: Player, location: Location): Result {
        for (integratedPlugin in registered.values) {
            if (!integratedPlugin.canTradeShopHere(player, location)) {
                Util.debugLog("Cancelled by " + integratedPlugin.name)
                return Result(integratedPlugin.name)
            }
        }
        return Result.SUCCESS
    }

    companion object {
        /**
         * 連携先プラグイン名と連携クラスの対応。クラスは連携先が有効なときだけインスタンス化されるため、
         * 連携先が無い環境でもクラス参照だけでは読み込みエラーにならない。
         */
        private val INTEGRATION_MAPPING: MutableMap<String, Class<out IntegratedPlugin>> = HashMap<String, Class<out IntegratedPlugin>>(16).apply {
            put("Factions", FactionsUUIDIntegration::class.java)
            put("GriefPrevention", GriefPreventionIntegration::class.java)
            put("Lands", LandsIntegration::class.java)
            put("PlotSquared", PlotSquaredIntegrationV6::class.java)
            put("Residence", ResidenceIntegration::class.java)
            put("Towny", TownyIntegration::class.java)
            put("WorldGuard", WorldGuardIntegration::class.java)
            put("FabledSkyblock", FabledIntegration::class.java)
            put("IridiumSkyblock", IridiumSkyblockIntegration::class.java)
            put("SuperiorSkyblock", SuperiorSkyblock2Integration::class.java)
            put("AdvancedRegionMarket", AdvancedShopRegionMarketIntegration::class.java)
        }

        @JvmStatic
        fun getBuiltInIntegrationMapping(): MutableMap<String, Class<out IntegratedPlugin>> = INTEGRATION_MAPPING
    }
}
