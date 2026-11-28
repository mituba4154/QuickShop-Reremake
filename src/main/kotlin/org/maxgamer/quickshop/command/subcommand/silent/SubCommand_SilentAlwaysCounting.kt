/*
 * This file is a part of project QuickShop, the name is SubCommand_SilentAlwaysCounting.kt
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
import org.maxgamer.quickshop.command.OTHER_CONTROL_PERMISSION
import org.maxgamer.quickshop.command.toggleAlwaysCounting

class SubCommand_SilentAlwaysCounting(plugin: QuickShop) : SubCommand_SilentBase(plugin) {
    override val otherPermission: String = OTHER_CONTROL_PERMISSION

    override fun doSilentCommand(sender: Player, shop: Shop, cmdArg: Array<String>) {
        plugin.toggleAlwaysCounting(sender, shop, showPanel = true)
    }
}
