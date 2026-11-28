/*
 * This file is a part of project QuickShop, the name is WorldGuardFlags.kt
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

package org.maxgamer.quickshop.integration.worldguard

import org.maxgamer.quickshop.QuickShop
import java.util.Locale

enum class WorldGuardFlags {
    FLAG,
    BUILD,
    CHEST_ACCESS,
    INTERACT,
    OWN;

    companion object {
        @JvmStatic
        fun deserialize(list: List<String>): List<WorldGuardFlags> {
            val result = ArrayList<WorldGuardFlags>()
            for (v in list) {
                // 大文字小文字を区別せずに受け付ける（従来は大文字以外を無効扱いしていた）
                val flag = entries.firstOrNull { it.name == v.uppercase(Locale.ROOT) }
                if (flag == null) {
                    QuickShop.getInstance().logger.warning("Ignoring invalid flag $v")
                    continue
                }
                result.add(flag)
            }
            return result
        }

        @JvmStatic
        fun serialize(list: List<WorldGuardFlags>): List<String> = list.map { it.name }
    }
}
