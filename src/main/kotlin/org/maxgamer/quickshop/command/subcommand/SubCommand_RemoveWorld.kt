/*
 * This file is a part of project QuickShop, the name is SubCommand_RemoveWorld.kt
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

package org.maxgamer.quickshop.command.subcommand

import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.deleteOnShopThread
import org.maxgamer.quickshop.command.dispatchShopsInBatches
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.Util

class SubCommand_RemoveWorld(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            plugin.sendText(sender, "command.no-world-given")
            return
        }
        val world = Bukkit.getWorld(cmdArg[0])
        if (world == null) {
            plugin.sendText(sender, "world-not-exists", cmdArg[0])
            return
        }
        val targets = plugin.shopManager.allShops.filter { it.location.world == world }
        // 他リージョンのショップはそのリージョンで削除する。件数が多くても一度にタスクを積まない
        plugin.dispatchShopsInBatches(targets, { plugin.deleteOnShopThread(it) })
        val shopsDeleted = targets.size
        Util.debugLog("Successfully deleted all shops in world ${cmdArg[0]}!")
        plugin.sendText(sender, "shops-removed-in-world", shopsDeleted.toString(), world.name)
    }
}
