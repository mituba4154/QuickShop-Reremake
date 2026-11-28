/*
 * This file is a part of project QuickShop, the name is QSEventManager.kt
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

package org.maxgamer.quickshop.eventmanager

import org.bukkit.Bukkit
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.event.server.ServerLoadEvent
import org.bukkit.plugin.AuthorNagException
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.eventmanager.QuickEventManager
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.util.logging.Level

class QSEventManager(private val plugin: QuickShop) : QuickEventManager, Listener, Reloadable {
    /** 照合中に再スキャンされても安全なよう、リスト全体を差し替える */
    @Volatile
    private var ignoredListener: List<ListenerContainer> = emptyList()

    init {
        plugin.server.pluginManager.registerEvents(this, plugin)
        rescan()
    }

    override fun reloadModule(): ReloadResult {
        rescan()
        return ReloadResult(ReloadStatus.SUCCESS, null, null)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun serverReloaded(event: ServerLoadEvent) {
        rescan()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun pluginDisable(event: PluginDisableEvent) {
        rescan()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun pluginEnable(event: PluginEnableEvent) {
        rescan()
    }

    @Synchronized
    private fun rescan() {
        val containers = ArrayList<ListenerContainer>()
        for (input in plugin.config.getStringList("shop.protection-checking-listener-blacklist")) {
            if (input.isNullOrEmpty()) {
                continue
            }
            try {
                // 照合に使うだけなので static 初期化子は実行しない
                val clazz = Class.forName(input, false, javaClass.classLoader)
                containers.add(ListenerContainer(clazz, input))
                Util.debugLog("Successfully added blacklist: [BINDING] " + clazz.name)
            } catch (ignored: Exception) {
                containers.add(ListenerContainer(null, input))
                Util.debugLog("Successfully added blacklist: [DYNAMIC] $input")
            } catch (ignored: LinkageError) {
                containers.add(ListenerContainer(null, input))
                Util.debugLog("Successfully added blacklist: [DYNAMIC] $input")
            }
        }
        ignoredListener = containers
    }

    override fun callEvent(event: Event) {
        if (event.isAsynchronous) {
            check(!Thread.holdsLock(plugin.server.pluginManager)) {
                event.eventName + " cannot be triggered asynchronously from inside synchronized code."
            }
            check(!Bukkit.getServer().isPrimaryThread) {
                event.eventName + " cannot be triggered asynchronously from primary server thread."
            }
        } else {
            check(Bukkit.getServer().isPrimaryThread) {
                event.eventName + " cannot be triggered asynchronously from another thread."
            }
        }
        fireEvent(event)
    }

    private fun fireEvent(event: Event) {
        val ignored = ignoredListener
        for (registration in event.handlers.registeredListeners) {
            if (!registration.plugin.isEnabled) {
                continue
            }
            val regClass: Class<*> = registration.listener.javaClass
            if (ignored.any { it.matches(regClass, registration.plugin) }) {
                continue
            }
            try {
                registration.callEvent(event)
            } catch (ex: AuthorNagException) {
                val owner = registration.plugin
                if (owner.isNaggable) {
                    owner.isNaggable = false
                    owner.server.logger.log(Level.SEVERE, String.format("Nag author(s): '%s' of '%s' about the following: %s",
                        owner.description.authors, owner.description.fullName, ex.message))
                }
            } catch (ex: Throwable) {
                plugin.server.logger.log(Level.SEVERE,
                    "Could not pass event " + event.eventName + " to " + registration.plugin.description.fullName, ex)
            }
        }
    }
}

internal class ListenerContainer(private val clazz: Class<*>?, private val clazzName: String) {

    fun matches(matching: Class<*>, plugin: Plugin): Boolean {
        if (clazz != null) {
            return matching == clazz
        }
        if (clazzName.startsWith("@")) {
            return clazzName.equals("@" + plugin.name, ignoreCase = true)
        }
        val name = matching.name
        return name.equals(clazzName, ignoreCase = true) || name.startsWith(clazzName) || name.matches(Regex(clazzName))
    }
}
