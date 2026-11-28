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
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.economyformatter.BuiltInEconomyFormatter
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import java.util.logging.Level

@Suppress("ClassName")
class Economy_Vault(override val plugin: QuickShop) : AbstractEconomy(), Listener {
    private val formatter = BuiltInEconomyFormatter(plugin)
    private var allowLoan = false
    private var listenerRegistered = false

    @Volatile
    var vault: Economy? = null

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
        if (economyProvider != null) {
            vault = economyProvider.provider
        }
        val provider = vault ?: return false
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
        // サービスの登録・解除のたびに呼ばれるので、リスナーの重複登録を避ける。
        if (!listenerRegistered) {
            plugin.server.pluginManager.registerEvents(this, plugin)
            listenerRegistered = true
            Util.debugLog("Economy service listener was registered.")
        }
        return true
    }

    @EventHandler
    fun onServiceRegister(event: ServiceRegisterEvent) {
        if (event.provider.provider !is Economy) {
            return
        }
        setupEconomy()
    }

    @EventHandler
    fun onServiceUnregister(event: ServiceUnregisterEvent) {
        if (event.provider.provider !is Economy) {
            return
        }
        setupEconomy()
    }

    override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        return deposit(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)
    }

    override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        return EconomyLock.withLock({ depositLocked(trader, amount) }, { false })
    }

    private fun depositLocked(trader: OfflinePlayer, amount: Double): Boolean {
        try {
            val response = requireNotNull(vault).depositPlayer(trader, amount)
            if (response.transactionSuccess()) {
                return true
            }
            lastError = "$providerName: ${response.type.name} - ${response.errorMessage}"
            Util.debugLog("Deposit player ${trader.uniqueId} failed, Vault response: ${response.errorMessage}")
            return false
        } catch (t: Exception) {
            if (trader.name == null) {
                plugin.logger.warning("Deposit failed and player name is NULL, Player uuid: ${trader.uniqueId}. Provider ($providerName)")
                return false
            }
            plugin.logger.log(Level.WARNING, ERROR_MESSAGE.format(providerName), t)
            return false
        }
    }

    override fun format(balance: Double, world: World, currency: String?): String {
        if (!isValid) {
            return "Error"
        }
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
        if (!isValid) {
            return 0.0
        }
        return getBalance(PlayerFinder.findOfflinePlayerByUUID(name), world, currency)
    }

    override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double {
        if (!isValid) {
            return 0.0
        }
        if (player.name == null) {
            return 0.0
        }
        return EconomyLock.withLock({
            try {
                requireNotNull(vault).getBalance(player)
            } catch (t: Exception) {
                plugin.logger.log(Level.WARNING, ERROR_MESSAGE.format(providerName), t)
                0.0
            }
        }, { 0.0 })
    }

    override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        return withdraw(PlayerFinder.findOfflinePlayerByUUID(name), amount, world, currency)
    }

    override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        // 残高確認と引き落としの間に別の取引が割り込まないようにする。
        return EconomyLock.withLock({ withdrawLocked(trader, amount, world, currency) }, { false })
    }

    private fun withdrawLocked(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean {
        try {
            if (!allowLoan && getBalance(trader, world, currency) < amount) {
                return false
            }
            val response = requireNotNull(vault).withdrawPlayer(trader, amount)
            if (response.transactionSuccess()) {
                return true
            }
            lastError = "$providerName: ${response.type.name} - ${response.errorMessage}"
            Util.debugLog("Withdraw player ${trader.uniqueId} failed, Vault response: ${response.errorMessage}")
            return false
        } catch (t: Exception) {
            if (trader.name == null) {
                plugin.logger.warning("Withdraw failed and player name is NULL, Player uuid: ${trader.uniqueId}, Provider: $providerName")
                return false
            }
            plugin.logger.log(Level.WARNING, ERROR_MESSAGE.format(providerName), t)
            return false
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
