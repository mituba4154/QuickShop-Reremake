/*
 * This file is a part of project QuickShop, the name is SubCommand_Convert.kt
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
import org.bukkit.command.ConsoleCommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.database.AbstractDatabaseCore
import org.maxgamer.quickshop.database.DatabaseManager
import org.maxgamer.quickshop.database.MySQLCore
import org.maxgamer.quickshop.database.SQLiteCore
import org.maxgamer.quickshop.database.SimpleDatabaseHelper
import java.io.File
import java.util.function.Consumer
import java.util.logging.Level

class SubCommand_Convert(private val plugin: QuickShop) : CommandHandler<ConsoleCommandSender> {
    @Volatile
    private var running = false

    /**
     * Accept the onCommand, it will call when have Command Event cmdArg not contains
     * CommandContainer's prefix. E.g: Register the CommandContainer with Prefix: unlimited
     * Permission: quickshop.unlimited
     *
     * When player type /qs unlimited 123 cmdArg's content is 123
     *
     * @param sender       Sender
     * @param commandLabel The command prefix /qs is qs
     * @param cmdArg       Args
     */
    override fun onCommand(sender: ConsoleCommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            sender.sendMessage("${ChatColor.RED}Please select what you want convert to: mysql or sqlite")
            return
        }
        if (running) {
            sender.sendMessage("${ChatColor.RED}Conversion is already running! Please wait until it has finished!")
            return
        }
        when {
            "mysql".equals(cmdArg[0], ignoreCase = true) -> {
                if (plugin.databaseManager.database is MySQLCore) {
                    sender.sendMessage("${ChatColor.RED}Your database is already in MySQL!")
                    return
                }
                val dbCfg = plugin.config.getConfigurationSection("database")!!
                val user = dbCfg.getString("user")
                val pass = dbCfg.getString("password")
                val host = dbCfg.getString("host")
                val port = dbCfg.getString("port")
                val databaseStr = dbCfg.getString("database")
                val useSSL = dbCfg.getBoolean("usessl")
                val prefix = dbCfg.getString("prefix").takeUnless { it == null || it == "none" } ?: ""
                val optionsMap = HashMap<String, String>()
                for (options in dbCfg.getStringList("mysql-connect-options")) {
                    val strings = options.split("=", limit = 2)
                    if (strings.size == 2) {
                        optionsMap[strings[0]] = strings[1]
                    }
                }
                convert(sender, "mysql") {
                    MySQLCore(
                        plugin,
                        requireNotNull(host) { "MySQL host can't be null" },
                        requireNotNull(user) { "MySQL username can't be null" },
                        requireNotNull(pass) { "MySQL password can't be null" },
                        requireNotNull(databaseStr) { "MySQL database name can't be null" },
                        requireNotNull(port) { "MySQL port can't be null" },
                        prefix,
                        useSSL,
                        optionsMap,
                    )
                }
            }

            "sqlite".equals(cmdArg[0], ignoreCase = true) -> {
                if (plugin.databaseManager.database is SQLiteCore) {
                    sender.sendMessage("${ChatColor.GREEN}Your database is already in SQLite!")
                    return
                }
                convert(sender, "sqlite") { SQLiteCore(plugin, File(plugin.dataFolder, "shops.db")) }
            }

            else -> sender.sendMessage("${ChatColor.RED}Invalid type! Please choose mysql or sqlite")
        }
    }

    private fun convert(sender: ConsoleCommandSender, target: String, createCore: () -> AbstractDatabaseCore) {
        running = true
        plugin.server.asyncScheduler.runNow(plugin) {
            try {
                val databaseManager = DatabaseManager(QuickShop.getInstance(), createCore())
                try {
                    sender.sendMessage("${ChatColor.GREEN}Converting...")
                    transferShops(SimpleDatabaseHelper(plugin, databaseManager), sender)
                } finally {
                    databaseManager.unInit()
                }
                sender.sendMessage("${ChatColor.GREEN}All done, please change your config.yml settings to $target to apply the changes.")
            } catch (failure: Exception) {
                sender.sendMessage("${ChatColor.RED}Error in database conversion! Please check your console.")
                plugin.server.logger.log(Level.SEVERE, "Error in database conversion", failure)
            } finally {
                running = false
            }
        }
    }

    private fun transferShops(helper: SimpleDatabaseHelper, sender: CommandSender) {
        plugin.shopManager.allShops.forEach { shop ->
            helper.createShop(shop, null, Consumer { sender.sendMessage("Failed to convert shop $shop") })
        }
    }

    /**
     * Accept the onTabComplete, it will call when have Tab Event cmdArg not contains
     * CommandContainer's prefix.
     *
     * @return The result for tab-complete lists
     */
    override fun onTabComplete(sender: ConsoleCommandSender, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size < 2) mutableListOf("sqlite", "mysql") else emptyList()
}
