/*
 * This file is a part of project QuickShop, the name is Economy_TNE.kt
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

import net.tnemc.core.TNE
import net.tnemc.core.common.api.TNEAPI
import net.tnemc.core.common.currency.TNECurrency
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.math.BigDecimal
import java.util.UUID

@Suppress("ClassName")
class Economy_TNE(override val plugin: QuickShop) : AbstractEconomy() {
    private var allowLoan = false

    @Volatile
    var api: TNEAPI? = null

    init {
        plugin.reloadManager.register(this)
        init()
        setupEconomy()
    }

    private fun init() {
        allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
    }

    private fun setupEconomy() {
        api = TNE.instance().api()
    }

    private fun getCurrency(world: World, currency: String?): TNECurrency? {
        val tne = api
        if (!isValid || tne == null) {
            return null
        }
        if (currency != null) {
            tne.getCurrencies(world.name).firstOrNull { it.identifier == currency }?.let { return it }
        }
        return tne.getDefault(world.name) // Want to get some default currency available in thi world
    }

    /**
     * Deposits a given amount of money from thin air to the given username.
     *
     * @param name     The exact (case insensitive) username to give money to
     * @param amount   The amount to give them
     * @param currency The currency name
     * @return True if success (Should be almost always)
     */
    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        deposit(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)

    /**
     * Deposits a given amount of money from thin air to the given username.
     *
     * @param trader   The player to give money to
     * @param amount   The amount to give them
     * @param currency The currency name
     * @return True if success (Should be almost always)
     */
    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        val tne = api
        if (!isValid || tne == null) {
            return false
        }
        val decimal = BigDecimal.valueOf(amount)
        return EconomyLock.withLock({
            val tneCurrency = getCurrency(world, currency)
            if (!tne.canAddHoldings(trader.uniqueId.toString(), decimal, tneCurrency, world.name)) {
                false
            } else {
                tne.addHoldings(trader.uniqueId.toString(), decimal, tneCurrency, world.name)
            }
        }, { false })
    }

    /**
     * Formats the given number... E.g. 50.5 becomes $50.5 Dollars, or 50 Dollars 5 Cents
     *
     * @param balance  The given number
     * @param currency The currency name
     * @return The balance in human readable text.
     */
    override fun format(balance: Double, world: World, currency: String?): String? {
        val tne = api
        if (!isValid || tne == null) {
            return "Error"
        }
        return tne.format(BigDecimal.valueOf(balance), getCurrency(world, currency), world.name)
    }

    /**
     * Fetches the balance of the given account name
     *
     * @param name     The name of the account
     * @param currency The currency name
     * @return Their current balance.
     */
    override fun getBalance(name: UUID, world: World, currency: String?): Double =
        getBalance(PlayerFinder.findOfflinePlayerByUUID(name), world, currency)

    /**
     * Fetches the balance of the given player
     *
     * @param player   The name of the account
     * @param currency The currency name
     * @return Their current balance.
     */
    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double {
        val tne = api
        if (!isValid || tne == null) {
            return 0.0
        }
        return EconomyLock.withLock({
            val tneCurrency = getCurrency(world, currency)
            if (tneCurrency != null) {
                tne.getHoldings(player.name, tneCurrency).toDouble()
            } else {
                tne.getHoldings(player.name, world.name).toDouble()
            }
        }, { 0.0 })
    }

    /**
     * Withdraws a given amount of money from the given username and turns it to thin air.
     *
     * @param name     The exact (case insensitive) username to take money from
     * @param amount   The amount to take from them
     * @param currency The currency name
     * @return True if success, false if they didn't have enough cash
     */
    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        withdraw(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)

    /**
     * Withdraws a given amount of money from the given username and turns it to thin air.
     *
     * @param trader   The player to take money from
     * @param amount   The amount to take from them
     * @param currency The currency name
     * @return True if success, false if they didn't have enough cash
     */
    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        val tne = api
        if (!isValid || tne == null) {
            return false
        }
        val decimal = BigDecimal.valueOf(amount)
        return EconomyLock.withLock({
            val tneCurrency = getCurrency(world, currency)
            if (!tne.canRemoveHoldings(trader.uniqueId.toString(), decimal, tneCurrency, world.name)) {
                false
            } else {
                tne.removeHoldings(trader.uniqueId.toString(), decimal, tneCurrency, world.name)
            }
        }, { false })
    }

    /**
     * Gets the currency does exists
     *
     * @param currency Currency name
     * @return exists
     */
    override fun hasCurrency(world: World, currency: String): Boolean = getCurrency(world, currency) != null

    /**
     * Gets currency supports status
     *
     * @return true if supports
     */
    override fun supportCurrency(): Boolean = true

    override val lastError: String
        get() = "Cannot provide: TNE not supports enhanced error tracing."

    /**
     * Checks that this economy is valid. Returns false if it is not valid.
     *
     * @return True if this economy will work, false if it will not.
     */
    override val isValid: Boolean
        get() = api != null && TNE.instance() != null

    override val name: String
        get() = "BuiltIn-TNE"

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult(ReloadStatus.SUCCESS, null, null)
    }

    override fun toString(): String = "Economy_TNE(plugin=$plugin, allowLoan=$allowLoan, api=$api)"
}
