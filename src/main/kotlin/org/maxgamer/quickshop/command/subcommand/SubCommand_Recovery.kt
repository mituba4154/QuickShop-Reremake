/*
 * This file is a part of project QuickShop, the name is SubCommand_Recovery.kt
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

import org.bukkit.command.ConsoleCommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.io.File
import java.util.logging.Level

class SubCommand_Recovery(private val plugin: QuickShop) : CommandHandler<ConsoleCommandSender> {
    override fun onCommand(sender: ConsoleCommandSender, commandLabel: String, cmdArg: Array<String>) {
        val file = File(plugin.dataFolder, "recovery.txt")
        if (!file.exists()) {
            MsgUtil.sendDirectMessage(sender, "recovery.txt doesn't exist! Do not execute this command unless you know what are you doing.")
            return
        }
        plugin.server.asyncScheduler.runNow(plugin) {
            try {
                Util.backupDatabase()
                plugin.shopLoader.recoverFromFile(Util.readToString(file))
            } catch (failure: Exception) {
                plugin.logger.log(Level.WARNING, "Failed to recover the data because of the following error:", failure)
            }
        }
    }
}
