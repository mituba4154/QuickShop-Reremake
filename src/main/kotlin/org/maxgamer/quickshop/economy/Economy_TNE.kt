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

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.math.BigDecimal
import java.util.UUID

/**
 * TheNewEconomy 0.1.1.x の公開 API（net.tnemc.core.TNE / TNEAPI / TNECurrency）を使う経済実装。
 *
 * 0.1.1.x は公開 Maven リポジトリに無く（CC BY-NC-ND 4.0 の本体 JAR しか入手できない）、後継版はパッケージ構成が
 * 異なるため、コンパイル時依存を持たずに実行時に公開 API を解決する。呼び出す API とその意味は従来と同じ。
 */
@Suppress("ClassName")
class Economy_TNE(override val plugin: QuickShop) : AbstractEconomy() {
    private var allowLoan = false

    @Volatile
    private var tne: TneApi? = null

    /** TNE の API オブジェクト（net.tnemc.core.common.api.TNEAPI）。互換のため型は Any とする */
    val api: Any?
        get() = tne?.api

    init {
        plugin.reloadManager.register(this)
        init()
        setupEconomy()
    }

    private fun init() {
        allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
    }

    private fun setupEconomy() {
        tne = TneApi.load()
    }

    private fun getCurrency(api: TneApi, world: World, currency: String?): Any? {
        if (currency != null) {
            api.currencies(world.name).firstOrNull { api.identifier(it) == currency }?.let { return it }
        }
        return api.defaultCurrency(world.name) // ワールドで使える既定の通貨
    }

    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        deposit(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)

    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        val api = tne ?: return false
        if (!isValid) return false
        val decimal = BigDecimal.valueOf(amount)
        val tneCurrency = getCurrency(api, world, currency)
        val account = trader.uniqueId.toString()
        return api.canAddHoldings(account, decimal, tneCurrency, world.name) &&
            api.addHoldings(account, decimal, tneCurrency, world.name)
    }

    override fun format(balance: Double, world: World, currency: String?): String? {
        val api = tne ?: return "Error"
        if (!isValid) return "Error"
        return api.format(BigDecimal.valueOf(balance), getCurrency(api, world, currency), world.name)
    }

    override fun getBalance(name: UUID, world: World, currency: String?): Double =
        getBalance(PlayerFinder.findOfflinePlayerByUUID(name), world, currency)

    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double {
        val api = tne ?: return 0.0
        if (!isValid) return 0.0
        val tneCurrency = getCurrency(api, world, currency)
        return if (tneCurrency != null) {
            api.holdings(player.name, tneCurrency).toDouble()
        } else {
            api.holdingsInWorld(player.name, world.name).toDouble()
        }
    }

    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean =
        withdraw(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)

    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        val api = tne ?: return false
        if (!isValid) return false
        val decimal = BigDecimal.valueOf(amount)
        val tneCurrency = getCurrency(api, world, currency)
        val account = trader.uniqueId.toString()
        return api.canRemoveHoldings(account, decimal, tneCurrency, world.name) &&
            api.removeHoldings(account, decimal, tneCurrency, world.name)
    }

    override fun hasCurrency(world: World, currency: String): Boolean {
        val api = tne ?: return false
        return isValid && getCurrency(api, world, currency) != null
    }

    override fun supportCurrency(): Boolean = true

    override val lastError: String
        get() = "Cannot provide: TNE not supports enhanced error tracing."

    override val isValid: Boolean
        get() = tne?.isAvailable() == true

    override val name: String
        get() = "BuiltIn-TNE"

    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult(ReloadStatus.SUCCESS, null, null)
    }

    override fun toString(): String = "Economy_TNE(plugin=$plugin, allowLoan=$allowLoan, api=$api)"

    /** TNE 0.1.1.x の公開 API をリフレクションで呼び出す薄いラッパー */
    private class TneApi(
        private val instance: Method,
        val api: Any,
        private val getDefault: Method,
        private val getCurrencies: Method,
        private val format: Method,
        private val holdingsByCurrency: Method,
        private val holdingsByWorld: Method,
        private val addHoldings: Method,
        private val canAddHoldings: Method,
        private val removeHoldings: Method,
        private val canRemoveHoldings: Method,
        private val getIdentifier: Method,
    ) {
        fun isAvailable(): Boolean = call(instance, null) != null

        fun defaultCurrency(world: String): Any? = call(getDefault, api, world)

        fun currencies(world: String): Collection<Any> =
            (call(getCurrencies, api, world) as? Collection<*>)?.filterNotNull() ?: emptyList()

        fun identifier(currency: Any): String? = call(getIdentifier, currency) as String?

        fun format(amount: BigDecimal, currency: Any?, world: String): String? = call(format, api, amount, currency, world) as String?

        fun holdings(account: String?, currency: Any): BigDecimal = call(holdingsByCurrency, api, account, currency) as BigDecimal

        fun holdingsInWorld(account: String?, world: String): BigDecimal = call(holdingsByWorld, api, account, world) as BigDecimal

        fun addHoldings(account: String, amount: BigDecimal, currency: Any?, world: String): Boolean =
            call(addHoldings, api, account, amount, currency, world) as Boolean

        fun canAddHoldings(account: String, amount: BigDecimal, currency: Any?, world: String): Boolean =
            call(canAddHoldings, api, account, amount, currency, world) as Boolean

        fun removeHoldings(account: String, amount: BigDecimal, currency: Any?, world: String): Boolean =
            call(removeHoldings, api, account, amount, currency, world) as Boolean

        fun canRemoveHoldings(account: String, amount: BigDecimal, currency: Any?, world: String): Boolean =
            call(canRemoveHoldings, api, account, amount, currency, world) as Boolean

        companion object {
            private const val PACKAGE = "net.tnemc.core"

            /** TheNewEconomy が有効で API を取得できた場合だけ返す */
            fun load(): TneApi? {
                val plugin = Bukkit.getPluginManager().getPlugin("TheNewEconomy") ?: return null
                val loader = plugin.javaClass.classLoader
                fun type(name: String): Class<*> = Class.forName("$PACKAGE.$name", false, loader)
                val tneType = type("TNE")
                val apiType = type("common.api.TNEAPI")
                val currencyType = type("common.currency.TNECurrency")
                val string = String::class.java
                val decimal = BigDecimal::class.java
                val instance = tneType.getMethod("instance")
                val tne = instance.invoke(null) ?: return null
                val api = tneType.getMethod("api").invoke(tne) ?: return null
                return TneApi(
                    instance, api,
                    apiType.getMethod("getDefault", string),
                    apiType.getMethod("getCurrencies", string),
                    apiType.getMethod("format", decimal, currencyType, string),
                    apiType.getMethod("getHoldings", string, currencyType),
                    apiType.getMethod("getHoldings", string, string),
                    apiType.getMethod("addHoldings", string, decimal, currencyType, string),
                    apiType.getMethod("canAddHoldings", string, decimal, currencyType, string),
                    apiType.getMethod("removeHoldings", string, decimal, currencyType, string),
                    apiType.getMethod("canRemoveHoldings", string, decimal, currencyType, string),
                    currencyType.getMethod("getIdentifier"),
                )
            }

            /**
             * TNE 側の例外は RuntimeException として投げ直し、経済処理の失敗として扱わせる。
             * 検査例外（SQLException など）やリフレクションの失敗をそのまま投げると、EconomyTransaction の
             * 失敗処理（RuntimeException を捕捉してロールバックする）を素通りし、引き落とし済みの額が戻されない。
             */
            private fun call(method: Method, target: Any?, vararg args: Any?): Any? = try {
                method.invoke(target, *args)
            } catch (failure: InvocationTargetException) {
                when (val cause = failure.cause) {
                    is RuntimeException -> throw cause
                    is Error -> throw cause
                    else -> throw IllegalStateException("TheNewEconomy call ${method.name} failed", cause ?: failure)
                }
            } catch (failure: ReflectiveOperationException) {
                throw IllegalStateException("Could not call TheNewEconomy ${method.name}", failure)
            }
        }
    }
}
