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
import java.util.logging.Level
import java.util.logging.Logger

/** VaultUnlocked の Vault 2 サービスを、従来の Vault だけでもロードできる境界で解決する。 */
internal class VaultAsyncBridge private constructor(
    private val registration: RegisteredServiceProvider<*>,
    api: Class<*>,
    private val provider: Any
) {
    private val hasAccountMethod = api.getMethod("hasAccount", UUID::class.java)
    private val createAccountMethod = api.getMethod("createAccount", UUID::class.java, String::class.java, Boolean::class.javaPrimitiveType)
    private val balanceMethod = api.getMethod("balance", String::class.java, UUID::class.java)
    private val depositMethod = api.getMethod("deposit", String::class.java, UUID::class.java, BigDecimal::class.java)
    private val withdrawMethod = api.getMethod("withdraw", String::class.java, UUID::class.java, BigDecimal::class.java)
    private val transactionSuccess = api.classLoader.loadClass("net.milkbowl.vault2.economy.EconomyResponse")
        .getMethod("transactionSuccess")

    fun isCurrent(services: ServicesManager): Boolean =
        registration.plugin.isEnabled && services.getRegistration(registration.service)?.provider === registration.provider

    fun ensureAccount(account: UUID, accountName: String): Boolean {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        if ((hasAccountMethod.invoke(provider, account) as CompletableFuture<*>).get() == true) return true
        return (createAccountMethod.invoke(provider, account, accountName, true) as CompletableFuture<*>).get() == true
    }

    fun balance(pluginName: String, account: UUID): Double {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val balance = (balanceMethod.invoke(provider, pluginName, account) as CompletableFuture<*>).get()
        return (balance as BigDecimal).toDouble()
    }

    fun changeBalance(pluginName: String, account: UUID, amount: Double, deposit: Boolean): Boolean {
        check(!Bukkit.isPrimaryThread()) { "VaultUnlocked futures must be awaited off the tick thread" }
        val method = if (deposit) depositMethod else withdrawMethod
        val response = (method.invoke(provider, pluginName, account, BigDecimal.valueOf(amount)) as CompletableFuture<*>).get()
        return transactionSuccess.invoke(response) as Boolean
    }

    companion object {
        private const val ECONOMY = "net.milkbowl.vault2.economy.Economy"
        private const val ASYNC_ECONOMY = "net.milkbowl.vault2.economy.AsyncEconomy"

        fun select(services: ServicesManager, legacy: RegisteredServiceProvider<Economy>, logger: Logger): VaultAsyncBridge? {
            val type = services.knownServices.firstOrNull { it.name == ECONOMY } ?: return null
            val registration = services.getRegistration(type) ?: return null
            if (registration.plugin !== legacy.plugin || !registration.plugin.isEnabled) return null
            return try {
                // 別プラグインの Vault 2 サービスへ、従来の Vault の入出金を移動させない。
                val modern = registration.provider
                if (type.getMethod("getName").invoke(modern) != legacy.provider.name ||
                    type.getMethod("supportsAsync").invoke(modern) != true) return null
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
