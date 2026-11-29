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

    /** Folia で無効化した連携（警告を一度だけ出すため） */
    private val foliaWarned: MutableSet<Class<*>> = ConcurrentHashMap.newKeySet()

    /**
     * 有効にするよう求められたが Folia で使えない保護連携の名前。これがある間はショップの作成・取引を断る
     * （設定で有効にした保護が効かないまま、保護区域内での作成・取引を許してしまわないように）。
     */
    private val blockedOnFolia: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** 設定で有効にしたのに登録できなかった保護連携。判定できないので、その間は作成・取引を拒否する */
    private val failedToRegister: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
                    failedToRegister.remove(pluginName)
                } catch (exception: Exception) {
                    failedToRegister.add(pluginName)
                    plugin.logger.log(Level.SEVERE, "Failed to register integration $pluginName; shop creation and trading " +
                        "are denied until it loads or integration.${pluginName.lowercase(Locale.ROOT)}.enable is false.", exception)
                } catch (error: LinkageError) {
                    failedToRegister.add(pluginName)
                    plugin.logger.log(Level.SEVERE, "The $pluginName API is incompatible; shop creation and trading " +
                        "are denied until integration.${pluginName.lowercase(Locale.ROOT)}.enable is false.", error)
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
        if (!isUsableOnThisServer(integratedPlugin.javaClass)) {
            return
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
        // 連携先の API を呼ぶコンストラクタもあるため、インスタンス化の前に判定する
        if (!isUsableOnThisServer(integratedPluginClass)) {
            return
        }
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
     * この連携をこのサーバーで使ってよいか。
     *
     * Folia では、QuickShop がリージョンスレッドから呼ぶ連携先 API がメインスレッド前提（同期されないグローバル状態）の
     * 組み込み連携だけを無効にし、理由を WARNING で一度だけ出す。Paper では常に true。
     * 外部プラグインが登録する独自の連携は対象外（スレッドの扱いは登録側の責任）。
     */
    fun isUsableOnThisServer(integrationClass: Class<out IntegratedPlugin>): Boolean {
        if (!Util.isFolia()) {
            return true
        }
        val reason = FOLIA_UNSAFE_INTEGRATIONS[integrationClass] ?: return true
        val pluginName = INTEGRATION_MAPPING.entries.firstOrNull { it.value == integrationClass }?.key ?: integrationClass.simpleName
        blockedOnFolia.add(pluginName)
        if (foliaWarned.add(integrationClass)) {
            plugin.logger.warning("Disabled the ${integrationClass.simpleName} integration because it cannot be used safely on Folia: $reason" +
                " QuickShop keeps this integration enabled on Paper.")
            plugin.logger.warning("Shop creation and trading are denied while this protection integration is requested on Folia." +
                " Set integration.${pluginName.lowercase(Locale.ROOT)}.enable to false to run QuickShop without it.")
        }
        return false
    }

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
        blockedOnFolia.clear()
        failedToRegister.clear()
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

    /** 連携先プラグインが無効になったら、守るべき保護も無くなるので Folia での拒否を解く */
    fun onTargetPluginDisabled(pluginName: String) {
        blockedOnFolia.remove(pluginName)
        failedToRegister.remove(pluginName)
    }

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

    internal fun canCreateWithoutPlayer(): Result {
        blockedOnFolia.firstOrNull()?.let { return Result(it) }
        failedToRegister.firstOrNull()?.let { return Result(it) }
        return registered.values.firstOrNull()?.let { Result(it.name) } ?: Result.SUCCESS
    }

    fun callIntegrationsCanCreate(player: Player, location: Location): Result {
        blockedOnFolia.firstOrNull()?.let { return Result(it) }
        failedToRegister.firstOrNull()?.let { return Result(it) }
        for (integratedPlugin in registered.values) {
            if (!checked(integratedPlugin, "create") { integratedPlugin.canCreateShopHere(player, location) }) {
                Util.debugLog("Cancelled by " + integratedPlugin.name)
                return Result(integratedPlugin.name)
            }
        }
        return Result.SUCCESS
    }

    /**
     * 保護判定を 1 件実行する。例外・クラスの解決失敗は「判定できない」とみなし、保護されていない扱いにせず拒否する。
     * 判定結果はキャッシュせず、操作のたびに呼び出す。
     */
    private inline fun checked(integration: IntegratedPlugin, action: String, check: () -> Boolean): Boolean = try {
        check()
    } catch (failure: RuntimeException) {
        plugin.logger.log(java.util.logging.Level.WARNING,
            "The ${integration.name} protection check failed while checking whether a shop can $action here; denying the action.", failure)
        false
    } catch (failure: LinkageError) {
        plugin.logger.log(java.util.logging.Level.WARNING,
            "The ${integration.name} protection API is unavailable; denying the shop $action action.", failure)
        false
    }

    fun callIntegrationsCanTrade(player: Player, location: Location): Result {
        plugin.permissionChecker.unavailableFoliaProtection()?.let { return Result(it) }
        blockedOnFolia.firstOrNull()?.let { return Result(it) }
        failedToRegister.firstOrNull()?.let { return Result(it) }
        for (integratedPlugin in registered.values) {
            if (!checked(integratedPlugin, "trade") { integratedPlugin.canTradeShopHere(player, location) }) {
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

        /**
         * Folia 上で無効にする組み込み連携と、その理由。
         *
         * いずれも連携先が Folia を公式にサポートしておらず、QuickShop がショップの作成・取引時に
         * リージョンスレッドから呼ぶ保護判定 API が、メインスレッドだけが更新する同期されないデータを読む。
         * 連携先が Folia 上で読み込まれていても（非公式の移植版など）、複数のリージョンスレッドから並行に呼ぶと
         * 競合するため無理に動かさない。
         * Towny / Residence / Lands / WorldGuard は Folia を公式にサポートしており、AdvancedRegionMarket は
         * イベントの内容を読むだけなので対象外。
         */
        private val FOLIA_UNSAFE_INTEGRATIONS: Map<Class<out IntegratedPlugin>, String> = mapOf(
            GriefPreventionIntegration::class.java to
                "GriefPrevention does not officially support Folia, and its claim lookups (DataStore#getClaimAt, Claim#checkPermission) read unsynchronized collections that only the main thread is expected to modify.",
            PlotSquaredIntegrationV6::class.java to
                "PlotSquared does not officially support Folia, and plot flag lookups read flag containers that are not safe for concurrent access from region threads.",
            FactionsUUIDIntegration::class.java to
                "Factions does not officially support Folia, and its Board/FPlayers lookups read main-thread-only maps.",
            FabledIntegration::class.java to
                "FabledSkyblock does not officially support Folia, and its island manager is only safe to use from the main thread.",
            IridiumSkyblockIntegration::class.java to
                "IridiumSkyblock does not officially support Folia, and its island cache is only safe to use from the main thread.",
            SuperiorSkyblock2Integration::class.java to
                "SuperiorSkyblock2 does not officially support Folia, and its island grid and privilege lookups assume the main thread."
        )

        @JvmStatic
        fun getBuiltInIntegrationMapping(): MutableMap<String, Class<out IntegratedPlugin>> = INTEGRATION_MAPPING
    }
}
