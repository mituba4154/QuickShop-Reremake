/*
 * This file is a part of project QuickShop, the name is PlayerFinder.kt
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

package org.maxgamer.quickshop.util

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.economy.Trader
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * A player finder for finding player by name
 *
 * @author sandtechnology
 * @since 5.1.0.3
 */
object PlayerFinder {
    //Hold store for large server
    private val name2UUIDStash = ConcurrentHashMap<String, UUID>()
    private val name2UUIDCache: Cache<String, UUID> = CacheBuilder.newBuilder().expireAfterAccess(60, TimeUnit.MINUTES).build()
    private val uuid2StringCache: Cache<UUID, String> = CacheBuilder.newBuilder().expireAfterAccess(60, TimeUnit.MINUTES).build()
    private val emptyNameUUIDSet: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var useOfflineStash = false

    private fun findProfileByName(name: String, players: Iterable<OfflinePlayer>, isOfflinePlayer: Boolean): PlayerProfile? {
        for (player in players) {
            val uuid = player.uniqueId
            if (isOfflinePlayer && uuid in emptyNameUUIDSet) {
                continue
            }
            val playerName = player.name
            if (playerName == null) {
                emptyNameUUIDSet.add(uuid)
            } else if (playerName.equals(name, ignoreCase = true)) {
                return PlayerProfile(playerName, uuid)
            }
        }
        return null
    }

    /**
     * Get the unmodified list of cached offline player names
     * will return empty when useOfflineStash is false
     */
    @JvmStatic
    fun getCachedOfflinePlayerNames(): Set<String> = java.util.Collections.unmodifiableSet(name2UUIDStash.keys)

    /**
     * Update the cache when needed
     *
     * @param player player instance needed to be updated
     */
    @JvmStatic
    fun updateIfNeeded(player: Player) {
        val uuid = player.uniqueId
        emptyNameUUIDSet.remove(uuid)
        if (useOfflineStash) {
            name2UUIDStash[player.name.lowercase(Locale.ROOT)] = uuid
        }
    }

    @JvmStatic
    fun doLargeOfflineCachingWork(quickShop: QuickShop, offlinePlayers: Array<OfflinePlayer>) {
        val logger = quickShop.logger
        logger.log(Level.INFO, "Large server detected (offline player > 2000), start offline player caching...")
        useOfflineStash = true
        var amount = 0
        var errorAmount = 0
        var doneAmount = 0
        for (offlinePlayer in quickShop.server.offlinePlayers) {
            try {
                val name = offlinePlayer.name
                if (name != null) {
                    name2UUIDStash[name.lowercase(Locale.ROOT)] = offlinePlayer.uniqueId
                } else {
                    emptyNameUUIDSet.add(offlinePlayer.uniqueId)
                }
            } catch (_: Throwable) {
                errorAmount++
            }
            amount++
            if (amount == 1000) {
                doneAmount += 1000
                amount = 0
                logger.log(Level.INFO, "Caching Offline player...cached " + doneAmount + "/" + offlinePlayers.size + " players, " + errorAmount + " errors got when caching players.")
            }
        }
        logger.log(Level.INFO, "Done! cached " + offlinePlayers.size + " players, " + errorAmount + " errors got when caching players.")
    }

    /**
     * Getting built-in PlayerProfile from PlayerFinder by name
     *
     * @param name            the player name, case ignored
     * @param forceWebRequest whether to use web request, may result blocking server thread
     * @return the uuid of this player name, null when [forceWebRequest] is false
     */
    @JvmStatic
    fun findPlayerProfileByName(name: String, forceWebRequest: Boolean, checkOfflinePlayer: Boolean): PlayerProfile? {
        val uuid = findUUIDByName(name, forceWebRequest, checkOfflinePlayer) ?: return null
        return PlayerProfile(findNameByUUID(uuid), uuid)
    }

    private fun puttingToCache(realPlayerName: String?, uuid: UUID) {
        if (realPlayerName == null) {
            emptyNameUUIDSet.add(uuid)
        } else {
            uuid2StringCache.put(uuid, realPlayerName)
            name2UUIDCache.put(realPlayerName.lowercase(Locale.ROOT), uuid)
        }
    }

    /**
     * Get player uuid from its name
     *
     * @param name                    the player name, case ignored
     * @param includingBlockingWebReq whether to use web request, may result blocking server thread
     * @param checkOfflinePlayer      whether to check offline player, beware that should be a large cost for some times
     * @return the uuid of this player name, null when [includingBlockingWebReq] is false
     */
    @JvmStatic
    fun findUUIDByName(name: String, includingBlockingWebReq: Boolean, checkOfflinePlayer: Boolean): UUID? {
        val key = name.lowercase(Locale.ROOT)
        val cached = name2UUIDCache.getIfPresent(key) ?: if (useOfflineStash) name2UUIDStash[key] else null
        if (cached != null) {
            return cached
        }
        val server = Bukkit.getServer()
        //Online
        var profile = findProfileByName(name, server.onlinePlayers, false)
        //Offline
        if (profile == null && !useOfflineStash && checkOfflinePlayer) {
            profile = findProfileByName(name, server.offlinePlayers.asIterable(), true)
        }
        //Blocking web request/querying user cache
        if (profile == null && includingBlockingWebReq) {
            @Suppress("DEPRECATION")
            val player = server.getOfflinePlayer(name)
            profile = PlayerProfile(player.name, player.uniqueId)
        }
        if (profile == null) {
            return null
        }
        puttingToCache(profile.name, profile.uuid)
        return profile.uuid
    }

    /**
     * Get player name from its uuid
     *
     * @param uuid the player uuid
     * @return the player name, null when it does not exist in local
     */
    @JvmStatic
    fun findNameByUUID(uuid: UUID): String? {
        if (uuid in emptyNameUUIDSet) {
            return null
        }
        uuid2StringCache.getIfPresent(uuid)?.let { return it }
        val result = findOfflinePlayerByUUID(uuid).name
        puttingToCache(result, uuid)
        return result
    }

    @JvmStatic
    fun findOfflinePlayerByUUID(uuid: UUID): OfflinePlayer = Bukkit.getOfflinePlayer(uuid)

    data class PlayerProfile(var name: String?, var uuid: UUID) {
        val trader: Trader
            get() = Trader.adapt(this)

        val offlinePlayer: OfflinePlayer
            get() = Bukkit.getOfflinePlayer(uuid)

        override fun toString(): String = "PlayerFinder.PlayerProfile(name=$name, uuid=$uuid)"
    }
}
