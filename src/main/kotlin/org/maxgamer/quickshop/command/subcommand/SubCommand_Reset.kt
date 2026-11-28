/*
 * This file is a part of project QuickShop, the name is SubCommand_Reset.kt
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

import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import java.io.File

class SubCommand_Reset(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            plugin.sendText(sender, "command.no-type-given")
            return
        }
        val dataFolder = plugin.dataFolder
        when (cmdArg[0]) {
            "lang" -> {
                listOf("cache", "itemi18n.yml", "enchi18n.yml", "potioni18n.yml").forEach { File(dataFolder, it).delete() }
                MsgUtil.loadGameLanguage(requireNotNull(plugin.config.getString("game-language", "default")))
                MsgUtil.loadItemi18n()
                MsgUtil.loadEnchi18n()
                MsgUtil.loadPotioni18n()
                plugin.sendText(sender, "complete")
            }

            "config" -> {
                File(dataFolder, "config.yml").delete()
                plugin.saveResource("config.yml", true)
                plugin.reloadConfiguration()
                plugin.reloadManager.reload()
                plugin.sendText(sender, "complete")
            }

            "messages" -> {
                File(dataFolder, "messages.json").delete()
                MsgUtil.loadI18nFile()
                plugin.sendText(sender, "complete")
            }

            else -> plugin.sendText(sender, "command.wrong-args")
        }
    }

    override fun onTabComplete(sender: CommandSender, commandLabel: String, cmdArg: Array<String>): List<String> = TAB_COMPLETE_LIST

    private companion object {
        val TAB_COMPLETE_LIST = listOf("lang", "config", "messages")
    }
}
