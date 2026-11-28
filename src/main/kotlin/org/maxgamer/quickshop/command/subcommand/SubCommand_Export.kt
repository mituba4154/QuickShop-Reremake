/*
 * This file is a part of project QuickShop, the name is SubCommand_Export.kt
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
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util

class SubCommand_Export : CommandHandler<ConsoleCommandSender> {
    @Synchronized
    override fun onCommand(sender: ConsoleCommandSender, commandLabel: String, cmdArg: Array<String>) {
        // 書き出し先は固定名で、利用者の入力をファイル名に使わない
        Util.makeExportBackup(null)
        MsgUtil.sendDirectMessage(sender, "Shop export scheduled. Check the server log for the result.")
    }
}
