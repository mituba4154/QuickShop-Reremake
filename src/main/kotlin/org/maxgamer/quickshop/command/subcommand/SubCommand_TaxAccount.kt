/*
 * This file is a part of project QuickShop, the name is SubCommand_TaxAccount.kt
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

import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.command.withLookingShop
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import java.util.UUID

class SubCommand_TaxAccount(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        plugin.withLookingShop(sender) { shop ->
            if (!plugin.ensureCanManage(sender, shop, "quickshop.other.taxaccount")) {
                return
            }
            if (cmdArg.isEmpty()) {
                shop.taxAccount = null
                plugin.sendText(sender, "taxaccount-unset")
                return
            }
            val account = if (Util.isUUID(cmdArg[0])) {
                // Util.isUUID は形式判定が緩いので、変換失敗は不明なプレイヤーとして扱う
                runCatching { UUID.fromString(cmdArg[0]) }.getOrNull()
            } else {
                PlayerFinder.findUUIDByName(cmdArg[0], false, plugin.isIncludeOfflinePlayer)
            }
            if (account == null) {
                plugin.sendText(sender, "unknown-player")
                return
            }
            shop.taxAccount = account
            plugin.sendText(sender, "taxaccount-set", cmdArg[0])
        }
    }

    // 以前は null を返して Bukkit 既定のプレイヤー名補完に委ねていたため、同等の候補を明示的に返す
    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String>? =
        if (cmdArg.size <= 1) Util.getPlayerList() else emptyList()
}
