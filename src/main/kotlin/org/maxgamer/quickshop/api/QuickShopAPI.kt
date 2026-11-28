/*
 * This file is a part of project QuickShop, the name is QuickShopAPI.kt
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

package org.maxgamer.quickshop.api

import org.maxgamer.quickshop.api.command.CommandManager
import org.maxgamer.quickshop.api.compatibility.CompatibilityManager
import org.maxgamer.quickshop.api.database.DatabaseHelper
import org.maxgamer.quickshop.api.localization.text.TextManager
import org.maxgamer.quickshop.api.shop.ItemMatcher
import org.maxgamer.quickshop.api.shop.ShopManager
import org.maxgamer.quickshop.util.GameVersion

/**
 * The unique entry point to allow you to access most features of QuickShop
 *
 * `org.maxgamer.quickshop.api` パッケージが QuickShop の公開 API。
 */
interface QuickShopAPI {
    /**
     * Getting Compatibility Manager (usually used for anti-cheat)
     *
     * @return Compatibility Manager
     */
    val compatibilityManager: CompatibilityManager

    /**
     * Getting Shop Manager which managing most of shops
     *
     * @return Shop manager
     */
    val shopManager: ShopManager

    /**
     * Getting QuickShop current stacking item support status
     *
     * @return Stacking Item support enabled
     */
    val isAllowStack: Boolean

    /**
     * Getting QuickShop current display item support status
     *
     * @return Display item enabled
     */
    val isDisplayEnabled: Boolean

    /**
     * Getting shop limit system status
     * false if limit system is disabled
     *
     * @return Limit enabled
     */
    val isLimit: Boolean

    /**
     * Getting the mapping of permission to shop amounts
     *
     * @return Permissions <-> Shop Amounts mapping
     */
    val limits: MutableMap<String, Int>

    /**
     * Getting the helper to directly access the database
     *
     * @return The database helper
     */
    val databaseHelper: DatabaseHelper

    /**
     * Getting text manager that allow addon to create a user language locale based message
     *
     * @return The text maanger
     */
    val textManager: TextManager

    /**
     * Getting current using ItemMatcher impl
     *
     * @return The item matcher
     */
    val itemMatcher: ItemMatcher

    /**
     * Check if fee required for changing shop price
     *
     * @return requires fee
     */
    val isPriceChangeRequiresFee: Boolean

    /**
     * Getting command manager that allow addon direct access QuickShop sub-command system
     *
     * @return The command manager
     */
    val commandManager: CommandManager

    /**
     * Getting this server game version
     *
     * @return Game version
     */
    val gameVersion: GameVersion
}
