/*
 * This file is a part of project QuickShop, the name is BuiltInSolution.kt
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

package org.maxgamer.quickshop

import org.bukkit.ChatColor

/**
 * A class to check known issues that cause plugin boot failure.
 */
object BuiltInSolution {
    /**
     * Call if database failed to load. This checks the failure reason.
     *
     * @return The error reason.
     */
    @JvmStatic
    fun databaseError(): BootError = BootError(
        QuickShop.getInstance().logger,
        "Error connecting to the database!",
        "Please make sure your database service is running.",
        "and check the configuration in your config.yml"
    )

    /**
     * Call if economy system failed to load. This checks the failure reason.
     *
     * @return The error reason.
     */
    @JvmStatic
    fun econError(): BootError {
        val plugin = QuickShop.getInstance()
        val pluginManager = plugin.server.pluginManager
        if (pluginManager.getPlugin("Vault") == null) {
            return BootError(
                plugin.logger,
                "Vault is not installed or loaded!",
                "Please make sure Vault is installed."
            )
        }
        if (pluginManager.getPlugin("CMI") != null) {
            // 互換性の無い可能性があるプラグインを検出
            return BootError(
                plugin.logger,
                "No Economy plugin detected! Please make sure that you have a compatible economy",
                "plugin installed that is hooked into Vault and loads before QuickShop.",
                ChatColor.YELLOW.toString() + "Incompatibility detected: CMI Installed",
                "The use of the CMI Edition of Vault might fix this."
            )
        }
        return BootError(
            plugin.logger,
            "No Economy plugin detected! Please make sure that you have a",
            "compatible economy plugin installed to get Vault working."
        )
    }
}
