/*
 * This file is a part of project QuickShop, the name is SubCommand_SilentBase.kt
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

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.command.ensureCanManage
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.Util
import java.util.UUID

/**
 * 操作パネルのボタンから呼ばれる、ショップのランタイム UUID を引数に取るコマンドの基底クラス。
 */
abstract class SubCommand_SilentBase(protected val plugin: QuickShop) : CommandHandler<Player> {
    /**
     * モデレーター以外が操作するときに必要な権限。null なら共通の権限確認を行わない。
     */
    protected open val otherPermission: String? = null

    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.size != 1) {
            Util.debugLog("Exception on command! Canceling!")
            return
        }
        //Not valid, return for doing nothing
        val uuid = try {
            UUID.fromString(cmdArg[0])
        } catch (invalid: IllegalArgumentException) {
            return
        }
        // ショップの有効性確認はブロックを読むので、所有スレッド（Folia ではプレイヤーと同じリージョン）のショップに限る
        val shop = plugin.shopManager.getShopFromRuntimeRandomUniqueId(uuid, true)
            ?.takeIf { it.location.isWorldLoaded && Bukkit.isOwnedByCurrentRegion(it.location) && it.isValid }
        if (shop == null) {
            plugin.sendText(sender, "not-looking-at-shop")
            return
        }
        val permission = otherPermission
        if (permission != null && !plugin.ensureCanManage(sender, shop, permission)) {
            return
        }
        doSilentCommand(sender, shop, cmdArg)
    }

    protected abstract fun doSilentCommand(sender: Player, shop: Shop, cmdArg: Array<String>)

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String>? = emptyList()
}
