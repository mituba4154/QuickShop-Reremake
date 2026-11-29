/*
 * This file is a part of project QuickShop, the name is Economy_Vault.kt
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

import net.milkbowl.vault.economy.Economy
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.ServiceRegisterEvent
import org.bukkit.event.server.ServiceUnregisterEvent
import org.bukkit.plugin.RegisteredServiceProvider
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.economyformatter.BuiltInEconomyFormatter
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import java.util.concurrent.RejectedExecutionException
import java.util.logging.Level

@Suppress("ClassName")
class Economy_Vault(override val plugin: QuickShop) : AbstractEconomy(), Listener {
    private val formatter = BuiltInEconomyFormatter(plugin)
    private var allowLoan = false
    private var listenerRegistered = false

    @Volatile
    var vault: Economy? = null

    @Volatile
    private var binding: ProviderBinding? = null
    private val economyJob = ThreadLocal<ProviderBinding>()
    private var warnedProvider: Economy? = null

    internal class ProviderBinding(
        val registration: RegisteredServiceProvider<Economy>,
        val asynchronous: VaultAsyncBridge?
    ) {
        /** 非同期 API が無くても、確認済みの同期実行契約により Folia の決済キューから呼べる */
        val foliaSync: ProviderContracts.SyncContract? =
            if (asynchronous == null) ProviderContracts.foliaSyncContract(registration) else null
    }

    internal fun currentBinding(): ProviderBinding? = binding?.takeIf { it.registration.provider === vault }

    internal fun <T> withBinding(expected: ProviderBinding, action: () -> T): T {
        requireBinding(expected)
        if (expected.asynchronous?.canAccept == false) {
            throw RejectedExecutionException("A previous VaultUnlocked operation has not completed")
        }
        val previous = economyJob.get()
        economyJob.set(expected)
        return try {
            action()
        } finally {
            if (previous == null) economyJob.remove() else economyJob.set(previous)
        }
    }

    internal fun requireBinding(expected: ProviderBinding) {
        check(currentBinding() === expected && expected.registration.plugin.isEnabled &&
            plugin.server.servicesManager.getRegistration(Economy::class.java)?.provider === expected.registration.provider &&
            (expected.asynchronous?.isCurrent(plugin.server.servicesManager) != false)) {
            "The selected economy provider changed"
        }
    }

    internal fun requireTransactionThread(expected: ProviderBinding) {
        requireBinding(expected)
        val onQueue = economyJob.get() === expected
        val usingAsync = onQueue && expected.asynchronous != null
        // Folia では、確認済みの同期実行契約を持つプロバイダーだけを決済キューのスレッドから呼ぶ
        val usingVerifiedSync = onQueue && expected.foliaSync != null
        check(usingAsync || usingVerifiedSync || (!Util.isFolia() && plugin.server.isPrimaryThread)) {
            "Use EconomyTransaction's asynchronous API with a supported economy provider"
        }
    }

    internal fun ensureAccount(player: OfflinePlayer, configuredName: String): Boolean {
        val selected = requireNotNull(jobBinding())
        return selected.asynchronous?.ensureAccount(player.uniqueId, player.name ?: configuredName)
            ?: selected.registration.provider.let { it.hasAccount(player) || it.createPlayerAccount(player) }
    }

    private fun jobBinding(): ProviderBinding? = economyJob.get()?.also(::requireBinding)

    internal fun transfer(from: UUID, to: UUID, amount: Double): VaultAsyncBridge.Transfer? =
        jobBinding()?.asynchronous?.transfer(plugin.name, from, to, amount)

    internal fun canDeposit(account: UUID, amount: Double): Boolean? =
        jobBinding()?.asynchronous?.canDeposit(plugin.name, account, amount)

    internal fun fractionalDigits(): Int? = jobBinding()?.asynchronous?.fractionalDigits(plugin.name)

    @Volatile
    override var lastError: String? = null
        private set

    init {
        plugin.reloadManager.register(this)
        init()
        setupEconomy()
    }

    private fun init() {
        allowLoan = plugin.config.getBoolean("shop.allow-economy-loan")
    }

    private fun setupEconomy(): Boolean {
        if (!Util.isClassAvailable("net.milkbowl.vault.economy.Economy")) {
            return false // QUICKSHOP-YS I can't believe it broken almost a year and nobody found it, my sentry exploded.
        }
        val economyProvider = try {
            plugin.server.servicesManager.getRegistration(Economy::class.java)
        } catch (e: Exception) {
            return false
        }
        val previous = binding
        val previousAsync = previous?.takeIf { it.registration === economyProvider }
            ?.asynchronous?.takeIf { it.isCurrent(plugin.server.servicesManager) }
        val async = previousAsync ?: economyProvider?.let { VaultAsyncBridge.select(plugin.server.servicesManager, it, plugin.logger) }
        vault = economyProvider?.provider
        binding = if (economyProvider == null) null
            else if (previous?.registration === economyProvider && previous.asynchronous === async) previous
            else ProviderBinding(economyProvider, async)
        val provider = vault
        if (!listenerRegistered) {
            plugin.server.pluginManager.registerEvents(this, plugin)
            listenerRegistered = true
        }
        if (provider == null) return false
        if (provider.name.isNullOrEmpty()) {
            plugin.logger.warning(
                "Current economy plugin not correct process all request, this usually cause by irregular code, you should report this issue to your economy plugin author or use other economy plugin."
            )
            plugin.logger.warning(
                "This is technical information, please send this to economy plugin author: " +
                    "VaultEconomyProvider.getName() return a null or empty."
            )
        } else {
            plugin.logger.info("Using economy system: ${provider.name}")
        }
        val contract = binding?.foliaSync
        if (async != null) {
            plugin.logger.info("Using the provider's VaultUnlocked asynchronous economy API.")
        } else if (Util.isFolia() && contract != null && warnedProvider !== provider) {
            warnedProvider = provider
            plugin.logger.info("Using ${contract.plugin}'s synchronous Vault API on the QuickShop economy queue (verified contract: " +
                "${contract.basis}).")
            contract.limitation?.let { plugin.logger.warning("${contract.plugin} limitation: $it.") }
        } else if (Util.isFolia() && warnedProvider !== provider) {
            warnedProvider = provider
            plugin.logger.warning("Vault provider ${provider.name} exposes no supported asynchronous economy service. " +
                "QuickShop will reject Folia economy operations for this provider.")
        }
        return true
    }

    @EventHandler
    fun onServiceRegister(event: ServiceRegisterEvent) {
        if (event.provider.provider !is Economy && event.provider.service.name != "net.milkbowl.vault2.economy.Economy") {
            return
        }
        setupEconomy()
    }

    @EventHandler
    fun onServiceUnregister(event: ServiceUnregisterEvent) {
        if (event.provider.provider !is Economy && event.provider.service.name != "net.milkbowl.vault2.economy.Economy") {
            return
        }
        setupEconomy()
    }

    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!amount.isFinite() || amount < 0) return false
        jobBinding()?.asynchronous?.let { return it.changeBalance(plugin.name, name, amount, true) }
        if (!isValid) {
            return false
        }
        return deposit(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)
    }

    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        if (!amount.isFinite() || amount < 0) return false
        jobBinding()?.asynchronous?.let { return it.changeBalance(plugin.name, trader.uniqueId, amount, true) }
        if (!isValid) {
            return false
        }
        return depositLocked(trader, amount)
    }

    private fun depositLocked(trader: OfflinePlayer, amount: Double): Boolean {
        try {
            val provider = jobBinding()?.registration?.provider ?: requireNotNull(vault)
            val response = provider.depositPlayer(trader, amount)
            if (response.transactionSuccess()) {
                return true
            }
            lastError = "$providerName: ${response.type.name} - ${response.errorMessage}"
            Util.debugLog("Deposit player ${trader.uniqueId} failed, Vault response: ${response.errorMessage}")
            return false
        } catch (failure: Exception) {
            throw IllegalStateException("Vault deposit threw an exception for ${trader.uniqueId} ($providerName)", failure)
        }
    }

    override fun format(balance: Double, world: World, currency: String?): String {
        if (!isValid) {
            return "Error"
        }
        if (Util.isFolia()) return formatInternal(balance)
        return try {
            // Stupid Ecosystem
            requireNotNull(vault).format(balance) ?: formatInternal(balance)
        } catch (e: Exception) {
            formatInternal(balance)
        }
    }

    private fun formatInternal(balance: Double): String {
        if (!isValid) {
            return "Error"
        }
        return formatter.getInternalFormat(balance, null)
    }

    override fun getBalance(name: UUID, world: World, currency: String?): Double {
        jobBinding()?.asynchronous?.let { return it.balance(plugin.name, name) }
        if (!isValid) {
            return 0.0
        }
        return getBalance(PlayerFinder.findOfflinePlayerByUUID(name), world, currency)
    }

    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double {
        val expected = jobBinding()
        expected?.asynchronous?.let { return it.balance(plugin.name, player.uniqueId) }
        if (!isValid) {
            return 0.0
        }
        if (player.name == null) {
            return 0.0
        }
        return try {
            (expected?.registration?.provider ?: requireNotNull(vault)).getBalance(player)
        } catch (t: Exception) {
            if (expected != null) throw IllegalStateException("Vault balance lookup failed", t)
            plugin.logger.log(Level.WARNING, ERROR_MESSAGE.format(providerName), t)
            0.0
        }
    }

    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!amount.isFinite() || amount < 0) return false
        jobBinding()?.asynchronous?.let { bridge ->
            if (!allowLoan && bridge.balance(plugin.name, name) < amount) return false
            jobBinding()
            return bridge.changeBalance(plugin.name, name, amount, false)
        }
        if (!isValid) {
            return false
        }
        return withdraw(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)
    }

    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        if (!amount.isFinite() || amount < 0) return false
        if (jobBinding()?.asynchronous != null) return withdraw(trader.uniqueId, amount, world, currency)
        if (!isValid) {
            return false
        }
        // 残高確認と引き落としの間の割り込みは、呼び出し側の直列化（EconomyDispatcher）で防ぐ。
        return withdrawLocked(trader, amount, world, currency)
    }

    private fun withdrawLocked(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        try {
            if (!allowLoan && getBalance(trader, world, currency) < amount) {
                return false
            }
            val provider = jobBinding()?.registration?.provider ?: requireNotNull(vault)
            val response = provider.withdrawPlayer(trader, amount)
            if (response.transactionSuccess()) {
                return true
            }
            lastError = "$providerName: ${response.type.name} - ${response.errorMessage}"
            Util.debugLog("Withdraw player ${trader.uniqueId} failed, Vault response: ${response.errorMessage}")
            return false
        } catch (failure: Exception) {
            throw IllegalStateException("Vault withdraw threw an exception for ${trader.uniqueId} ($providerName)", failure)
        }
    }

    /**
     * Gets the currency does exists
     *
     * @param currency Currency name
     * @return exists
     */
    override fun hasCurrency(world: World, currency: String): Boolean = false

    /**
     * Gets currency supports status
     *
     * @return true if supports
     */
    override fun supportCurrency(): Boolean = false

    override val isValid: Boolean
        get() = vault != null

    override val name: String
        get() = "BuiltIn-Vault"

    val providerName: String
        get() = vault?.let { "${it.name}" } ?: "Provider not found."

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
        "Economy_Vault(plugin=$plugin, formatter=$formatter, allowLoan=$allowLoan, vault=$vault, lastError=$lastError)"

    private companion object {
        const val ERROR_MESSAGE =
            "QuickShop received an error when processing Economy response, THIS NOT A QUICKSHOP FAULT, you might need ask help with your Economy Provider plugin (%s) author."
    }
}
