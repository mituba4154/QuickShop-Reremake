/*
 * This file is a part of project QuickShop, the name is ShopSignStorage.kt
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
 * 看板の PersistentDataContainer に Gson で保存するショップ位置。既存データ互換のためフィールド名を変えないこと。
 */
data class ShopSignStorage(
    var world: String,
    var x: Int,
    var y: Int,
    var z: Int
) {
    fun equals(world: String?, x: Int, y: Int, z: Int): Boolean =
        this.world == world && this.x == x && this.y == y && this.z == z
}
