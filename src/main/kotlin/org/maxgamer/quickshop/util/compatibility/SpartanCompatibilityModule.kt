/*
 * This file is a part of project QuickShop, the name is SpartanCompatibilityModule.kt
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

import me.vagdedes.spartan.api.API
import me.vagdedes.spartan.api.PlayerViolationEvent
import me.vagdedes.spartan.system.Enums
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.compatibility.AbstractQSCompatibilityModule
import org.maxgamer.quickshop.util.Util
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class SpartanCompatibilityModule(plugin: QuickShop) : AbstractQSCompatibilityModule(plugin), Listener {
    private val ignoreList: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    override fun register() {
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    override fun unregister() {
        HandlerList.unregisterAll(this)
    }

    override val name: String
        get() = "Spartan"

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    fun onPlayerViolation(event: PlayerViolationEvent) {
        if (event.player.uniqueId in ignoreList) {
            event.isCancelled = true
        }
    }

    override fun toggle(player: Player, status: Boolean) {
        if (status) {
            Util.debugLog("Calling Spartan continue follow ${player.name} cheats detection.")
            ignoreList.remove(player.uniqueId)
            for (value in Enums.HackType.values()) {
                API.startCheck(player, value)
            }
        } else {
            ignoreList.add(player.uniqueId)
            Util.debugLog("Calling Spartan ignore ${player.name} cheats detection until we finished permission checks.")
            for (value in Enums.HackType.values()) {
                API.stopCheck(player, value)
            }
        }
    }
}
