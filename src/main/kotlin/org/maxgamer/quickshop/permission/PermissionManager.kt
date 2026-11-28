/*
 * This file is a part of project QuickShop, the name is PermissionManager.kt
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

package org.maxgamer.quickshop.permission

import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.permission.PermissionProvider
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.logging.Level

/**
 * The manager to call permission providers
 *
 * @param plugin Instance
 */
class PermissionManager(val plugin: QuickShop) {
    val provider: PermissionProvider = BukkitPermsProvider()

    init {
        plugin.logger.info("Selected permission provider: " + provider.name)
    }

    /**
     * Check the permission for sender
     *
     * @param sender     The CommandSender you want check
     * @param permission The permission node wait to check
     * @return The result of check
     */
    fun hasPermission(sender: CommandSender, permission: String): Boolean = try {
        val result = provider.hasPermission(sender, permission)
        if (Util.isDevMode()) {
            try {
                Util.debugLog("Node: [$permission]; Result: [$result]; Sender: [${sender.name}]")
            } catch (th: Exception) {
                Util.debugLog("Exception threw when getting debug messages.")
                MsgUtil.debugStackTrace(th.stackTrace)
            }
        }
        result
    } catch (th: Exception) {
        plugin.logger.log(
            Level.WARNING,
            "Failed to processing permission response, This might or not a bug, we not sure, but you can report to both permission provider plugin author or QuickShop devs about this error",
            th
        )
        false
    }
}
