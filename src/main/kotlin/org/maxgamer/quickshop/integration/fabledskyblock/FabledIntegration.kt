/*
 * This file is a part of project QuickShop, the name is FabledIntegration.kt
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

package org.maxgamer.quickshop.integration.fabledskyblock

import org.bukkit.Location
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.lang.reflect.Method
import java.util.Locale
import java.util.logging.Level

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class FabledIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    override val name: String
        get() = "FabledSkyblock"

    private var ignoreDisabledWorlds = false
    private var whitelist = false
    private val getIslandManager: Method
    private val getIslandAtLocation: Method
    private val getRole: Method

    @Volatile
    private var islandRoles: Set<String> = emptySet()

    init {
        val fabled = plugin.server.pluginManager.getPlugin(name)
        check(fabled != null && fabled.isEnabled) { "FabledSkyblock must be enabled" }
        try {
            // FabledSkyblock はコンパイル時依存に含めないため、公開 API をリフレクションで解決する
            val api = loadApi(fabled.javaClass.classLoader)
            getIslandManager = api.getMethod("getIslandManager")
            getIslandAtLocation = getIslandManager.returnType.getMethod("getIslandAtLocation", Location::class.java)
            getRole = findRoleMethod(getIslandAtLocation.returnType)
        } catch (exception: ReflectiveOperationException) {
            throw IllegalStateException("Unsupported FabledSkyblock API", exception)
        }
        plugin.reloadManager.register(this)
        loadConfiguration()
        registerListener()
    }

    private fun loadConfiguration() {
        ignoreDisabledWorlds = plugin.config.getBoolean("integration.fabledskyblock.ignore-disabled-worlds")
        whitelist = plugin.config.getBoolean("integration.fabledskyblock.whitelist-mode")
        val supportedRoles = getRole.returnType.enumConstants.map { (it as Enum<*>).name }.toSet()
        val allowedRoles = HashSet<String>()
        for (role in plugin.config.getStringList("integration.fabledskyblock.create")) {
            val normalized = role.uppercase(Locale.ROOT)
            if (normalized in supportedRoles) {
                allowedRoles.add(normalized)
            } else {
                plugin.logger.warning("Invalid FabledSkyblock setting role in config: $role")
            }
        }
        islandRoles = allowedRoles.toSet()
    }

    @Throws(ReflectiveOperationException::class)
    private fun findIsland(location: Location): Any? = getIslandAtLocation.invoke(getIslandManager.invoke(null), location)

    /**
     * Check if a player can create shop here
     *
     * @param player   the player want to create shop
     * @param location shop location
     * @return If you can create shop here
     */
    override fun canCreateShopHere(player: Player, location: Location): Boolean {
        return try {
            val island = findIsland(location) ?: return whitelist
            val role = getRole.invoke(island, player)
            role is Enum<*> && role.name in islandRoles
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "FabledSkyblock shop permission check failed", exception)
            false
        }
    }

    /**
     * Check if a player can trade with shop here
     *
     * @param player   the player want to trade with shop
     * @param location shop location
     * @return If you can trade with shop here
     */
    override fun canTradeShopHere(player: Player, location: Location): Boolean {
        return try {
            findIsland(location) != null || ignoreDisabledWorlds
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "FabledSkyblock shop permission check failed", exception)
            false
        }
    }

    /**
     * Check if a player can delete a shop here
     *
     * @param player   the player want to delete the shop
     * @param location shop location
     * @return If you can delete the shop here
     */
    override fun canDeleteShopHere(player: Player, location: Location): Boolean = canCreateShopHere(player, location)

    /**
     * Loading logic
     * Execute Stage defined by IntegrationStage
     */
    override fun load() = Unit

    /**
     * Unloding logic
     * Will execute when Quickshop unloading
     */
    override fun unload() = Unit

    override fun reloadModule(): ReloadResult {
        loadConfiguration()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private companion object {
        @Throws(ClassNotFoundException::class)
        fun loadApi(loader: ClassLoader): Class<*> = try {
            Class.forName("com.songoda.skyblock.api.SkyBlockAPI", true, loader)
        } catch (ignored: ClassNotFoundException) {
            Class.forName("com.craftaro.skyblock.api.SkyBlockAPI", true, loader)
        }

        @Throws(NoSuchMethodException::class)
        fun findRoleMethod(island: Class<*>): Method {
            val role = try {
                island.getMethod("getRole", OfflinePlayer::class.java)
            } catch (ignored: NoSuchMethodException) {
                island.getMethod("getRole", Player::class.java)
            }
            if (!role.returnType.isEnum) {
                throw NoSuchMethodException("FabledSkyblock getRole must return an enum")
            }
            return role
        }
    }
}
