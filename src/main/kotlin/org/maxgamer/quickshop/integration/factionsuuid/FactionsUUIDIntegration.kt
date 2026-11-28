/*
 * This file is a part of project QuickShop, the name is FactionsUUIDIntegration.kt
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

package org.maxgamer.quickshop.integration.factionsuuid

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
class FactionsUUIDIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    private val api = Api(checkNotNull(plugin.server.pluginManager.getPlugin("Factions")))

    @Volatile
    private var rules = readRules()

    init {
        plugin.reloadManager.register(this)
    }

    override val name: String
        get() = "Factions"

    override fun canCreateShopHere(player: Player, location: Location): Boolean = check(player, location, rules.create)

    override fun canTradeShopHere(player: Player, location: Location): Boolean = check(player, location, rules.trade)

    private fun check(player: Player, location: Location, rule: Rule): Boolean =
        try {
            api.allows(player, location, rule)
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Factions permission check failed", exception)
            false
        }

    override fun load() = Unit

    override fun unload() = Unit

    override fun reloadModule(): ReloadResult {
        rules = readRules()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    private fun readRules(): Rules {
        val config = plugin.config
        val whitelist = config.getBoolean("integration.factions.whitelist-mode")
        fun read(action: String): Rule {
            val prefix = "integration.factions.$action"
            return Rule(
                api.requirements.keys.filter { config.getBoolean("$prefix.require.$it") },
                config.getBoolean("$prefix.require.own"),
                config.getStringList("$prefix.flags"),
                whitelist
            )
        }
        return Rules(read("create"), read("trade"))
    }

    private data class Rules(val create: Rule, val trade: Rule)
    private data class Rule(val required: List<String>, val ownerOnly: Boolean, val flags: List<String>, val whitelist: Boolean)

    private class Api(provider: Plugin) {
        private val loader = provider.javaClass.classLoader
        private fun type(name: String) = Class.forName("com.massivecraft.factions.$name", false, loader)

        private val locationType = type("FLocation")
        private val factionType = type("Faction")
        private val position = locationType.getConstructor(Location::class.java)
        private val board = type("Board").getMethod("getInstance")
        private val at = board.returnType.getMethod("getFactionAt", locationType)
        private val players = type("FPlayers").getMethod("getInstance")
        private val factionPlayer = players.returnType.getMethod("getByPlayer", Player::class.java)
        private val flag = type("perms.PermissibleActionRegistry").getMethod("get", String::class.java)
        private val access = factionType.getMethod("hasAccess", type("perms.Selectable"), flag.returnType, locationType)
        private val owners = factionType.getMethod("getOwnerList", locationType)

        val requirements = mapOf(
            "open" to factionType.getMethod("getOpen"),
            "safezone" to factionType.getMethod("isSafeZone"),
            "permanent" to factionType.getMethod("isPermanent"),
            "peaceful" to factionType.getMethod("isPeaceful"),
            "wilderness" to factionType.getMethod("isWilderness"),
            "warzone" to factionType.getMethod("isWarZone"),
            "normal" to factionType.getMethod("isNormal")
        )

        fun allows(player: Player, location: Location, rule: Rule): Boolean {
            val point = position.newInstance(location)
            val faction = at.invoke(board.invoke(null), point) ?: return !rule.whitelist
            if (rule.required.any { requirements.getValue(it).invoke(faction) != true }) return false
            if (rule.ownerOnly && player.name !in (owners.invoke(faction, point) as? Set<*>).orEmpty()) return false
            val actor = if (rule.flags.isEmpty()) null else factionPlayer.invoke(players.invoke(null), player)
            return rule.flags.all { name ->
                val action = flag.invoke(null, name)
                action == null || access.invoke(faction, actor, action, point) == true
            }
        }
    }
}
