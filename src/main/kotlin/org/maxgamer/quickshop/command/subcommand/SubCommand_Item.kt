/*
 * This file is a part of project QuickShop, the name is SubCommand_Item.kt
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
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.command.withLookingShop
import org.maxgamer.quickshop.shop.SimplePriceLimiter
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util

class SubCommand_Item(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        plugin.withLookingShop(sender) { shop ->
            if (!plugin.ensureCanManage(sender, shop, "quickshop.other.item", "not-managed-shop")) {
                return
            }
            val itemStack = sender.inventory.itemInMainHand.clone()
            if (itemStack.type == Material.AIR) {
                plugin.sendText(sender, "command.no-trade-item")
                return
            }
            val permissionManager = QuickShop.getPermissionManager()
            if (Util.isBlacklisted(itemStack) && !permissionManager.hasPermission(sender, "quickshop.bypass.${itemStack.type.name}")) {
                plugin.sendText(sender, "blacklisted-item")
                return
            }
            if (!plugin.isAllowStack || !permissionManager.hasPermission(sender, "quickshop.create.stacks")) {
                itemStack.amount = 1
            }
            val checkResult = SimplePriceLimiter(plugin).check(itemStack, shop.price)
            if (checkResult.status != PriceLimiterStatus.PASS) {
                checkResult.sendErrorMsg(plugin, sender, "", MsgUtil.getTranslateText(shop.item))
                return
            }
            shop.item = itemStack
            plugin.sendText(sender, "command.trade-item-now", shop.item.amount.toString(), Util.getItemStackName(shop.item))
        }
    }
}
