/*
 * This file is a part of project QuickShop, the name is SubCommand_Reload.kt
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

import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import java.util.concurrent.CancellationException
import java.util.logging.Level

class SubCommand_Reload(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        plugin.sendText(sender, "command.reloading")
        plugin.reloadConfigurationAsync().whenComplete { _, failure ->
            if (failure == null || failure is CancellationException || !plugin.isEnabled) return@whenComplete
            plugin.logger.log(Level.WARNING, "Could not reload QuickShop's configuration", failure)
            val message = "QuickShop could not reload. See the console."
            if (sender is Player && !Bukkit.isOwnedByCurrentRegion(sender)) {
                sender.scheduler.run(plugin, { MsgUtil.sendDirectMessage(sender, message) }, null)
            } else {
                MsgUtil.sendDirectMessage(sender, message)
            }
        }
    }
}
