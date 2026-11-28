/*
 * This file is a part of project QuickShop, the name is Economy_Reserve.kt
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

import net.tnemc.core.Reserve
import net.tnemc.core.economy.EconomyAPI
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.economyformatter.BuiltInEconomyFormatter
import java.math.BigDecimal
import java.util.UUID
import java.util.logging.Level

@Suppress("ClassName")
class Economy_Reserve @Deprecated("Reserve support is deprecated") constructor(
    override val plugin: QuickShop
) : AbstractEconomy() {
    private val formatter = BuiltInEconomyFormatter(plugin)

    @Volatile
    var reserve: EconomyAPI? = null

    init {
        plugin.reloadManager.register(this)
        setup()
    }

    private fun setup() {
        reserve = try {
            val re = plugin.server.pluginManager.getPlugin("Reserve") as Reserve
            if (re.economyProvided()) re.economy() else null
        } catch (throwable: Exception) {
            null
        }
    }

    private inline fun <T> call(fallback: T, crossinline action: (EconomyAPI) -> T): T =
        EconomyLock.withLock({
            try {
                action(requireNotNull(reserve))
            } catch (throwable: Exception) {
                plugin.logger.log(Level.WARNING, ERROR_MSG, throwable)
                fallback
            }
        }, { fallback })

    @Deprecated("Reserve support is deprecated")
    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        call(false) { it.addHoldings(name, BigDecimal.valueOf(amount), world.name, currency) }

    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
        deposit(trader.uniqueId, amount, world, currency)

    @Deprecated("Reserve support is deprecated")
    override fun format(balance: Double, world: World, currency: String?): String? = try {
        requireNotNull(reserve).format(BigDecimal.valueOf(balance), world.name, currency)
    } catch (throwable: Exception) {
        plugin.logger.log(Level.WARNING, ERROR_MSG, throwable)
        formatInternal(balance)
    }

    private fun formatInternal(balance: Double): String {
        if (!isValid) {
            return "Error"
        }
        return formatter.getInternalFormat(balance, null)
    }

    @Deprecated("Reserve support is deprecated")
    override fun getBalance(name: UUID, world: World, currency: String?): Double =
        call(0.0) { it.getHoldings(name, world.name, currency).toDouble() }

    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double =
        getBalance(player.uniqueId, world, currency)

    @Deprecated("Reserve support is deprecated")
    override fun transfer(from: UUID, to: UUID, amount: Double, world: World, currency: String?): Boolean =
        call(false) { it.transferHoldings(from, to, BigDecimal.valueOf(amount), world.name, currency) }

    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        call(false) { it.removeHoldings(name, BigDecimal.valueOf(amount)) }

    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
        withdraw(trader.uniqueId, amount, world, currency)

    override fun hasCurrency(world: World, currency: String): Boolean =
        reserve?.hasCurrency(currency, world.name) ?: false

    override fun supportCurrency(): Boolean = true

    override val lastError: String
        get() = "Cannot provide: Reserve api doesn't support enhanced error tracing."

    override val isValid: Boolean
        get() = reserve != null

    override val name: String
        get() = "BuiltIn-Reserve"

    override fun toString(): String = "Economy_Reserve(plugin=$plugin, formatter=$formatter, reserve=$reserve)"

    private companion object {
        const val ERROR_MSG =
            "QuickShop received an error when processing Economy response, THIS NOT A QUICKSHOP FAULT, you might need ask help with your Economy Provider plugin author."
    }
}
