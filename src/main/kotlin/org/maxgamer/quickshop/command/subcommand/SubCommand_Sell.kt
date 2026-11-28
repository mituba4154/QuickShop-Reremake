/*
 * This file is a part of project QuickShop, the name is SubCommand_Sell.kt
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
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.command.OTHER_CONTROL_PERMISSION
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.command.withLookingShop
import org.maxgamer.quickshop.util.MsgUtil

class SubCommand_Sell(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        plugin.withLookingShop(sender) { shop ->
            if (plugin.ensureCanManage(sender, shop, OTHER_CONTROL_PERMISSION, "not-managed-shop")) {
                shop.shopType = ShopType.SELLING
                shop.update()
                plugin.sendText(sender, "command.now-selling", MsgUtil.getTranslateText(shop.item))
            }
        }
    }
}
