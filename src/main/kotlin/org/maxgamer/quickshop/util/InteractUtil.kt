/*
 * This file is a part of project QuickShop, the name is InteractUtil.kt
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

package org.maxgamer.quickshop.util

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.MemoryConfiguration
import org.maxgamer.quickshop.QuickShop
import java.util.EnumMap

/***
 * Util class for interacting with shop
 *
 * @author sandtechnology
 * @since 4.0.5.0
 */
object InteractUtil {
    private val SNEAKING_ACTION_MAPPING = EnumMap<Action, Boolean>(Action::class.java)

    @Volatile
    private var mode = Mode.ONLY

    @Volatile
    private var initialized = false

    @JvmStatic
    fun init(configuration: ConfigurationSection?) {
        val section = configuration ?: MemoryConfiguration()
        mode = Mode.getMode(section.getInt("interact-mode", 0))
        SNEAKING_ACTION_MAPPING[Action.CREATE] = section.getBoolean("sneak-to-create")
        SNEAKING_ACTION_MAPPING[Action.TRADE] = section.getBoolean("sneak-to-trade")
        SNEAKING_ACTION_MAPPING[Action.CONTROL] = section.getBoolean("sneak-to-control")
        initialized = true
    }

    /**
     * Check if can interact with shop
     *
     * @param action     the action taking
     * @param isSneaking is the player sneaking
     * @return if can interact with shop
     */
    @JvmStatic
    fun check(action: Action, isSneaking: Boolean): Boolean {
        if (!initialized) {
            init(QuickShop.getInstance().config.getConfigurationSection("shop.interact"))
        }
        //Hopefully some coders can read this
        val sneakAllowed = SNEAKING_ACTION_MAPPING[action] ?: false
        return when (mode) {
            Mode.ONLY -> sneakAllowed == isSneaking
            Mode.BOTH -> sneakAllowed || !isSneaking
            Mode.REVERSED -> !isSneaking || !sneakAllowed
        }
    }

    enum class Mode {
        ONLY, BOTH, REVERSED;

        companion object {
            /**
             * Return the mode by int value
             *
             * @param mode int value
             * @return the mode by int value, return ONLY when out of bounds
             */
            @JvmStatic
            fun getMode(mode: Int): Mode = entries.getOrElse(mode) { ONLY }
        }
    }

    enum class Action {
        CREATE, TRADE, CONTROL
    }
}
