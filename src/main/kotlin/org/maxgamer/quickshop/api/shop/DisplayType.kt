/*
 * This file is a part of project QuickShop, the name is DisplayType.kt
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

package org.maxgamer.quickshop.api.shop

import org.maxgamer.quickshop.shop.RealDisplayItem
import org.maxgamer.quickshop.shop.VirtualDisplayItem

enum class DisplayType(private val id: Int) {
    /*
     * REALITEM = USE REAL DROPPED ITEM
     * ARMORSTAND = USE ARMORSTAND DISPLAY
     * VIRTUALITEM = USE VIRTUAL DROPPED ITEM (CLIENT SIDE)
     * */
    UNKNOWN(-1),
    REALITEM(0),

    //  ARMORSTAND(1),
    VIRTUALITEM(2);

    fun toID(): Int = id

    companion object {
        private val TYPE_MAP: Map<Int, DisplayType> = entries.associateBy { it.id }

        @JvmStatic
        fun fromID(id: Int): DisplayType = TYPE_MAP[id] ?: UNKNOWN

        @JvmStatic
        fun toID(displayType: DisplayType): Int = displayType.id

        @JvmStatic
        fun typeIs(displayItem: AbstractDisplayItem?): DisplayType = when (displayItem) {
            is RealDisplayItem -> REALITEM
            is VirtualDisplayItem -> VIRTUALITEM
            else -> UNKNOWN
        }
    }
}
