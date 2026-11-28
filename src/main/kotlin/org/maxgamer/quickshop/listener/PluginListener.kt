/*
 * This file is a part of project QuickShop, the name is PluginListener.kt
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

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.compatibility.CompatibilityManager
import org.maxgamer.quickshop.api.integration.IntegratedPlugin
import org.maxgamer.quickshop.api.integration.IntegrationManager
import org.maxgamer.quickshop.api.integration.InvalidIntegratedPluginClassException
import org.maxgamer.quickshop.integration.SimpleIntegrationManager
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.compatibility.SimpleCompatibilityManager
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.Locale
import java.util.logging.Level

class PluginListener(plugin: QuickShop) : AbstractQSListener(plugin) {
    private val integrationHelper: IntegrationManager = plugin.integrationHelper
    private val compatibilityManager: CompatibilityManager = plugin.compatibilityManager

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPluginDisabled(event: PluginDisableEvent) {
        val pluginName = event.plugin.name
        val integratedPlugin = integrationHelper.integrationMap[pluginName]
        if (integratedPlugin != null) {
            Util.debugLog("[Hot Unload] Calling for unloading $pluginName")
            integratedPlugin.unload()
            integrationHelper.unregister(integratedPlugin)
        }
        (integrationHelper as? SimpleIntegrationManager)?.onTargetPluginDisabled(pluginName)
        if (pluginName in COMPATIBILITY_MODULE_LIST) {
            compatibilityManager.unregister(pluginName)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPluginEnabled(event: PluginEnableEvent) {
        val pluginName = event.plugin.name
        val pluginClass = SimpleIntegrationManager.getBuiltInIntegrationMapping()[pluginName]
        if (pluginClass != null && plugin.config.getBoolean("integration." + pluginName.lowercase(Locale.ROOT) + ".enable")
            // Folia で使えない連携は、load() で連携先の API やリスナーに触れる前に除外する
            && (integrationHelper as? SimpleIntegrationManager)?.isUsableOnThisServer(pluginClass) != false
        ) {
            try {
                val integratedPlugin: IntegratedPlugin = pluginClass.getConstructor(plugin.javaClass).newInstance(plugin)
                integratedPlugin.load()
                integrationHelper.register(integratedPlugin)
                Util.debugLog("[Hot Load] Calling for loading $pluginName")
            } catch (e: ReflectiveOperationException) {
                logHotLoadFailure(pluginClass, e)
            } catch (e: NullPointerException) {
                logHotLoadFailure(pluginClass, e)
            }
        }
        if (pluginName in COMPATIBILITY_MODULE_LIST) {
            (compatibilityManager as SimpleCompatibilityManager).register(pluginName)
        }
    }

    private fun logHotLoadFailure(pluginClass: Class<*>, cause: Throwable) {
        plugin.logger.log(Level.WARNING, "Hot load integration failed",
            InvalidIntegratedPluginClassException("Invalid Integration module class: $pluginClass", cause))
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()

    private companion object {
        val COMPATIBILITY_MODULE_LIST: Set<String> = SimpleCompatibilityManager.moduleMapping.keys
    }
}
