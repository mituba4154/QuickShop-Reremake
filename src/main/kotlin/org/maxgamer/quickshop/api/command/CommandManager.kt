/*
 * This file is a part of project QuickShop, the name is CommandManager.kt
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

package org.maxgamer.quickshop.api.command

import org.bukkit.command.Command
import org.bukkit.command.CommandSender

/**
 * The manager that managing all sub-commands that registered
 * Also performing permission checks in there.
 */
interface CommandManager {
    /**
     * This is a interface to allow addons to register the subcommand into quickshop command manager.
     * Registering a prefix that is already used by an addon replaces that command.
     *
     * @param container The command container to register
     * @throws IllegalStateException Will throw the error if the prefix conflicts with a registered built-in command.
     */
    fun registerCmd(container: CommandContainer)

    /**
     * This is a interface to allow addons to unregister the registered/butil-in subcommand from command manager.
     *
     * @param container The command container to unregister
     */
    fun unregisterCmd(container: CommandContainer)

    /**
     * Gets a list contains all registered commands
     *
     * @return All registered commands.
     */
    val registeredCommands: List<CommandContainer>

    fun onCommand(
        sender: CommandSender,
        command: Command,
        commandLabel: String,
        cmdArg: Array<String>,
    ): Boolean

    fun onTabComplete(
        sender: CommandSender,
        command: Command,
        commandLabel: String,
        cmdArg: Array<String>,
    ): List<String>?
}
