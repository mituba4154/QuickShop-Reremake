/*
 * This file is a part of project QuickShop, the name is ShopPurchaseLog.kt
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

package org.maxgamer.quickshop.util.logging.container

import org.maxgamer.quickshop.api.shop.ShopInfoStorage
import org.maxgamer.quickshop.api.shop.ShopType
import java.util.UUID

data class ShopPurchaseLog(
    var shop: ShopInfoStorage?,
    var type: ShopType?,
    var trader: UUID?,
    var itemName: String?,
    var itemStack: String?,
    var amount: Int,
    var balance: Double,
    var tax: Double
) : ReadableLog {
    override fun toReadableLog(): String =
        "$trader trade with shop at ${shop?.position} for ${amount}x $itemStack($itemName) with balance $balance, tax: $tax, shop data:${shop?.toJson()}"
}
