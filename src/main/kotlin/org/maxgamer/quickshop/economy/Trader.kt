/*
 * This file is a part of project QuickShop, the name is Trader.kt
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

package org.maxgamer.quickshop.economy

import org.bukkit.OfflinePlayer
import org.maxgamer.quickshop.util.PlayerFinder

class Trader(
    private var lastKnownName: String?,
    private val offlinePlayer: OfflinePlayer
) : OfflinePlayer by offlinePlayer {
    override fun getName(): String? {
        if (lastKnownName == null && offlinePlayer.isOnline) {
            lastKnownName = offlinePlayer.name
        }
        return lastKnownName
    }

    companion object {
        @JvmStatic
        fun adapt(player: OfflinePlayer): Trader = Trader(player.name, player)

        @JvmStatic
        fun adapt(profile: PlayerFinder.PlayerProfile): Trader = Trader(profile.name, profile.offlinePlayer)
    }
}
