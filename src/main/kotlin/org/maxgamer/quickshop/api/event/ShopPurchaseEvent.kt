/*
 * This file is a part of project QuickShop, the name is ShopPurchaseEvent.kt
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

package org.maxgamer.quickshop.api.event

import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.inventory.Inventory
import org.maxgamer.quickshop.api.shop.Shop

/** 発注処理の開始前に発火する。確定済みの取引は [ShopSuccessPurchaseEvent] で通知する。 */
open class ShopPurchaseEvent(
    shop: Shop,
    purchaser: UUID,
    open val purchaserInventory: Inventory,
    amount: Int,
    open var total: Double
) : AbstractQSEvent(), Cancellable {
    open val shop: Shop = shop
    open val purchaser: UUID = purchaser
    open val amount: Int = amount * shop.item.amount
    @get:Deprecated("Use purchaser to handle offline players")
    open val player: Player? = Bukkit.getPlayer(purchaser)

    private var cancelled = false

    override fun isCancelled(): Boolean = cancelled

    override fun setCancelled(cancelled: Boolean) {
        this.cancelled = cancelled
    }
}
