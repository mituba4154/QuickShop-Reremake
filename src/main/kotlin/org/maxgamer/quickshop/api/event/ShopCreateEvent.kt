/*
 * This file is a part of project QuickShop, the name is ShopCreateEvent.kt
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
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop

open class ShopCreateEvent(open val shop: Shop, creator: UUID) : AbstractQSEvent(), Cancellable {
    open val creator: UUID = creator

    @get:Deprecated("Use creator to handle offline players")
    open val player: Player? = QuickShop.getInstance().server.getPlayer(creator)

    private var cancelled = false

    override fun isCancelled(): Boolean = cancelled

    override fun setCancelled(cancelled: Boolean) {
        this.cancelled = cancelled
    }
}
