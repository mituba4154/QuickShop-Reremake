/*
 * This file is a part of project QuickShop, the name is SubCommand_Paste.kt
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
import org.maxgamer.quickshop.util.paste.Paste
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.logging.Level

class SubCommand_Paste(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        // サーバー全体の状態（ワールド・プラグイン・オンラインプレイヤー）はグローバルリージョンで収集し、
        // DB 全件の集計とファイル書き込みは非同期で行う
        plugin.server.globalRegionScheduler.execute(plugin) {
            val paste = Paste(plugin)
            val state = try {
                paste.captureServerState()
            } catch (failure: Exception) {
                plugin.logger.log(Level.WARNING, "Failed to generate the diagnostic report", failure)
                sender.sendMessage("Failed to save the diagnostic report. See the server log.")
                return@execute
            }
            plugin.server.asyncScheduler.runNow(plugin) {
                try {
                    val report = paste.genNewPaste(state, paste.countShopsInDatabase())
                    val directory = Files.createDirectories(plugin.dataFolder.toPath().resolve("paste"))
                    val file = directory.resolve("paste-${UUID.randomUUID()}.txt")
                    Files.writeString(file, report, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                    sender.sendMessage("The diagnostic report was saved to ${file.toAbsolutePath()}")
                } catch (failure: Exception) {
                    plugin.logger.log(Level.WARNING, "Failed to save the diagnostic report", failure)
                    sender.sendMessage("Failed to save the diagnostic report. See the server log.")
                }
            }
        }
    }
}
