/*
 * This file is a part of project QuickShop, the name is LocalizedMessagePair.kt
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

package org.maxgamer.quickshop.localization

import org.maxgamer.quickshop.QuickShop

/**
 * 取引メッセージとして Gson で保存されるため、フィールド名（key, args）を変えないこと。
 */
class LocalizedMessagePair(private val key: String, private vararg val args: String) {
    fun getLocalizedMessage(locale: String?): String {
        val text = QuickShop.getInstance().textManager.of(key, *args)
        return if (locale == null) text.forLocale() else text.forLocale(locale)
    }

    companion object {
        @JvmStatic
        fun of(key: String, vararg args: String): LocalizedMessagePair = LocalizedMessagePair(key, *args)
    }
}
