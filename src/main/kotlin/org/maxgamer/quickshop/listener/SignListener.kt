/*
 * This file is a part of project QuickShop, the name is SignListener.kt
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
import org.bukkit.event.block.SignChangeEvent
import org.maxgamer.quickshop.Cache
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.Util
import java.util.Locale

class SignListener(plugin: QuickShop, cache: Cache?) : AbstractProtectionListener(plugin, cache) {

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun onChangeSign(e: SignChangeEvent) {
        val block = e.block
        if (!Util.isWallSign(block.type)) {
            return
        }
        @Suppress("DEPRECATION")
        val signSideLine0 = (e.getLine(0) ?: "").lowercase(Locale.ROOT)
        val locketteHeader1 = plugin.config.getString("lockette.private", "").orEmpty().lowercase(Locale.ROOT)
        val locketteHeader2 = plugin.config.getString("lockette.more_users", "").orEmpty().lowercase(Locale.ROOT)
        if (signSideLine0 == locketteHeader1 || signSideLine0 == locketteHeader2) {
            // Ignore changes on lockette sign
            return
        }
        if (getShopAttachedToSign(block.location) != null) {
            Util.debugLog("Player cannot change the shop infomation sign.")
            e.isCancelled = true
        }
    }
}
