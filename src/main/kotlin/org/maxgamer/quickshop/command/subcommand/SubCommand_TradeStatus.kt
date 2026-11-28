// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.command.subcommand

import org.bukkit.Bukkit
import org.bukkit.command.ConsoleCommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.shop.SimpleShopManager
import java.util.UUID

internal class SubCommand_TradeStatus(private val plugin: QuickShop) : CommandHandler<ConsoleCommandSender> {
    override fun onCommand(sender: ConsoleCommandSender, commandLabel: String, cmdArg: Array<String>) {
        val id = cmdArg.singleOrNull()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id == null) {
            sender.sendMessage("Usage: quickshop tradestatus <trade UUID>")
            return
        }
        val journal = (plugin.shopManager as SimpleShopManager).tradeCoordinator.journal
        journal.lookup(id).whenComplete { record, failure ->
            if (!plugin.isEnabled) return@whenComplete
            Bukkit.getGlobalRegionScheduler().run(plugin) {
                when {
                    failure != null -> sender.sendMessage("Trade journal lookup failed. See the server log.")
                    record == null -> sender.sendMessage("No active or unresolved journal entry for $id.")
                    else -> sender.sendMessage(record.toString())
                }
            }
        }
    }
}
