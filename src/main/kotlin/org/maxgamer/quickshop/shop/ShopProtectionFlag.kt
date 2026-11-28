/*
 * This file is a part of project QuickShop, the name is ShopProtectionFlag.kt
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

/**
 * 表示アイテムの lore に Gson で埋め込む保護フラグ。
 * 既存の表示アイテムと同じ JSON になるよう、フィールド名と宣言順（itemStackString, shopLocation）を変えないこと。
 */
class ShopProtectionFlag(shopLocation: String, itemStackString: String) {
    val itemStackString: String = itemStackString
    val shopLocation: String = shopLocation

    override fun equals(other: Any?): Boolean = this === other ||
        (other is ShopProtectionFlag && itemStackString == other.itemStackString && shopLocation == other.shopLocation)

    override fun hashCode(): Int = 31 * itemStackString.hashCode() + shopLocation.hashCode()

    override fun toString(): String = "ShopProtectionFlag(itemStackString=$itemStackString, shopLocation=$shopLocation)"

    companion object {
        private const val MARK = "QuickShop DisplayItem"

        @JvmStatic
        fun getDefaultMark(): String = MARK

        @JvmStatic
        fun getMark(): String = MARK
    }
}
