/*
 * This file is a part of project QuickShop, the name is SubCommand_Info.kt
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
import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.MsgUtil

class SubCommand_Info(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        var buying = 0
        var selling = 0
        var chunks = 0
        var worlds = 0
        var nostock = 0
        for (inWorld in plugin.shopManager.shops.values) {
            worlds++
            for (inChunk in inWorld.values) {
                chunks++
                for (shop in inChunk.values) {
                    if (shop.isBuying) {
                        buying++
                    } else if (shop.isSelling) {
                        selling++
                    }
                    // 在庫はコンテナを読むので、所有スレッドから触れる読込済みショップだけ数える
                    if (shop.isSelling && shop.isLoaded && Bukkit.isOwnedByCurrentRegion(shop.location) && shop.remainingStock == 0) {
                        nostock++
                    }
                }
            }
        }
        MsgUtil.sendDirectMessage(sender, "${ChatColor.RED}QuickShop Statistics...")
        MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}Server UniqueID: ${plugin.serverUniqueID}")
        MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}${buying + selling} shops in $chunks chunks spread over $worlds worlds.")
        MsgUtil.sendDirectMessage(
            sender,
            "${ChatColor.GREEN}$nostock out-of-stock loaded shops (excluding doubles) which will be removed by /qs clean."
        )
        MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}QuickShop ${QuickShop.getVersion()}")
    }
}
