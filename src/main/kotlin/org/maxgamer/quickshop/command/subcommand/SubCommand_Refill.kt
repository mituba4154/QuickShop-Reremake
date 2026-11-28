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
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.Util

class SubCommand_Refill(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        val request = cmdArg.firstOrNull()
        if (request == null) {
            plugin.text().of(sender, "command.no-amount-given").send()
            return
        }

        val blocks = BlockIterator(sender, 10)
        while (blocks.hasNext()) {
            val shop = plugin.shopManager.getShop(blocks.next().location) ?: continue
            if (!Util.canManageShop(sender, shop, "quickshop.other.control")) {
                plugin.text().of(sender, "no-permission").send()
                return
            }

            val item = shop.item
            val capacity = if (shop.isUnlimited) 0 else
                (shop.remainingSpace.toLong() * item.amount).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            val amount = if (request == plugin.config.getString("shop.word-for-trade-all-items")) {
                capacity
            } else {
                request.toIntOrNull()?.takeIf { it > 0 }
            }
            if (amount == null) {
                plugin.text().of(sender, "thats-not-a-number").send()
                return
            }
            if (amount == 0 || amount > capacity) {
                plugin.text().of(sender, "not-enough-space", capacity.toString()).send()
                return
            }
            shop.add(item, amount)
            plugin.text().of(sender, "refill-success").send()
            return
        }
        plugin.text().of(sender, "not-looking-at-shop").send()
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size == 1) listOf(plugin.text().of(sender, "tabcomplete.amount").forLocale()) else emptyList()
}
