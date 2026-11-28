/*
 * This file is a part of project QuickShop, the name is ResidenceIntegration.kt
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

package org.maxgamer.quickshop.integration.residence

import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class ResidenceIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    private val name = "Residence"
    private val createFlag = "quickshop-create"
    private val tradeFlag = "quickshop-trade"

    @Volatile
    private var options = readOptions()

    private val api = Api(checkNotNull(plugin.server.pluginManager.getPlugin(name)))

    init {
        plugin.reloadManager.register(this)
    }

    override fun getName(): String = name

    override fun canCreateShopHere(player: Player, location: Location): Boolean =
        check(player, location, options.create, createFlag, false)

    override fun canTradeShopHere(player: Player, location: Location): Boolean =
        check(player, location, options.trade, tradeFlag, true)

    private fun check(player: Player, location: Location, settings: Limits, flag: String, flagDefault: Boolean): Boolean {
        if (settings.flags.isEmpty()) return true
        return try {
            val claim = api.findClaim(location)
            val permissions = if (claim == null) {
                val world = location.world ?: return false
                api.worldPermissions(world.name)
            } else {
                api.permissions.invoke(claim)
            }
            settings.flags.all { entry ->
                val useFlag = entry.equals("FLAG", ignoreCase = true)
                val default = if (claim == null) !settings.whitelist else useFlag && flagDefault
                api.hasPermission(permissions, player, if (useFlag) flag else entry, default)
            }
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Residence permission check failed", exception)
            false
        }
    }

    override fun load() {
        try {
            api.addFlag.invoke(null, createFlag)
            api.addFlag.invoke(null, tradeFlag)
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Could not register QuickShop flags with Residence", exception)
        }
    }

    override fun unload() = Unit

    override fun reloadModule(): ReloadResult {
        options = readOptions()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private fun readOptions(): Options {
        val config = plugin.config
        val whitelist = config.getBoolean("integration.residence.whitelist-mode")
        return Options(
            Limits(config.getStringList("integration.residence.create"), whitelist),
            Limits(config.getStringList("integration.residence.trade"), whitelist)
        )
    }

    private data class Options(val create: Limits, val trade: Limits)
    private data class Limits(val flags: List<String>, val whitelist: Boolean)

    private class Api(private val provider: Plugin) {
        private val residenceManager = provider.javaClass.getMethod("getResidenceManager")
        private val byLocation = residenceManager.returnType.getMethod("getByLoc", Location::class.java)
        private val worldFlags = provider.javaClass.getMethod("getWorldFlags")
        private val forWorld = worldFlags.returnType.getMethod("getPerms", String::class.java)
        val permissions = byLocation.returnType.getMethod("getPermissions")
        private val flagsType = Class.forName("com.bekvon.bukkit.residence.containers.Flags", false,
            provider.javaClass.classLoader)
        private val getFlag = flagsType.getMethod("getFlag", String::class.java)
        private val permissionType = Class.forName("com.bekvon.bukkit.residence.protection.FlagPermissions", false,
            provider.javaClass.classLoader)
        val addFlag = permissionType.getMethod("addFlag", String::class.java)
        private val playerHas = permissionType.getMethod("playerHas", Player::class.java, flagsType, Boolean::class.javaPrimitiveType)
        private val playerFlags = permissionType.getMethod("getPlayerFlags", String::class.java)
        private val defaultFlags = permissionType.getMethod("getFlags")

        fun findClaim(location: Location): Any? = byLocation.invoke(residenceManager.invoke(provider), location)

        fun worldPermissions(world: String): Any = forWorld.invoke(worldFlags.invoke(provider), world)

        fun hasPermission(permissions: Any, player: Player, name: String, default: Boolean): Boolean {
            val flag = getFlag.invoke(null, name)
            if (flag != null) return playerHas.invoke(permissions, player, flag, default) as Boolean
            val personal = playerFlags.invoke(permissions, player.name) as? Map<*, *>
            val global = defaultFlags.invoke(permissions) as? Map<*, *>
            return personal?.get(name) as? Boolean ?: global?.get(name) as? Boolean ?: default
        }
    }
}
