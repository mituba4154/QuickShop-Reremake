/*
 * This file is a part of project QuickShop, the name is Economy_GemsEconomy.kt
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
import org.bukkit.World
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.economyformatter.BuiltInEconomyFormatter
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.lang.reflect.Method
import java.util.UUID
import java.util.logging.Level

/**
 * GemsEconomy はコンパイル時依存を持たないため、API をリフレクションで呼び出す。
 */
@Suppress("ClassName")
class Economy_GemsEconomy(override val plugin: QuickShop) : AbstractEconomy() {
    private val formatter = BuiltInEconomyFormatter(plugin)
    private var allowLoan = false
    private var provider: Plugin? = null
    private var api: Any? = null
    private var findCurrency: Method? = null
    private var deposit: Method? = null
    private var withdraw: Method? = null
    private var balance: Method? = null

    init {
        plugin.reloadManager.register(this)
        init()
        setupEconomy()
    }

    private fun init() {
        allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
    }

    private fun setupEconomy() {
        val gems = plugin.server.pluginManager.getPlugin("GemsEconomy")
        provider = gems
        if (gems == null || !gems.isEnabled) {
            return
        }
        try {
            val apiType = Class.forName("me.xanium.gemseconomy.api.GemsEconomyAPI", false, gems.javaClass.classLoader)
            val currencyLookup = apiType.getMethod("getCurrency", String::class.java)
            val currencyType = currencyLookup.returnType
            findCurrency = currencyLookup
            deposit = apiType.getMethod("deposit", UUID::class.java, Double::class.javaPrimitiveType, currencyType)
            withdraw = apiType.getMethod("withdraw", UUID::class.java, Double::class.javaPrimitiveType, currencyType)
            balance = apiType.getMethod("getBalance", UUID::class.java, currencyType)
            api = apiType.getConstructor().newInstance()
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Could not bind the GemsEconomy API", exception)
        } catch (exception: LinkageError) {
            plugin.logger.log(Level.WARNING, "Could not bind the GemsEconomy API", exception)
        }
    }

    @Throws(ReflectiveOperationException::class)
    private fun getCurrency(currency: String?): Any? =
        if (currency == null) null else requireNotNull(findCurrency).invoke(api, currency)

    private fun changeBalance(operation: Method?, owner: UUID, amount: Double, currency: String?): Boolean =
        EconomyLock.withLock({
            try {
                requireNotNull(operation).invoke(api, owner, amount, getCurrency(currency))
                true
            } catch (exception: ReflectiveOperationException) {
                plugin.logger.log(Level.WARNING, "GemsEconomy balance change failed", exception)
                false
            }
        }, { false })

    /**
     * Deposits a given amount of money from thin air to the given username.
     *
     * @param name     The exact (case insensitive) username to give money to
     * @param amount   The amount to give them
     * @param currency The currency name
     * @return True if success (Should be almost always)
     */
    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        return changeBalance(deposit, name, amount, currency)
    }

    /**
     * Deposits a given amount of money from thin air to the given username.
     *
     * @param trader   The player to give money to
     * @param amount   The amount to give them
     * @param currency The currency name
     * @return True if success (Should be almost always)
     */
    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
        deposit(trader.uniqueId, amount, world, currency)

    /**
     * Formats the given number... E.g. 50.5 becomes $50.5 Dollars, or 50 Dollars 5 Cents
     *
     * @param balance  The given number
     * @param currency The currency name
     * @return The balance in human readable text.
     */
    override fun format(balance: Double, world: World, currency: String?): String {
        if (!isValid) {
            return "Error"
        }
        return formatter.getInternalFormat(balance, currency)
    }

    /**
     * Fetches the balance of the given account name
     *
     * @param name     The name of the account
     * @param currency The currency name
     * @return Their current balance.
     */
    override fun getBalance(name: UUID, world: World, currency: String?): Double {
        if (!isValid) {
            return 0.0
        }
        return EconomyLock.withLock({
            try {
                (requireNotNull(balance).invoke(api, name, getCurrency(currency)) as Number).toDouble()
            } catch (exception: ReflectiveOperationException) {
                plugin.logger.log(Level.WARNING, "GemsEconomy balance lookup failed", exception)
                Double.NaN
            }
        }, { Double.NaN })
    }

    /**
     * Fetches the balance of the given player
     *
     * @param player   The name of the account
     * @param currency The currency name
     * @return Their current balance.
     */
    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double =
        getBalance(player.uniqueId, world, currency)

    /**
     * Withdraws a given amount of money from the given username and turns it to thin air.
     *
     * @param name     The exact (case insensitive) username to take money from
     * @param amount   The amount to take from them
     * @param currency The currency name
     * @return True if success, false if they didn't have enough cash
     */
    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        // 残高確認と引き落としの間に別の取引が割り込まないようにする。
        return EconomyLock.withLock({
            // NaN（照会失敗）も残高不足として扱う。
            if (!allowLoan && !(getBalance(name, world, currency) >= amount)) {
                false
            } else {
                changeBalance(withdraw, name, amount, currency)
            }
        }, { false })
    }

    /**
     * Withdraws a given amount of money from the given username and turns it to thin air.
     *
     * @param trader   The player to take money from
     * @param amount   The amount to take from them
     * @param currency The currency name
     * @return True if success, false if they didn't have enough cash
     */
    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
        withdraw(trader.uniqueId, amount, world, currency)

    /**
     * Gets the currency does exists
     *
     * @param currency Currency name
     * @return exists
     */
    override fun hasCurrency(world: World, currency: String): Boolean {
        if (!isValid) {
            return false
        }
        return try {
            getCurrency(currency) != null
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "GemsEconomy currency lookup failed", exception)
            false
        }
    }

    /**
     * Gets currency supports status
     *
     * @return true if supports
     */
    override fun supportCurrency(): Boolean = true

    override val lastError: String
        get() = "Cannot provide: GemsEconomy doesn't support enhanced error tracing."

    /**
     * Checks that this economy is valid. Returns false if it is not valid.
     *
     * @return True if this economy will work, false if it will not.
     */
    override val isValid: Boolean
        get() = api != null && provider?.isEnabled == true

    override val name: String
        get() = "BuiltIn-GemsEconomy"

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult(ReloadStatus.SUCCESS, null, null)
    }

    override fun toString(): String =
        "Economy_GemsEconomy(plugin=$plugin, formatter=$formatter, allowLoan=$allowLoan, provider=$provider, api=$api, " +
            "findCurrency=$findCurrency, deposit=$deposit, withdraw=$withdraw, balance=$balance)"
}
