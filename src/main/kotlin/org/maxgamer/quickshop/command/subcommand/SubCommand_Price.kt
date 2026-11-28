/*
 * This file is a part of project QuickShop, the name is SubCommand_Price.kt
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

import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.command.findLookingShop
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.shop.ContainerShop
import org.maxgamer.quickshop.shop.SimplePriceLimiter
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.logging.Level

class SubCommand_Price(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            plugin.sendText(sender, "no-price-given")
            return
        }
        val price = try {
            cmdArg[0].toDouble()
        } catch (ex: NumberFormatException) {
            // No number input
            Util.debugLog(ex.message.toString())
            plugin.sendText(sender, "not-a-number", cmdArg[0])
            return
        }
        val fee = if (plugin.isPriceChangeRequiresFee) plugin.config.getDouble("shop.fee-for-price-change") else 0.0

        // 管理できないショップは飛ばして、視線の奥にある自分のショップを探す
        val shop = plugin.findLookingShop(sender) {
            it.moderator.isModerator(sender.uniqueId) || QuickShop.getPermissionManager().hasPermission(sender, "quickshop.other.price")
        }
        if (shop == null) {
            plugin.sendText(sender, "not-looking-at-shop")
            return
        }
        if (shop.price == price) {
            // Stop here if there isn't a price change
            plugin.sendText(sender, "no-price-change")
            return
        }
        val checkResult = SimplePriceLimiter(plugin).check(shop.item, price)
        if (checkResult.status != PriceLimiterStatus.PASS) {
            checkResult.sendErrorMsg(plugin, sender, cmdArg[0], MsgUtil.getTranslateText(shop.item))
            return
        }
        val world = requireNotNull(shop.location.world)
        val economy = requireNotNull(plugin.economy) { "Economy is not loaded" }
        if (fee > 0) {
            val transaction = EconomyTransaction.builder()
                .allowLoan(plugin.config.getBoolean("shop.allow-economy-loan", false))
                .core(economy)
                .from(sender.uniqueId)
                .amount(fee)
                .world(world)
                .currency(shop.currency)
                .build()
            if (!transaction.failSafeCommit()) {
                val formattedFee = economy.format(fee, world, shop.currency)
                if (transaction.steps == EconomyTransaction.TransactionSteps.CHECK) {
                    plugin.sendText(sender, "you-cant-afford-to-change-price", formattedFee)
                } else {
                    plugin.sendText(sender, "fee-charged-for-price-change", formattedFee)
                    plugin.logger.log(
                        Level.WARNING,
                        "QuickShop can't pay taxes to the configured tax account! Please set the tax account name in the config.yml to an existing player: ${transaction.lastError}"
                    )
                }
                return
            }
        }
        // Update the shop
        shop.price = price
        shop.update()
        plugin.sendText(sender, "price-is-now", economy.format(shop.price, world, shop.currency))
        // Chest shops can be double shops.
        if (shop !is ContainerShop || !shop.isDoubleShop) {
            return
        }
        // TODO: 24/11/2019 Send message about that issue.
        val nextTo = shop.attachedShop ?: return
        val inverted = if (shop.isSelling) shop.price < nextTo.price else shop.price > nextTo.price
        if (inverted) {
            plugin.sendText(sender, "buying-more-than-selling")
        }
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> =
        if (cmdArg.size == 1) listOf(plugin.text().of(sender, "tabcomplete.price").forLocale()) else emptyList()
}
