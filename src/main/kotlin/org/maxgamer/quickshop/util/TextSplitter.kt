/*
 * This file is a part of project QuickShop, the name is TextSplitter.kt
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

import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.chat.ComponentSerializer
import java.nio.charset.StandardCharsets
import java.util.Base64

object TextSplitter {
    private const val HEADER = "!-!-!=-=-=-=-=-="
    private const val FOOTER = "=-=-=-=-=-=!-!-!"

    @JvmStatic
    fun bakeComponent(components: Array<BaseComponent>): String =
        HEADER + Base64.getEncoder().encodeToString(ComponentSerializer.toString(*components).toByteArray(StandardCharsets.UTF_8)) + FOOTER

    /**
     * [bakeComponent] で埋め込んだ部分を取り出す。埋め込みが無ければ null。
     */
    @JvmStatic
    fun deBakeItem(src: String): SpilledString? {
        if (!src.contains(HEADER)) {
            return null
        }
        val start = src.indexOf(HEADER) + HEADER.length
        val end = src.indexOf(FOOTER, start)
        if (end < 0) {
            return null
        }
        val base64 = src.substring(start, end)
        val components = ComponentSerializer.parse(String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8))
        val left = src.substringBefore(HEADER)
        val right = src.substringAfter(FOOTER, "")
        return SpilledString(left, right, components)
    }

    class SpilledString(var left: String?, var right: String?, var components: Array<BaseComponent>?) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is SpilledString && left == other.left && right == other.right
                && components.contentDeepEquals(other.components))

        override fun hashCode(): Int {
            var result = left?.hashCode() ?: 0
            result = 31 * result + (right?.hashCode() ?: 0)
            result = 31 * result + components.contentDeepHashCode()
            return result
        }

        override fun toString(): String =
            "TextSplitter.SpilledString(left=$left, right=$right, components=${components.contentDeepToString()})"
    }
}
