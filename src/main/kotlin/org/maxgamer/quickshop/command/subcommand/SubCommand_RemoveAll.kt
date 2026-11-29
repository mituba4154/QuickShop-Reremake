/*
 * This file is a part of project QuickShop, the name is SubCommand_RemoveAll.kt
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

import org.bukkit.ChatColor
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.deleteOnShopThread
import org.maxgamer.quickshop.command.dispatchShopsInBatches
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import java.util.UUID

class SubCommand_RemoveAll(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.size != 1) {
            plugin.sendText(sender, "command.no-owner-given")
            return
        }
        //copy it first
        val shops = ArrayList(plugin.shopManager.allShops)
        val shopOwner = PlayerFinder.findPlayerProfileByName(cmdArg[0], false, plugin.isIncludeOfflinePlayer)
        if (shopOwner == null) {
            plugin.sendText(sender, "unknown-player")
            return
        }
        val target: UUID
        if (sender is OfflinePlayer && shopOwner.uuid != sender.uniqueId) {
            //Non-self shop
            if (!sender.hasPermission("quickshop.removeall.other")) {
                plugin.sendText(sender, "no-permission")
                return
            }
            target = shopOwner.uuid
        } else {
            //Self shop
            if (!sender.hasPermission("quickshop.removeall.self")) {
                plugin.sendText(sender, "no-permission")
                return
            }
            if (sender !is OfflinePlayer) {
                sender.sendMessage("${ChatColor.RED}This command can't be run by the console!")
                return
            }
            target = sender.uniqueId
        }
        val targets = shops.filter { it.owner == target }
        for (shop in targets) {
            plugin.logEvent(
                ShopRemoveLog(
                    Util.getSenderUniqueId(sender),
                    "Deleting shop $shop as requested by the /qs removeall command.",
                    shop.saveToInfoStorage()
                )
            )
        }
        // 他リージョンのショップはそのリージョンで削除する。件数が多くても一度にタスクを積まない
        plugin.dispatchShopsInBatches(targets, { plugin.deleteOnShopThread(it) })
        plugin.sendText(sender, "command.some-shops-removed", targets.size.toString())
    }

    override fun onTabComplete(sender: CommandSender, commandLabel: String, cmdArg: Array<String>): List<String>? =
        if (cmdArg.size <= 1) Util.getPlayerList() else emptyList()
}
