/*
 * This file is a part of project QuickShop, the name is SubCommand_Debug.kt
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
import org.bukkit.entity.LivingEntity
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.command.findLookingShop
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.lang.management.ManagementFactory
import java.util.logging.Level

class SubCommand_Debug(private val plugin: QuickShop) : CommandHandler<CommandSender> {
    override fun onCommand(sender: CommandSender, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            switchDebug(sender)
            return
        }
        when (cmdArg[0]) {
            "debug", "dev", "devmode" -> switchDebug(sender)
            "handlerlist" -> {
                if (cmdArg.size < 2) {
                    MsgUtil.sendDirectMessage(sender, "You must enter an event class")
                    return
                }
                printHandlerList(sender, cmdArg[1])
            }

            "jvm" -> {
                val runtimeMxBean = ManagementFactory.getRuntimeMXBean()
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}Arguments: ${ChatColor.AQUA}${Util.list2String(runtimeMxBean.inputArguments)}")
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}Name: ${ChatColor.AQUA}${runtimeMxBean.name}")
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}VM Name: ${ChatColor.AQUA}${runtimeMxBean.vmName}")
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}Uptime: ${ChatColor.AQUA}${runtimeMxBean.uptime}")
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}JVM Ver: ${ChatColor.AQUA}${runtimeMxBean.vmVersion}")
                val sysData = runtimeMxBean.systemProperties.map { (key, value) -> "$key=$value" }
                MsgUtil.sendDirectMessage(sender, "${ChatColor.GOLD}Sys Pro: ${ChatColor.AQUA}${Util.list2String(sysData)}")
            }

            "signs" -> {
                if (sender !is LivingEntity) {
                    plugin.sendText(sender, "command-type-mismatch", "Player")
                    return
                }
                val shop = plugin.findLookingShop(sender)
                if (shop == null) {
                    plugin.sendText(sender, "not-looking-at-shop")
                    return
                }
                shop.signs.forEach { MsgUtil.sendDirectMessage(sender, "${ChatColor.GREEN}Sign located at: ${it.location}") }
            }

            else -> MsgUtil.sendDirectMessage(sender, "Error! No correct arguments were entered!.")
        }
    }

    override fun onTabComplete(sender: CommandSender, commandLabel: String, cmdArg: Array<String>): List<String> = TAB_COMPLETE_LIST

    fun switchDebug(sender: CommandSender) {
        val debug = plugin.config.getBoolean("dev-mode")
        plugin.reloadConfiguration()
        plugin.config.set("dev-mode", !debug)
        plugin.saveConfiguration()
        plugin.reloadManager.reload()
        plugin.sendText(sender, if (debug) "command.now-nolonger-debuging" else "command.now-debuging")
    }

    fun printHandlerList(sender: CommandSender, event: String) {
        val eventClass = findEventClass(event)
        if (eventClass == null) {
            MsgUtil.sendDirectMessage(sender, "ERR The class is not a known event class: $event")
            return
        }
        try {
            val list = eventClass.getMethod("getHandlerList").invoke(null) as HandlerList
            for (listener in list.registeredListeners) {
                MsgUtil.sendDirectMessage(
                    sender,
                    "${ChatColor.AQUA}${listener.plugin.name}${ChatColor.YELLOW} # ${ChatColor.GREEN}${listener.listener.javaClass.canonicalName}"
                )
            }
        } catch (failure: Exception) {
            MsgUtil.sendDirectMessage(sender, "ERR Failed to get the HandlerList, check the console for details.")
            plugin.logger.log(Level.WARNING, "An error has occurred while getting the HandlerList", failure)
        }
    }

    /**
     * 既知のイベントパッケージにある Event のサブクラスだけを、静的初期化を走らせずに解決する。
     */
    private fun findEventClass(name: String): Class<*>? {
        if (EVENT_PACKAGES.none { name.startsWith(it) }) {
            return null
        }
        return try {
            Class.forName(name, false, plugin.javaClass.classLoader).takeIf { Event::class.java.isAssignableFrom(it) }
        } catch (missing: ClassNotFoundException) {
            null
        } catch (broken: LinkageError) {
            null
        }
    }

    private companion object {
        val TAB_COMPLETE_LIST = listOf("debug", "dev", "devmode", "handlerlist", "jvm", "signs")
        val EVENT_PACKAGES = listOf(
            "org.bukkit.event.",
            "io.papermc.paper.event.",
            "com.destroystokyo.paper.event.",
            "org.maxgamer.quickshop.api.event.",
        )
    }
}
