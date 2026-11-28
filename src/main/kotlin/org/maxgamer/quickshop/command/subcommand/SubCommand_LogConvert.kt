/*
 * This file is a part of project QuickShop, the name is SubCommand_LogConvert.kt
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
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.logging.container.EconomyTransactionLog
import org.maxgamer.quickshop.util.logging.container.PlayerEconomyPreCheckLog
import org.maxgamer.quickshop.util.logging.container.PluginGlobalAlertLog
import org.maxgamer.quickshop.util.logging.container.ReadableLog
import org.maxgamer.quickshop.util.logging.container.ShopCreationLog
import org.maxgamer.quickshop.util.logging.container.ShopModeratorChangedLog
import org.maxgamer.quickshop.util.logging.container.ShopPriceChangedLog
import org.maxgamer.quickshop.util.logging.container.ShopPurchaseLog
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.logging.container.ShopStackingStatusChangeLog
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

class SubCommand_LogConvert(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    private fun convertLog(path: Path): Boolean {
        try {
            val gson = JsonUtil.standard()
            val outList = Files.readAllLines(path.resolve("qs.log")).map { logLine ->
                val split = logLine.split("] ", limit = 2)
                if (split.size != 2 || !split[1].startsWith("{")) {
                    return@map logLine
                }
                val json = split[1]
                val keys = JsonUtil.readObject(json).keySet().toList()
                // 2 番目（無ければ 1 番目）のキーでログの種類を判別する
                val type = if (keys.size >= 2) SECOND_KEY_TYPES[keys[1].lowercase(Locale.ROOT)] else
                    keys.firstOrNull()?.let { FIRST_KEY_TYPES[it.lowercase(Locale.ROOT)] }
                val readable = type?.let { (gson.fromJson(json, it) as ReadableLog).toReadableLog() } ?: "Unknown log: $json"
                "${split[0]}] $readable"
            }
            Files.write(path.resolve("readable_qs.log"), outList)
            return true
        } catch (failure: IOException) {
            failure.printStackTrace()
            return false
        }
    }

    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (convertLog(plugin.dataFolder.toPath())) {
            sender.sendMessage("Success! please check readable_qs.log in QuickShop Folder")
        } else {
            sender.sendMessage("Failed! please check console for more details")
        }
    }

    private companion object {
        val SECOND_KEY_TYPES: Map<String, Class<out ReadableLog>> = mapOf(
            "from" to EconomyTransactionLog::class.java,
            "player" to PlayerEconomyPreCheckLog::class.java,
            "shop" to ShopCreationLog::class.java,
            "moderator" to ShopModeratorChangedLog::class.java,
            "oldprice" to ShopPriceChangedLog::class.java,
            "type" to ShopPurchaseLog::class.java,
            "reason" to ShopRemoveLog::class.java,
        )
        val FIRST_KEY_TYPES: Map<String, Class<out ReadableLog>> = mapOf(
            "rawdatabaseinfo" to ShopStackingStatusChangeLog::class.java,
            "content" to PluginGlobalAlertLog::class.java,
        )
    }
}
