/*
 * This file is a part of project QuickShop, the name is SubCommand_SilentBuy.kt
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

package org.maxgamer.quickshop.command.subcommand.silent

import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util

// 取引種別の切り替えはモデレーターだけに許可する（他人のショップ用権限では操作させない）
class SubCommand_SilentBuy(plugin: QuickShop) : SubCommand_SilentBase(plugin) {
    override fun doSilentCommand(sender: Player, shop: Shop, cmdArg: Array<String>) {
        if (!shop.moderator.isModerator(sender.uniqueId)) {
            plugin.sendText(sender, "not-looking-at-shop")
            return
        }
        shop.shopType = ShopType.BUYING
        shop.update()
        MsgUtil.sendControlPanelInfo(sender, shop)
        plugin.sendText(sender, "command.now-buying", Util.getItemStackName(shop.item))
    }
}
