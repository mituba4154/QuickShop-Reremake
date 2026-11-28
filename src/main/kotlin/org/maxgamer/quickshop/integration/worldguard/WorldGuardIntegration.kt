/*
 * This file is a part of project QuickShop, the name is WorldGuardIntegration.kt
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

package org.maxgamer.quickshop.integration.worldguard

import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.extension.platform.Capability
import com.sk89q.worldguard.LocalPlayer
import com.sk89q.worldguard.WorldGuard
import com.sk89q.worldguard.bukkit.WorldGuardPlugin
import com.sk89q.worldguard.protection.flags.Flags
import com.sk89q.worldguard.protection.flags.StateFlag
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException
import org.bukkit.ChatColor
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.Locale
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onLoadAfter)
class WorldGuardIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    override val name: String
        get() = "WorldGuard"

    private val createFlag = createOrGet("quickshop-create", false)
    private val tradeFlag = createOrGet("quickshop-trade", true)

    @Volatile
    private var whiteListWorldList: List<String> = emptyList()

    @Volatile
    private var createFlags: List<WorldGuardFlags> = emptyList()

    @Volatile
    private var tradeFlags: List<WorldGuardFlags> = emptyList()

    @Volatile
    private var anyOwner = false

    @Volatile
    private var whiteList = false

    @Volatile
    private var respectGlobalRegion = false

    @Volatile
    private var load = false

    init {
        plugin.reloadManager.register(this)
    }

    private fun checkWhitelist(location: Location): Boolean {
        val world = location.world
        if (world != null && "*" !in whiteListWorldList && world.name.lowercase(Locale.ROOT) !in whiteListWorldList) {
            return false
        }
        return whiteList
    }

    private fun createOrGet(key: String, def: Boolean): StateFlag {
        val registry = WorldGuard.getInstance().flagRegistry
        val existing = registry.get(key)
        if (existing is StateFlag) {
            return existing
        }
        val result = StateFlag(key, def)
        try {
            registry.register(result)
            plugin.logger.info(ChatColor.GREEN.toString() + name + " flags register successfully.")
            Util.debugLog("Success register $name flags.")
        } catch (e: FlagConflictException) {
            plugin.logger.log(Level.SEVERE, "Failed to register $name flags.", e)
        } catch (e: IllegalStateException) {
            plugin.logger.log(Level.SEVERE, "Failed to register $name flags.", e)
        }
        return result
    }

    override fun load() {
        if (load) {
            return
        }
        init()
        load = true
    }

    private fun init() {
        val config = plugin.config
        whiteList = config.getBoolean("integration.worldguard.whitelist-mode")
        anyOwner = config.getBoolean("integration.worldguard.any-owner")
        respectGlobalRegion = config.getBoolean("integration.worldguard.respect-global-region")
        createFlags = WorldGuardFlags.deserialize(config.getStringList("integration.worldguard.create"))
        tradeFlags = WorldGuardFlags.deserialize(config.getStringList("integration.worldguard.trade"))
        whiteListWorldList = config.getStringList("integration.worldguard.whitelist-worlds").map { it.lowercase(Locale.ROOT) }
    }

    override fun unload() {
        load = false
    }

    private fun checkIfLoaded() {
        if (!load) {
            load()
            Util.debugLog("$name Integration not loaded, loading...")
        }
    }

    private fun worldEditWorld(player: Player, actor: LocalPlayer, world: World?): com.sk89q.worldedit.world.World? {
        if (world == null) {
            return null
        }
        if (world == player.world) {
            return actor.world
        }
        return WorldEdit.getInstance().platformManager.queryCapability(Capability.WORLD_EDITING)
            .worlds.firstOrNull { it.name == world.name }
    }

    override fun canCreateShopHere(player: Player, location: Location): Boolean =
        check(player, location, createFlags, createFlag)

    override fun canTradeShopHere(player: Player, location: Location): Boolean =
        check(player, location, tradeFlags, tradeFlag)

    /**
     * 設定で列挙された判定をすべて満たすか確認する
     */
    private fun check(player: Player, location: Location, flags: List<WorldGuardFlags>, stateFlag: StateFlag): Boolean {
        checkIfLoaded()
        val localPlayer = WorldGuardPlugin.inst().wrapPlayer(player)
        val editWorld = worldEditWorld(player, localPlayer, location.world) ?: return false
        val wgLoc = com.sk89q.worldedit.util.Location(editWorld, location.x, location.y, location.z, location.yaw, location.pitch)
        val platform = WorldGuard.getInstance().platform
        if (platform.sessionManager.hasBypass(localPlayer, editWorld)) {
            Util.debugLog("Player " + player.name + " bypassing the protection checks, because player have bypass permission in WorldGuard")
            return true
        }
        val applicableRegionSet = platform.regionContainer.createQuery().getApplicableRegions(wgLoc)
        // Regions not included global one
        if (applicableRegionSet.regions.isEmpty()) {
            if (!respectGlobalRegion) {
                return !checkWhitelist(location)
            }
            // So check it manually
            val worldManager = platform.regionContainer.get(editWorld)
            if (worldManager != null && !worldManager.hasRegion("__global__")) {
                // If not have, just check whitelist
                return !checkWhitelist(location)
            }
        }
        // Passed, but flag calculation will include the global region
        for (flag in flags) {
            val passed = when (flag) {
                WorldGuardFlags.BUILD -> applicableRegionSet.testState(localPlayer, Flags.BUILD)
                WorldGuardFlags.FLAG -> applicableRegionSet.testState(localPlayer, stateFlag)
                WorldGuardFlags.CHEST_ACCESS -> applicableRegionSet.testState(localPlayer, Flags.CHEST_ACCESS)
                WorldGuardFlags.INTERACT -> applicableRegionSet.testState(localPlayer, Flags.INTERACT)
                WorldGuardFlags.OWN -> if (anyOwner) {
                    applicableRegionSet.regions.any { it.isOwner(localPlayer) }
                } else {
                    applicableRegionSet.isOwnerOfAll(localPlayer)
                }
            }
            if (!passed) {
                return false
            }
        }
        return true
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.REQUIRE_RESTART).build()
    }
}
