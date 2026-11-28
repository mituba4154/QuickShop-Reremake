/*
 * This file is a part of project QuickShop, the name is WorldEditAdapter.kt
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

package org.maxgamer.quickshop.listener.worldedit

import com.sk89q.worldedit.EditSession
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.event.extent.EditSessionEvent
import com.sk89q.worldedit.util.eventbus.EventHandler
import com.sk89q.worldedit.util.eventbus.Subscribe
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.listener.AbstractQSListener

class WorldEditAdapter(plugin: QuickShop) : AbstractQSListener(plugin) {

    override fun register() {
        WorldEdit.getInstance().eventBus.register(this)
    }

    override fun unregister() {
        WorldEdit.getInstance().eventBus.unregister(this)
    }

    @Subscribe(priority = EventHandler.Priority.NORMAL)
    fun proxyEditSession(event: EditSessionEvent) {
        val actor = event.actor
        val world = event.world
        if (actor != null && world != null && event.stage == EditSession.Stage.BEFORE_CHANGE) {
            event.extent = WorldEditBlockListener(actor, world, event.extent, plugin)
        }
    }
}
