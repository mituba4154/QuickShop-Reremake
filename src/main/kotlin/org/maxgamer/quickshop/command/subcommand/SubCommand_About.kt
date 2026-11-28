/*
 * This file is a part of project QuickShop, the name is SubCommand_About.kt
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

import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.Locale

class SubCommand_About(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        MsgUtil.sendDirectMessage(sender, "${ChatColor.AQUA}QuickShop ${ChatColor.YELLOW}${QuickShop.getFork()}")
        MsgUtil.sendDirectMessage(sender, "${ChatColor.AQUA}Version ${ChatColor.YELLOW}>> ${ChatColor.GREEN}${QuickShop.getVersion()}")
        val branch = QuickShop.getInstance().buildInfo.gitBranch.uppercase(Locale.ROOT)
        val releaseKey = when {
            "LTS" in branch -> "updatenotify.label.lts"
            "RELEASE" in branch -> "updatenotify.label.stable"
            else -> "updatenotify.label.unstable"
        }
        MsgUtil.sendDirectMessage(
            sender,
            "${ChatColor.AQUA}Release ${ChatColor.YELLOW}>> ${ChatColor.GREEN}${plugin.text().of(sender, releaseKey).forLocale()}"
        )
        MsgUtil.sendDirectMessage(
            sender,
            "${ChatColor.AQUA}Developers ${ChatColor.YELLOW}>> ${ChatColor.GREEN}${Util.list2String(plugin.description.authors)}"
        )
        MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}Powered by PotatoCraft Studio")
        MsgUtil.sendDirectMessage(sender, "${ChatColor.RED}Made with ❤")
    }
}
