/*
 * This file is a part of project QuickShop, the name is SubCommand_Update.kt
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

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.api.command.CommandHandler

class SubCommand_Update : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        val releases = "https://github.com/mituba4154/QuickShop-Reremake/releases"
        sender.sendMessage(Component.text(releases).clickEvent(ClickEvent.openUrl(releases)))
    }
}
