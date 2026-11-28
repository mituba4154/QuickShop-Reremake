/*
 * This file is a part of project QuickShop, the name is WarningSender.kt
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

import org.maxgamer.quickshop.QuickShop
import java.util.Objects

/**
 * WarningSender to prevent send too many warnings to CommandSender in short time.
 *
 * @param plugin   Main class
 * @param cooldown Time unit: ms
 * @author Ghost_chu
 */
class WarningSender(private val plugin: QuickShop, private val cooldown: Long) {
    private var lastSend: Long = 0

    /**
     * Send warning a warning
     *
     * @param text The text you want send/
     * @return Success sent, if it is in a cool-down, it will return false
     */
    @Synchronized
    fun sendWarn(text: String?): Boolean {
        if (System.currentTimeMillis() - lastSend > cooldown) {
            plugin.logger.warning(text)
            lastSend = System.currentTimeMillis()
            return true
        }
        return false
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is WarningSender && cooldown == other.cooldown && plugin == other.plugin && lastSend == other.lastSend)

    override fun hashCode(): Int = Objects.hash(cooldown, plugin, lastSend)

    override fun toString(): String = "WarningSender(cooldown=$cooldown, lastSend=$lastSend)"
}
