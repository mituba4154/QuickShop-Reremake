/*
 * This file is a part of project QuickShop, the name is SubCommand_Currency.kt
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

class SubCommand_Currency(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        plugin.withLookingShop(sender) { shop ->
            if (!plugin.ensureCanManage(sender, shop, "quickshop.other.currency", "not-managed-shop")) {
                return
            }
            if (cmdArg.isEmpty()) {
                shop.currency = null
                plugin.sendText(sender, "currency-unset")
                return
            }
            val economy = requireNotNull(plugin.economy) { "Economy is not loaded" }
            if (!economy.supportCurrency()) {
                plugin.sendText(sender, "currency-not-support")
                return
            }
            if (!economy.hasCurrency(requireNotNull(shop.location.world), cmdArg[0])) {
                plugin.sendText(sender, "currency-not-exists")
                return
            }
            shop.currency = cmdArg[0]
            plugin.sendText(sender, "currency-set", cmdArg[0])
        }
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> = emptyList()
}
