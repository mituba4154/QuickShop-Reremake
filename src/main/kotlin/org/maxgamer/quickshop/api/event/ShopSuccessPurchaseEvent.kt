/*
 * This file is a part of project QuickShop, the name is ShopSuccessPurchaseEvent.kt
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

open class ShopSuccessPurchaseEvent(
    shop: Shop,
    purchaser: UUID,
    open val purchaserInventory: Inventory,
    amount: Int,
    private val total: Double,
    open val tax: Double
) : AbstractQSEvent(), Cancellable {
    open val shop: Shop = shop
    open val purchaser: UUID = purchaser
    open val amount: Int = amount * shop.item.amount
    @get:Deprecated("Use purchaser to handle offline players")
    open val player: Player? = Bukkit.getPlayer(purchaser)

    /** 税の控除後に受け取る金額。 */
    open val balance: Double get() = total * (1 - tax)
    open val balanceWithoutTax: Double get() = total

    private var cancelled = false

    override fun isCancelled(): Boolean = cancelled

    override fun setCancelled(cancelled: Boolean) {
        this.cancelled = cancelled
    }
}
