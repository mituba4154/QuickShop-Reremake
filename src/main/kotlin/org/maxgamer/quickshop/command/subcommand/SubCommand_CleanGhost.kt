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
import org.maxgamer.quickshop.command.runOnShopThread
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import java.util.concurrent.TimeUnit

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

        // 各ショップの処理を所有リージョンに送り、次の投入は非同期スケジューラーで遅延する。
        plugin.server.asyncScheduler.runNow(plugin) {
            MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}Starting async thread, please wait...")
            Util.backupDatabase() // Already warn the user, don't care about backup result.
            val remaining = plugin.shopManager.allShops.iterator()
            val senderId = Util.getSenderUniqueId(sender)
            fun enqueueNext() {
                if (!plugin.isEnabled) return
                if (!remaining.hasNext()) {
                    MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}All shop checks have been queued.")
                    return
                }
                val shop = remaining.next()
                plugin.runOnShopThread(shop) {
                    if (!shop.isDeleted) {
                        val reason = when {
                            shop.item.type == Material.AIR -> "corrupted item data"
                            !shop.location.isWorldLoaded -> "unloaded world"
                            shop.owner == null -> "corrupted owner data"
                            !Util.canBeShop(shop.location.block) -> "missing or invalid shop block"
                            else -> null
                        }
                        if (reason != null) {
                            MsgUtil.sendDirectMessage(sender, "${ChatColor.YELLOW}Deleting shop $shop ($reason).")
                            plugin.logEvent(ShopRemoveLog(senderId, "/qs cleanghost command", shop.saveToInfoStorage()))
                            shop.delete()
                        }
                    }
                }
                plugin.server.asyncScheduler.runDelayed(plugin, { enqueueNext() }, 20, TimeUnit.MILLISECONDS)
            }
            enqueueNext()

        }
    }
}
