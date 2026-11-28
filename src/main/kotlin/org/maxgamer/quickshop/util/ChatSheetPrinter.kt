/*
 * This file is a part of project QuickShop, the name is ChatSheetPrinter.kt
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

package org.maxgamer.quickshop.util

import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop

/**
 * A utils for print sheet on chat.
 */
class ChatSheetPrinter(val p: CommandSender) {
    private fun localized(key: String): String = QuickShop.getInstance().text().of(p, key).forLocale()

    fun printCenterLine(text: String) {
        if (text.isNotEmpty()) {
            MsgUtil.sendDirectMessage(p, ChatColor.DARK_PURPLE.toString() + localized("tableformat.left_half_line") + text + localized("tableformat.right_half_line"))
        }
    }

    fun printExecutableCmdLine(text: String, hoverText: String, executeCmd: String) {
        QuickShop.getInstance().quickChat.sendExecutableChat(p, text, hoverText, executeCmd)
    }

    fun printFooter() {
        MsgUtil.sendDirectMessage(p, ChatColor.DARK_PURPLE.toString() + localized("tableformat.full_line"))
    }

    fun printHeader() {
        MsgUtil.sendDirectMessage(p, ChatColor.DARK_PURPLE.toString() + localized("tableformat.full_line"))
    }

    fun printLine(text: String) {
        for (line in text.split("\n")) {
            if (line.isNotEmpty()) {
                MsgUtil.sendDirectMessage(p, ChatColor.DARK_PURPLE.toString() + localized("tableformat.left_begin") + line)
            }
        }
    }

    fun printSuggestedCmdLine(text: String, hoverText: String, suggestCmd: String) {
        QuickShop.getInstance().quickChat.sendSuggestedChat(p, text, hoverText, suggestCmd)
    }
}
