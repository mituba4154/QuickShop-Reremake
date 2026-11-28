/*
 * This file is a part of project QuickShop, the name is ChatListener.kt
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

package org.maxgamer.quickshop.listener

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus

/**
 * @author Netherfoam
 */
class ChatListener(plugin: QuickShop) : AbstractQSListener(plugin) {

    @Suppress("DEPRECATION")
    @EventHandler(priority = EventPriority.LOWEST)
    fun onChat(e: AsyncPlayerChatEvent) {
        if (e.isCancelled && plugin.config.getBoolean("shop.ignore-cancel-chat-event")) {
            Util.debugLog("Ignored a chat event (Cancelled by another plugin, you can force process by turn on ignore-cancel-chat-event)")
            return
        }
        if (plugin.shopInventory.handleChat(e.player, e.message.trim())) {
            e.isCancelled = true
            return
        }
        if (!plugin.shopManager.actions.containsKey(e.player.uniqueId)) {
            return
        }
        // Fix stupid chat plugin will add a weird space before or after the number we want.
        val input = e.message.trim()
        // 価格・数量・種別の入力として成立しない長さの発言は消費せず、通常のチャットとして流す
        if (input.length > MAX_INPUT_LENGTH) {
            Util.debugLog("Ignored a chat message as shop input because it is too long (${input.length} chars)")
            return
        }
        plugin.shopManager.handleChat(e.player, input)
        e.isCancelled = true
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()

    private companion object {
        /** ショップ入力として受け付けるチャットの最大文字数 */
        const val MAX_INPUT_LENGTH = 64
    }
}
