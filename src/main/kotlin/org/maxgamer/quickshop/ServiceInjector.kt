/*
 * This file is a part of project QuickShop, the name is ServiceInjector.kt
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

import org.bukkit.Bukkit
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.shop.ItemMatcher
import org.maxgamer.quickshop.database.AbstractDatabaseCore
import org.maxgamer.quickshop.localization.game.game.GameLanguage

/**
 * ServiceInjector used for "Replaceable Modules" features that allow 3rd party QuickShop addon
 * replace some modules used in QuickShop internal by register as service.
 *
 * @author Ghost_chu
 */
object ServiceInjector {
    private fun <T : Any> registered(type: Class<T>): T? =
        Bukkit.getServicesManager().getRegistration(type)?.provider

    @JvmStatic
    fun getEconomy(def: AbstractEconomy): AbstractEconomy = registered(AbstractEconomy::class.java) ?: def

    @JvmStatic
    fun getItemMatcher(def: ItemMatcher): ItemMatcher = registered(ItemMatcher::class.java) ?: def

    @JvmStatic
    fun getGameLanguage(): GameLanguage? = registered(GameLanguage::class.java)

    @JvmStatic
    fun getDatabaseCore(def: AbstractDatabaseCore): AbstractDatabaseCore =
        registered(AbstractDatabaseCore::class.java) ?: def
}
