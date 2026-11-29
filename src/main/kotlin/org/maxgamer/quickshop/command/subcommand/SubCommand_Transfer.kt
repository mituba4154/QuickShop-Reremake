/*
 * This file is a part of project QuickShop, the name is SubCommand_Transfer.kt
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

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.command.dispatchShopsInBatches
import org.maxgamer.quickshop.command.runOnShopThread
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import java.util.UUID

class SubCommand_Transfer(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        when (cmdArg.size) {
            1 -> {
                val targetPlayer = findProfile(sender, cmdArg[0]) ?: return
                val targetPlayerUUID = targetPlayer.uuid
                val shopList = plugin.shopManager.getPlayerAllShops(sender.uniqueId)
                    .filter { !it.isBuying && targetPlayerUUID != it.owner }
                if (!transfer(sender, targetPlayerUUID, shopList)) {
                    return
                }
                plugin.sendText(sender, "command.transfer-success", shopList.size.toString(), targetPlayer.name ?: "null")
            }

            2 -> {
                if (!QuickShop.getPermissionManager().hasPermission(sender, "quickshop.transfer.other")) {
                    plugin.sendText(sender, "no-permission")
                    return
                }
                val fromPlayer = findProfile(sender, cmdArg[0]) ?: return
                val targetPlayer = findProfile(sender, cmdArg[1]) ?: return
                val targetPlayerUUID = targetPlayer.uuid
                val shopList = plugin.shopManager.getPlayerAllShops(fromPlayer.uuid).filter { targetPlayerUUID != it.owner }
                if (!transfer(sender, targetPlayerUUID, shopList)) {
                    return
                }
                plugin.sendText(
                    sender, "command.transfer-success-other",
                    shopList.size.toString(), fromPlayer.name ?: "null", targetPlayer.name ?: "null",
                )
            }

            else -> plugin.sendText(sender, "command.wrong-args")
        }
    }

    private fun findProfile(sender: Player, name: String): PlayerFinder.PlayerProfile? {
        val profile = PlayerFinder.findPlayerProfileByName(name, false, plugin.isIncludeOfflinePlayer)
        if (profile == null) {
            plugin.sendText(sender, "unknown-player")
        }
        return profile
    }

    /**
     * ショップ上限を確認してから所有者を移す。上限で止めた場合は false。
     */
    private fun transfer(sender: Player, targetPlayerUUID: UUID, shopList: List<Shop>): Boolean {
        if (plugin.isLimit) {
            val player = plugin.server.getPlayer(targetPlayerUUID)
            if (player == null) {
                plugin.sendText(sender, "unknown-player")
                return false
            }
            if (!checkAndSendLimitMessage(player, sender, shopList)) {
                return false
            }
        }
        // 看板の更新を伴うため、各ショップを所有するスレッドで所有者を変える
        plugin.dispatchShopsInBatches(shopList, { shop ->
            plugin.runOnShopThread(shop) { if (!shop.isDeleted) shop.owner = targetPlayerUUID }
        })
        return true
    }

    private fun checkAndSendLimitMessage(checkingPlayer: Player, commandSender: CommandSender, incoming: List<Shop>): Boolean {
        if (!plugin.isLimit) {
            return true
        }
        val countUnlimited = plugin.config.getBoolean("limits.old-algorithm")
        val ownedShops = plugin.shopManager.getPlayerAllShops(checkingPlayer.uniqueId)
        val owned = if (countUnlimited) ownedShops.size else ownedShops.count { !it.isUnlimited }
        val max = plugin.getShopLimit(checkingPlayer)
        val incomingCount = if (countUnlimited) incoming.size else incoming.count { !it.isUnlimited }
        if (incomingCount > 0 && owned.toLong() + incomingCount > max) {
            plugin.sendText(commandSender, "reached-maximum-other-can-hold", (owned.toLong() + incomingCount).toString(), max.toString())
            return false
        }
        return true
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String>? =
        if (cmdArg.size <= 2) Util.getPlayerList() else emptyList()
}
