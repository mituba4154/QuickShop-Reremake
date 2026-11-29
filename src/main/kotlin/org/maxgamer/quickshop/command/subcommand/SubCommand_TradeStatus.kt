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
        val journal = (plugin.shopManager as SimpleShopManager).tradeCoordinator.journal
        val result = if (cmdArg.firstOrNull().equals("list", ignoreCase = true)) {
            val page = if (cmdArg.size == 1) 1 else cmdArg.getOrNull(1)?.toIntOrNull()
            if (cmdArg.size > 2 || page == null || page < 1) {
                sender.sendMessage("Usage: quickshop tradestatus list [page]")
                return
            }
            journal.listUnresolved(page)
        } else {
            val id = cmdArg.firstOrNull()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            val acknowledge = cmdArg.size == 2 && cmdArg[1].equals("acknowledge", ignoreCase = true)
            val recover = cmdArg.size == 3 && cmdArg[1].equals("recover-items", ignoreCase = true)
                && cmdArg[2].equals("confirm", ignoreCase = true)
            if (id == null || (cmdArg.size != 1 && !acknowledge && !recover)) {
                sender.sendMessage("Usage: quickshop tradestatus <trade UUID> [acknowledge | recover-items confirm], or quickshop tradestatus list [page]")
                return
            }
            when {
                acknowledge -> journal.acknowledge(id, sender.name)
                recover -> journal.recoverItems(id, sender.name)
                else -> journal.lookup(id).thenApply { record ->
                    record?.toString() ?: "No active or unresolved journal entry for $id."
                }
            }
        }
        result.whenComplete { message, failure ->
            if (!plugin.isEnabled) return@whenComplete
            Bukkit.getGlobalRegionScheduler().run(plugin) {
                sender.sendMessage(if (failure == null) message else "Trade journal access failed. See the server log.")
            }
        }
    }
}
