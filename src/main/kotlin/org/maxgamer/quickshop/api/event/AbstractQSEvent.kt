/*
 * This file is a part of project QuickShop, the name is AbstractQSEvent.kt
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

import org.bukkit.Bukkit
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.maxgamer.quickshop.QuickShop

abstract class AbstractQSEvent @JvmOverloads constructor(async: Boolean = !Bukkit.isPrimaryThread()) : Event(async) {
    override fun getHandlers(): HandlerList = getHandlerList()

    open fun callCancellableEvent(): Boolean {
        QuickShop.getInstance().server.pluginManager.callEvent(this)
        return this is Cancellable && isCancelled
    }

    companion object {
        private val handlers = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlers
    }
}
