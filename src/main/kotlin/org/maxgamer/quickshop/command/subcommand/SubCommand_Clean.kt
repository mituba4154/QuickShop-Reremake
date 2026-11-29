/*
 * This file is a part of project QuickShop, the name is SubCommand_Clean.kt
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
import org.maxgamer.quickshop.command.dispatchShopsInBatches
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.shop.ContainerShop
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level

class SubCommand_Clean(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        plugin.sendText(sender, "command.cleaning")
        // 在庫の確認はコンテナへ触れるため、各ショップを所有するリージョンで行い、全件終わってから結果を通知する
        val shops = plugin.shopManager.allShops.filter { it.location.isWorldLoaded }
        val remaining = AtomicInteger(shops.size + 1)
        val cleaned = AtomicInteger()
        fun finished() {
            if (remaining.decrementAndGet() == 0) {
                MsgUtil.clean()
                plugin.sendText(sender, "command.cleaned", cleaned.get().toString())
            }
        }
        plugin.dispatchShopsInBatches(shops, { shop ->
            val location = shop.location
            try {
                plugin.server.regionScheduler.execute(plugin, location) {
                    try {
                        if (!shop.isDeleted && shouldClean(shop)) {
                            remove(sender, shop)
                            cleaned.incrementAndGet()
                        }
                    } catch (failure: RuntimeException) {
                        // Folia の所有権違反も IllegalStateException になるので、例外だけを理由に削除しない
                        plugin.logger.log(Level.WARNING, "Failed to clean the shop $shop", failure)
                    } finally {
                        finished()
                    }
                }
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "Failed to schedule the clean check for $shop", failure)
                finished()
            }
        }, ::finished)
    }

    // 販売中で在庫が無く、ダブルチェストではないコンテナショップは安全に削除できる
    private fun shouldClean(shop: Shop): Boolean =
        Util.isLoaded(shop.location) && shop.isSelling && shop.remainingStock == 0 &&
                shop is ContainerShop && !shop.isDoubleShop

    private fun remove(sender: CommandSender, shop: Shop) {
        plugin.logEvent(ShopRemoveLog(Util.getSenderUniqueId(sender), "/qs clean", shop.saveToInfoStorage()))
        shop.delete()
    }
}
