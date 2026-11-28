/*
 * This file is a part of project QuickShop, the name is QuickChat.kt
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

package org.maxgamer.quickshop.api.chat

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.api.shop.Shop

/**
 * QuickChat is a system to allow us to process complex messages
 */
interface QuickChat {
    /**
     * Send plain text to specified receiver
     *
     * @param receiver The receiver will receive this message
     * @param message  The plain text to be sent
     */
    fun send(receiver: CommandSender, message: String?)

    /**
     * Send QuickComponent to specified receiver
     *
     * @param receiver  The receiver will receive this message
     * @param component The plain text to be sent
     */
    fun send(receiver: CommandSender, component: QuickComponent?)

    /**
     * Send chat with hover-item to specified receiver
     *
     * @param player    The PLAYER will receive this message
     * @param text      The text will sent
     * @param itemStack The ItemStack will append to text in message
     */
    fun sendItemHologramChat(player: Player, text: String, itemStack: ItemStack)

    /**
     * Generate the chat component with preview item hover event
     *
     * @param shop      The shop
     * @param itemStack The itemstack
     * @param player    The player
     * @param message   The message with hover event
     * @return The component
     */
    fun getItemHologramChat(shop: Shop, itemStack: ItemStack, player: Player, message: String): QuickComponent

    /**
     * Create chat with hover-item to specified receiver
     *
     * @param player    The PLAYER will receive this message
     * @param text      The text will sent
     * @param itemStack The ItemStack will append to text in message
     * @return The QuickComponent created by this method
     */
    fun getItemTextComponent(player: Player, itemStack: ItemStack, text: String): QuickComponent

    /**
     * Send click-run-command chat to specified receiver
     *
     * @param receiver             The PLAYER will receive this message
     * @param message              The text will sent
     * @param textToCommandMapping The hover text associated with command, will be applied to placeholder (like {0} {1} {2}...)
     */
    fun sendExecutableChat(receiver: CommandSender, message: String, vararg textToCommandMapping: Map.Entry<String, String>)

    /**
     * Send click-run-command chat to specified receiver
     *
     * @param receiver  The PLAYER will receive this message
     * @param message   The text will sent
     * @param hoverText The hover text will show when hover on chat
     * @param command   The command when click to be run
     */
    fun sendExecutableChat(receiver: CommandSender, message: String, hoverText: String, command: String)

    /**
     * Send click-suggest-command chat to specified receiver
     *
     * @param receiver  The PLAYER will receive this message
     * @param message   The text will sent
     * @param command   The command when click to be suggested
     * @param hoverText The text while player hover on the text
     */
    fun sendSuggestedChat(receiver: CommandSender, message: String, hoverText: String, command: String)
}
