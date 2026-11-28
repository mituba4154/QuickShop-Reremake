/*
 * This file is a part of project QuickShop, the name is AbstractQSListener.kt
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

package org.maxgamer.quickshop.listener

import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.reload.Reloadable

abstract class AbstractQSListener(@JvmField protected val plugin: QuickShop) : Listener, Reloadable {
    @Volatile
    private var isRegistered = false

    init {
        plugin.reloadManager.register(this)
    }

    open fun register() {
        if (!isRegistered) {
            plugin.server.pluginManager.registerEvents(this, plugin)
            isRegistered = true
        }
    }

    open fun unregister() {
        if (isRegistered) {
            HandlerList.unregisterAll(this)
            isRegistered = false
        }
    }
}
