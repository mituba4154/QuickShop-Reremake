/*
 * This file is a part of project QuickShop, the name is SubCommand_Staff.kt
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
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.command.findLookingShop
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import java.util.Locale

class SubCommand_Staff(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        // 管理できないショップは飛ばして、視線の奥にある自分のショップを探す
        val shop = plugin.findLookingShop(sender) {
            it.moderator.isModerator(sender.uniqueId) || QuickShop.getPermissionManager().hasPermission(sender, "quickshop.other.staff")
        }
        if (shop == null) {
            //no match shop
            plugin.sendText(sender, "not-looking-at-shop")
            return
        }
        when (cmdArg.size) {
            1 -> when (cmdArg[0]) {
                "clear" -> {
                    shop.clearStaffs()
                    plugin.sendText(sender, "shop-staff-cleared")
                }

                "list" -> listStaffs(sender, shop)
                else -> plugin.sendText(sender, "command.wrong-args")
            }

            2 -> {
                val profile = PlayerFinder.findPlayerProfileByName(cmdArg[1], false, plugin.isIncludeOfflinePlayer)
                if (profile == null) {
                    plugin.sendText(sender, "unknown-player")
                    return
                }
                val offlinePlayerName = profile.name ?: "null"
                when (cmdArg[0]) {
                    "add" -> {
                        shop.addStaff(profile.uuid)
                        plugin.sendText(sender, "shop-staff-added", offlinePlayerName)
                    }

                    "del" -> {
                        shop.delStaff(profile.uuid)
                        plugin.sendText(sender, "shop-staff-deleted", offlinePlayerName)
                    }

                    else -> plugin.sendText(sender, "command.wrong-args")
                }
            }

            else -> plugin.sendText(sender, "command.wrong-args")
        }
    }

    private fun listStaffs(sender: Player, shop: Shop) {
        val prefix = "${ChatColor.GREEN}${plugin.text().of(sender, "tableformat.left_begin").forLocale()}"
        val staffs = shop.staffs
        if (staffs.isEmpty()) {
            MsgUtil.sendDirectMessage(sender, "${prefix}Empty")
            return
        }
        for (uuid in staffs) {
            MsgUtil.sendDirectMessage(sender, prefix + PlayerFinder.findNameByUUID(uuid))
        }
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String>? {
        if (cmdArg.size == 1) {
            return TAB_COMPLETE_LIST
        }
        if (cmdArg.size == 2) {
            val prefix = cmdArg[0].lowercase(Locale.ROOT)
            if ("add" == prefix || "del" == cmdArg[0]) {
                return Util.getPlayerList()
            }
        }
        return emptyList()
    }

    private companion object {
        val TAB_COMPLETE_LIST = listOf("add", "del", "list", "clear")
    }
}
