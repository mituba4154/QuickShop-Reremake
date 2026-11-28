/*
 * This file is a part of project QuickShop, the name is CompatibilityManager.kt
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

package org.maxgamer.quickshop.api.compatibility

import org.bukkit.entity.Player

/**
 * Manager that managing all registered compatibility for anti-cheat modules
 */
interface CompatibilityManager {
    /**
     * Check a module registered
     *
     * @param moduleName Module name
     * @return Is registered
     */
    fun isRegistered(moduleName: String?): Boolean

    /**
     * Switch the compatibility mode on or off, set false to disable all we known incompatiable plugin
     * listener, set true to enable back all disabled plugin liseners. WIP
     *
     * @param status true=turn on closed listeners, false=turn off all turned on listeners.
     * @param player The player to check the listeners
     */
    fun toggleProtectionListeners(status: Boolean, player: Player)

    /**
     * Unregister all registered compatibility modules
     */
    fun unregisterAll()

    /**
     * Register compatibility module
     *
     * @param module Compatibility module
     */
    fun register(module: CompatibilityModule)

    /**
     * Unregister a registered compatibility modules
     *
     * @param moduleName Compatibility module name
     */
    fun unregister(moduleName: String)

    /**
     * Unregister a registered compatibility modules
     *
     * @param module Compatibility module
     */
    fun unregister(module: CompatibilityModule)
}
