/*
 * This file is a part of project QuickShop, the name is SubCommand_Help.kt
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
import org.maxgamer.quickshop.api.command.CommandContainer
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.isCurrentlyDisabled
import org.maxgamer.quickshop.command.sendText

class SubCommand_Help(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        sendHelp(sender, commandLabel)
    }

    private fun sendHelp(sender: CommandSender, commandLabel: String) {
        plugin.sendText(sender, "command.description.title")
        val permissionManager = QuickShop.getPermissionManager()
        for (container in plugin.commandManager.registeredCommands) {
            if (container.isHidden || !canSee(sender, container)) {
                continue
            }
            val commandDesc = container.description
                ?: plugin.text().of(sender, "command.description.${container.prefix}").forLocale()
            if (container.isCurrentlyDisabled) {
                if (permissionManager.hasPermission(sender, "quickshop.showdisabled")) {
                    plugin.sendText(sender, "command.format", commandLabel, container.prefix, container.getDisableText(sender))
                }
            } else {
                plugin.sendText(sender, "command.format", commandLabel, container.prefix, commandDesc)
            }
        }
    }

    /**
     * いずれかの選択権限を持つか、必須権限をすべて持つ（必須権限の指定がある）コマンドだけを表示する。
     */
    private fun canSee(sender: CommandSender, container: CommandContainer): Boolean {
        val permissionManager = QuickShop.getPermissionManager()
        var passed = container.selectivePermissions.orEmpty()
            .any { !it.isNullOrEmpty() && permissionManager.hasPermission(sender, it) }
        val requirePermissions = container.permissions
        if (!requirePermissions.isNullOrEmpty()) {
            if (requirePermissions.any { !it.isNullOrEmpty() && !permissionManager.hasPermission(sender, it) }) {
                return false
            }
            passed = true
        }
        return passed
    }
}
