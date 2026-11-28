/*
 * This file is a part of project QuickShop, the name is SubCommand_SuperCreate.kt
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

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.command.LOOKING_DISTANCE
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.shop.SimpleInfo
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.AbstractMap

class SubCommand_SuperCreate(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        val item = sender.inventory.itemInMainHand
        if (item.type == Material.AIR) {
            plugin.sendText(sender, "no-anythings-in-your-hand")
            return
        }
        val blocks = BlockIterator(sender, LOOKING_DISTANCE)
        while (blocks.hasNext()) {
            val block = blocks.next()
            if (!Util.canBeShop(block)) {
                continue
            }
            // Send creation menu.
            val info = SimpleInfo(block.location, ShopAction.CREATE, sender.inventory.itemInMainHand, block.getRelative(sender.facing.oppositeFace), true)
            plugin.shopManager.actions[sender.uniqueId] = info
            if (plugin.config.getBoolean("shop.create-needs-select-type")) {
                info.action = ShopAction.CREATE_TYPE_INPUT
                plugin.quickChat.sendExecutableChat(
                    sender,
                    plugin.text().of(sender, "select-shop-type-or-cancel").forLocale(),
                    AbstractMap.SimpleEntry(plugin.text().of(sender, "select-shop-type-or-cancel-selling-button").forLocale(), "/qs amount SELL"),
                    AbstractMap.SimpleEntry(plugin.text().of(sender, "select-shop-type-or-cancel-buying-button").forLocale(), "/qs amount BUY"),
                    AbstractMap.SimpleEntry(plugin.text().of(sender, "select-shop-type-or-cancel-cancel-button").forLocale(), "/qs amount CANCEL"),
                )
            } else {
                val stacks = plugin.isAllowStack && QuickShop.getPermissionManager().hasPermission(sender, "quickshop.create.stacks")
                plugin.sendText(sender, "how-much-to-trade-for", MsgUtil.getTranslateText(info.item), (if (stacks) item.amount else 1).toString())
            }
            return
        }
        plugin.sendText(sender, "not-looking-at-shop")
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size == 1) listOf(plugin.text().of(sender, "tabcomplete.amount").forLocale()) else emptyList()
}
