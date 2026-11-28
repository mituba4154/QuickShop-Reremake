/*
 * This file is a part of project QuickShop, the name is SubCommand_Refill.kt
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
import org.maxgamer.quickshop.command.OTHER_CONTROL_PERMISSION
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.command.withLookingShop

class SubCommand_Refill(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        val request = cmdArg.firstOrNull()
        if (request == null) {
            plugin.sendText(sender, "command.no-amount-given")
            return
        }
        plugin.withLookingShop(sender) { shop ->
            if (!plugin.ensureCanManage(sender, shop, OTHER_CONTROL_PERMISSION)) {
                return
            }
            val item = shop.item
            // 溢れた分が地面へ落ちて増殖しないよう、空き容量を上限にする
            val capacity = if (shop.isUnlimited) 0 else
                (shop.remainingSpace.toLong() * item.amount).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            val amount = if (request == plugin.config.getString("shop.word-for-trade-all-items")) {
                capacity
            } else {
                request.toIntOrNull()?.takeIf { it > 0 }
            }
            if (amount == null) {
                plugin.sendText(sender, "thats-not-a-number")
                return
            }
            if (amount == 0 || amount > capacity) {
                plugin.sendText(sender, "not-enough-space", capacity.toString())
                return
            }
            shop.add(item, amount)
            plugin.sendText(sender, "refill-success")
        }
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size == 1) listOf(plugin.text().of(sender, "tabcomplete.amount").forLocale()) else emptyList()
}
