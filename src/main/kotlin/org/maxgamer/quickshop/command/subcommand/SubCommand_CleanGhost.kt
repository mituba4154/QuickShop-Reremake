/*
 * This file is a part of project QuickShop, the name is SubCommand_CleanGhost.kt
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
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.deleteOnShopThread
import org.maxgamer.quickshop.command.runOnShopThread
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog

class SubCommand_CleanGhost(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty() || !"confirm".equals(cmdArg[0], ignoreCase = true)) {
            MsgUtil.sendDirectMessage(
                sender,
                "${ChatColor.YELLOW}This command will purge all shops that: have corrupted data / are created in disallowed or unloaded worlds / trade with blacklisted items! Please make sure you have a backup of your shops data! Use /qs cleanghost to confirm the purge."
            )
            return
        }
        MsgUtil.sendDirectMessage(
            sender,
            "${ChatColor.GREEN}Starting to check for ghost shops (missing container blocks). All non-existing shops will be removed..."
        )

        // 走査と待機は非同期で行い、ブロックやショップ削除はそのショップを所有するスレッドで行う
        plugin.server.asyncScheduler.runNow(plugin) {
            MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}Starting async thread, please wait...")
            Util.backupDatabase() // Already warn the user, don't care about backup result.
            for (shop in plugin.shopManager.allShops) {
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GRAY}Checking the shop $shop metadata and location block state...")
                val corruption = when {
                    shop.item.type == Material.AIR -> "because of corrupted item data."
                    !shop.location.isWorldLoaded -> "because the its world is not loaded."
                    shop.owner == null -> "because of corrupted owner data."
                    else -> null
                }
                if (corruption != null) {
                    MsgUtil.sendDirectMessage(sender, "${ChatColor.YELLOW}Deleting shop $shop $corruption")
                    plugin.logEvent(ShopRemoveLog(Util.getSenderUniqueId(sender), "/qs cleanghost command", shop.saveToInfoStorage()))
                    plugin.deleteOnShopThread(shop)
                    continue
                }
                // Shop exist check
                plugin.runOnShopThread(shop) {
                    Util.debugLog("Posted to the owning region thread to continue accessing Bukkit API for shop $shop")
                    if (!shop.isDeleted && !Util.canBeShop(shop.location.block)) {
                        MsgUtil.sendDirectMessage(
                            sender,
                            "${ChatColor.YELLOW}Deleting shop $shop because it is no longer on the target location or it is not allowed to create shops in this location."
                        )
                        shop.delete()
                    }
                }
                try {
                    Thread.sleep(20) // Have a rest, don't blow up the server threads.
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@runNow
                }
            }
            MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}All shops have been checked!")
        }
    }
}
