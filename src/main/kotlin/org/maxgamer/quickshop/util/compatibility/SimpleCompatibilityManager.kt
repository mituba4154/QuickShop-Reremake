/*
 * This file is a part of project QuickShop, the name is SimpleCompatibilityManager.kt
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

package org.maxgamer.quickshop.util.compatibility

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginEnableEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.compatibility.CompatibilityManager
import org.maxgamer.quickshop.api.compatibility.CompatibilityModule
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.holder.QuickShopInstanceHolder
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

class SimpleCompatibilityManager(plugin: QuickShop) : QuickShopInstanceHolder(plugin), CompatibilityManager, Listener {
    // 権限確認はリージョンスレッドからも呼ばれ、反復中に失敗モジュールを外すため並行 Map にする
    private val registeredModules: MutableMap<String, CompatibilityModule> = ConcurrentHashMap(5)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    fun scan(event: PluginEnableEvent) {
        searchAndRegisterPlugins()
    }

    fun searchAndRegisterPlugins() {
        val pluginManager = plugin.server.pluginManager
        for ((pluginName, moduleClass) in MODULE_MAP) {
            if (pluginManager.isPluginEnabled(pluginName) && !isRegistered(pluginName)) {
                try {
                    register(moduleClass)
                } catch (exception: RuntimeException) {
                    plugin.logger.log(Level.WARNING, "Could not enable compatibility with $pluginName", exception)
                } catch (exception: LinkageError) {
                    plugin.logger.log(Level.WARNING, "Could not enable compatibility with $pluginName", exception)
                }
            }
        }
    }

    override fun isRegistered(moduleName: String?): Boolean = moduleName != null && registeredModules.containsKey(moduleName)

    /**
     * Switch the compatibility mode on or off, set false to disable all we known incompatiable plugin
     * listener, set true to enable back all disabled plugin liseners. WIP
     *
     * @param status true=turn on closed listeners, false=turn off all turned on listeners.
     * @param player The player to check the listeners
     */
    override fun toggleProtectionListeners(status: Boolean, player: Player) {
        for (module in registeredModules.values) {
            try {
                module.toggle(player, status)
            } catch (e: Throwable) {
                unregister(module)
                Util.debugLog("Unregistered module ${module.name} for an error: ${e.message}")
            }
        }
    }

    override fun unregisterAll() {
        registeredModules.clear()
    }

    @Synchronized
    override fun register(module: CompatibilityModule) {
        if (!registeredModules.containsKey(module.name)) {
            plugin.logger.info("Registering ${module.name} Compatibility Module")
            module.register()
            registeredModules[module.name] = module
        }
    }

    fun register(moduleName: String) {
        val moduleClass = MODULE_MAP[moduleName] ?: throw IllegalStateException("Invalid compatibility module name: $moduleName")
        register(moduleClass)
    }

    fun register(compatibilityModuleClass: Class<out CompatibilityModule>) {
        val compatibilityModule = try {
            compatibilityModuleClass.getConstructor(plugin.javaClass).newInstance(plugin)
        } catch (e: ReflectiveOperationException) {
            throw IllegalStateException("Invalid compatibility module class: $compatibilityModuleClass", e)
        }
        register(compatibilityModule)
    }

    override fun unregister(moduleName: String) {
        plugin.logger.info("Unregistering $moduleName compatibility module")
        registeredModules.remove(moduleName)?.unregister()
    }

    override fun unregister(module: CompatibilityModule) {
        plugin.logger.info("Unregistering ${module.name} compatibility module")
        registeredModules.remove(module.name)
        module.unregister()
    }

    companion object {
        private val MODULE_MAP: Map<String, Class<out CompatibilityModule>> = mapOf(
            "NoCheatPlus" to NCPCompatibilityModule::class.java,
            "Spartan" to SpartanCompatibilityModule::class.java,
        )

        @JvmStatic
        val moduleMapping: Map<String, Class<out CompatibilityModule>>
            get() = MODULE_MAP
    }
}
