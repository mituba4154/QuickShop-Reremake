/*
 * This file is a part of project QuickShop, the name is ShopTransactionMessage.kt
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

package org.maxgamer.quickshop.shop

import org.maxgamer.quickshop.localization.LocalizedMessagePair

/**
 * 取引メッセージ本体。Gson で保存するため、各版のフィールド名を変えないこと（version はフィールドを持たない）。
 */
interface ShopTransactionMessage {
    /**
     * Get the version of ShopTransactionMessage
     *
     * @return the version
     */
    val version: Int

    class V1(val message: String) : ShopTransactionMessage {
        override val version: Int
            get() = 1
    }

    class V2(val message: String, val hoverItem: String?, val hoverText: String?) : ShopTransactionMessage {
        override val version: Int
            get() = 2
    }

    class V3(
        val message: LocalizedMessagePair,
        val hoverItem: String?,
        val hoverText: LocalizedMessagePair?
    ) : ShopTransactionMessage {
        override val version: Int
            get() = 3
    }
}
