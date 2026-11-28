/*
 * This file is a part of project QuickShop, the name is SubCommand_Size.kt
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
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.command.withLookingShop
import org.maxgamer.quickshop.shop.SimplePriceLimiter
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util

class SubCommand_Size(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            plugin.sendText(sender, "command.bulk-size-not-set")
            return
        }
        val amount = cmdArg[0].toIntOrNull()
        if (amount == null) {
            plugin.sendText(sender, "not-a-integer", cmdArg[0])
            return
        }
        plugin.withLookingShop(sender) { shop ->
            if (!plugin.ensureCanManage(sender, shop, "quickshop.other.amount", "not-managed-shop")) {
                return
            }
            if (amount <= 0 || amount > Util.getItemMaxStackSize(shop.item.type)) {
                plugin.sendText(sender, "command.invalid-bulk-amount", amount.toString())
                return
            }
            val pendingItemStack = shop.item.clone()
            pendingItemStack.amount = amount
            val checkResult = SimplePriceLimiter(plugin).check(pendingItemStack, shop.price)
            if (checkResult.status != PriceLimiterStatus.PASS) {
                checkResult.sendErrorMsg(plugin, sender, cmdArg[0], MsgUtil.getTranslateText(shop.item))
                return
            }
            shop.item = pendingItemStack
            plugin.sendText(sender, "command.bulk-size-now", shop.item.amount.toString(), MsgUtil.getTranslateText(shop.item))
        }
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size == 1) listOf(plugin.text().of(sender, "tabcomplete.amount").forLocale()) else emptyList()
}
