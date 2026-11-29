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
            // list [page] [状態・区分による絞り込み]
            val page = cmdArg.getOrNull(1)?.toIntOrNull()
            val filter = when {
                cmdArg.size == 1 -> null
                page == null && cmdArg.size == 2 -> cmdArg[1]
                cmdArg.size == 3 -> cmdArg[2]
                else -> null
            }
            if (cmdArg.size > 3 || (cmdArg.size == 3 && page == null) || (page != null && page < 1)) {
                sender.sendMessage(USAGE)
                return
            }
            journal.listUnresolved(page ?: 1, filter)
        } else {
            val id = cmdArg.firstOrNull()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            val action = cmdArg.getOrNull(1)?.lowercase()
            if (id == null) {
                sender.sendMessage(USAGE)
                return
            }
            when {
                cmdArg.size == 1 -> journal.lookup(id).thenApply { record ->
                    record?.toString() ?: "No active or unresolved journal entry for $id."
                }
                action == "acknowledge" && cmdArg.size == 2 -> journal.acknowledge(id, sender.name)
                action == "recover-items" && cmdArg.size == 3 && cmdArg[2].equals("confirm", true) ->
                    journal.recoverItems(id, sender.name)
                action == "refund" && !sender.hasPermission(REFUND_PERMISSION) -> {
                    sender.sendMessage("Refunds require the $REFUND_PERMISSION permission.")
                    return
                }
                action == "refund" && cmdArg.size == 2 -> journal.refundPreview(id, sender.name)
                action == "refund" && cmdArg.size == 4 && cmdArg[2].equals("confirm", true) ->
                    journal.refundConfirm(id, cmdArg[3], sender.name)
                action == "settlement" && cmdArg.size == 4 && cmdArg[3].equals("confirm", true) &&
                    cmdArg[2].lowercase() in setOf("succeeded", "failed") ->
                    journal.confirmSettlement(id, cmdArg[2].equals("succeeded", true), sender.name)
                else -> {
                    sender.sendMessage(USAGE)
                    return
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

    private companion object {
        const val REFUND_PERMISSION = "quickshop.recovery.refund"
        const val USAGE = "Usage: quickshop tradestatus list [page] [state], quickshop tradestatus <trade UUID> " +
            "[acknowledge | recover-items confirm | refund | refund confirm <token> | settlement <succeeded|failed> confirm]"
    }
}
