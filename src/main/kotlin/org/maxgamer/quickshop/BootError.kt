/*
 * This file is a part of project QuickShop, the name is BootError.kt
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

package org.maxgamer.quickshop

import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import java.util.logging.Logger

/**
 * BootError class contains print errors on /qs command when plugin failed launched.
 *
 * @author Ghost_chu
 */
class BootError(logger: Logger, vararg errors: String) {
    private val errorLines: Array<out String> = errors

    init {
        errors.forEach(logger::severe)
    }

    /** エラー一覧の複製 */
    val errors: Array<String>
        get() = arrayOf(*errorLines)

    /**
     * Print the errors.
     *
     * @param sender The sender you want output the errors.
     */
    fun printErrors(sender: CommandSender) { // CraftBukkit に無いメソッドは使わない
        sender.sendMessage(ChatColor.RED.toString() + "#####################################################")
        sender.sendMessage(ChatColor.RED.toString() + " QuickShop is disabled, Please fix any errors and restart")
        for (issue in errorLines) {
            sender.sendMessage(ChatColor.WHITE.toString() + "- " + ChatColor.YELLOW + issue)
        }
        sender.sendMessage(ChatColor.RED.toString() + "#####################################################")
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is BootError && errorLines.contentEquals(other.errorLines))

    override fun hashCode(): Int = errorLines.contentHashCode()

    override fun toString(): String = "BootError(errors=${errorLines.contentToString()})"
}
