/*
 * This file is a part of project QuickShop, the name is CompatibilityModule.kt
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
import org.bukkit.plugin.Plugin

interface CompatibilityModule {
    /**
     * Gets the CompatibilityModule provider name
     */
    val name: String

    /**
     * Call on registering module
     */
    fun register() {
    }

    /**
     * Call on unregister module
     */
    fun unregister() {
    }

    /**
     * Gets the CompatibilityModule provider plugin instance
     *
     * 実装側の基底 QuickShopInstanceHolder が保護フィールド plugin を持つため、プロパティではなく関数で宣言する。
     *
     * @return Provider Plugin instance
     */
    fun getPlugin(): Plugin

    /**
     * Calls CompatibilityModule to toggle the detection status for player between on and off
     *
     * @param player The player
     * @param status On or Off
     */
    fun toggle(player: Player, status: Boolean)
}
