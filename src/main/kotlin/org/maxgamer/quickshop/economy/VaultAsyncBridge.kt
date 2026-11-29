// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.economy

import net.milkbowl.vault.economy.Economy
import org.bukkit.Bukkit
import org.bukkit.plugin.RegisteredServiceProvider
import org.bukkit.plugin.ServicesManager
import java.math.BigDecimal
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Level
import java.util.logging.Logger

/** VaultUnlocked の Vault 2 サービスを、従来の Vault だけでもロードできる境界で解決する。 */
internal class VaultAsyncBridge private constructor(
    private val registration: RegisteredServiceProvider<*>,
    api: Class<*>,
    private val provider: Any
) {
    private val unresolved = AtomicReference<CompletableFuture<*>?>()
    val canAccept: Boolean get() = unresolved.get() == null
    private val hasAccountMethod = api.getMethod("hasAccount", UUID::class.java)
    private val createAccountMethod = api.getMethod("createAccount", UUID::class.java, String::class.java, Boolean::class.javaPrimitiveType)
    private val balanceMethod = api.getMethod("balance", String::class.java, UUID::class.java)
    private val depositMethod = api.getMethod("deposit", String::class.java, UUID::class.java, BigDecimal::class.java)
    private val withdrawMethod = api.getMethod("withdraw", String::class.java, UUID::class.java, BigDecimal::class.java)
    private val transactionSuccess = api.classLoader.loadClass("net.milkbowl.vault2.economy.EconomyResponse")
        .getMethod("transactionSuccess")
    private val nativeTransfer = if (registration.plugin.pluginMeta.version == "1.7.0" &&
        provider.javaClass.name == "dev.alexisbinh.openeco.economy.OpenEcoAsyncEconomy" &&
        provider.javaClass.classLoader === registration.plugin.javaClass.classLoader) {
        // OpenEco 1.7.0 は両口座を確保し、残高・上限の確認を終えてから両方を更新する。
        api.getMethod("transfer", String::class.java, UUID::class.java, UUID::class.java, BigDecimal::class.java)
    } else null
    private val canDepositMethod = nativeTransfer?.let {
        api.getMethod("canDeposit", String::class.java, UUID::class.java, BigDecimal::class.java)
    }
    private val fractionalDigitsMethod = nativeTransfer?.let {
        registration.service.getMethod("fractionalDigits", String::class.java)
    }

    internal data class Transfer(val succeeded: Boolean, val error: String?)

    fun isCurrent(services: ServicesManager): Boolean =
        registration.plugin.isEnabled && services.getRegistrations(registration.service).any { it === registration }

    fun ensureAccount(account: UUID, accountName: String): Boolean {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        if (await(hasAccountMethod.invoke(provider, account)) == true) return true
        return await(createAccountMethod.invoke(provider, account, accountName, true)) == true
    }

    fun balance(pluginName: String, account: UUID): Double {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val balance = await(balanceMethod.invoke(provider, pluginName, account))
        return requireNotNull(balance as? BigDecimal) { "VaultUnlocked returned an invalid balance" }.toDouble()
    }

    fun changeBalance(pluginName: String, account: UUID, amount: Double, deposit: Boolean): Boolean {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val method = if (deposit) depositMethod else withdrawMethod
        val response = requireNotNull(await(method.invoke(provider, pluginName, account, BigDecimal.valueOf(amount)))) {
            "VaultUnlocked returned no transaction response"
        }
        return transactionSuccess.invoke(response) == true
    }

    fun transfer(pluginName: String, from: UUID, to: UUID, amount: Double): Transfer? {
        val method = nativeTransfer ?: return null
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val response = requireNotNull(await(method.invoke(provider, pluginName, from, to, BigDecimal.valueOf(amount)))) {
            "VaultUnlocked returned no transfer response"
        }
        val type = method.declaringClass.classLoader.loadClass("net.milkbowl.vault2.economy.MultiEconomyResponse")
        val result = type.getMethod("type").invoke(response) as Enum<*>
        return when (result.name) {
            "SUCCESS" -> Transfer(true, null)
            "FAILURE" -> Transfer(false, type.getMethod("errorMessage").invoke(response) as String?)
            else -> error("Unexpected result of the provider's native transfer: ${result.name}")
        }
    }

    fun canDeposit(pluginName: String, account: UUID, amount: Double): Boolean? {
        val method = canDepositMethod ?: return null
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val response = requireNotNull(await(method.invoke(provider, pluginName, account, BigDecimal.valueOf(amount)))) {
            "VaultUnlocked returned no deposit eligibility response"
        }
        return transactionSuccess.invoke(response) == true
    }

    fun fractionalDigits(pluginName: String): Int? =
        fractionalDigitsMethod?.invoke(registration.provider, pluginName) as Int?

    private fun await(value: Any?): Any? {
        val future = requireNotNull(value as? CompletableFuture<*>) { "VaultUnlocked returned no future" }
        try {
            return future.get(30, TimeUnit.SECONDS)
        } catch (failure: TimeoutException) {
            suspendAdmission(future)
            throw failure
        } catch (failure: InterruptedException) {
            suspendAdmission(future)
            Thread.currentThread().interrupt()
            throw failure
        }
    }

    private fun suspendAdmission(future: CompletableFuture<*>) {
        unresolved.set(future)
        // タイムアウトは決済のキャンセルではない。同じプロバイダーへの新規受付は実際の完了まで止める。
        future.whenComplete { _, _ -> unresolved.compareAndSet(future, null) }
    }

    companion object {
        private const val ECONOMY = "net.milkbowl.vault2.economy.Economy"
        private const val ASYNC_ECONOMY = "net.milkbowl.vault2.economy.AsyncEconomy"

        fun select(services: ServicesManager, legacy: RegisteredServiceProvider<Economy>, logger: Logger): VaultAsyncBridge? {
            val type = services.knownServices.firstOrNull { it.name == ECONOMY } ?: return null
            return try {
                val name = type.getMethod("getName")
                val registration = services.getRegistrations(type).firstOrNull {
                    it.plugin === legacy.plugin && it.plugin.isEnabled && name.invoke(it.provider) == legacy.provider.name
                } ?: return null
                val modern = registration.provider
                if (type.getMethod("supportsAsync").invoke(modern) != true) return null
                val provider = (type.getMethod("async").invoke(modern) as? Optional<*>)?.orElse(null) ?: return null
                val api = type.classLoader.loadClass(ASYNC_ECONOMY)
                if (!api.isInstance(provider)) return null
                VaultAsyncBridge(registration, api, provider)
            } catch (failure: ReflectiveOperationException) {
                logger.log(Level.WARNING, "Could not resolve the advertised VaultUnlocked asynchronous provider.", failure)
                null
            } catch (failure: LinkageError) {
                logger.log(Level.WARNING, "The VaultUnlocked asynchronous API is incompatible.", failure)
                null
            }
        }
    }
}
