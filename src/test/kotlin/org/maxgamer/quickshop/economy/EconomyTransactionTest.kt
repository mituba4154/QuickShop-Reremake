/*
 * This file is a part of project QuickShop, the name is EconomyTransactionTest.kt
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.TestBukkitBase
import org.maxgamer.quickshop.api.economy.EconomyCore
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import java.util.UUID

class EconomyTransactionTest : TestBukkitBase() {

    @Test
    fun testTransaction() {
        val accounts = List(20) { UUID.randomUUID() }
        for (account in accounts) {
            genTransaction(null, account, 1000.0, 0.06, false).commit(object : EconomyTransaction.TransactionCallback {
                override fun onTaxFailed(economyTransaction: EconomyTransaction) {}

                override fun onCommit(economyTransaction: EconomyTransaction): Boolean = true

                override fun onSuccess(economyTransaction: EconomyTransaction) {}

                override fun onFailed(economyTransaction: EconomyTransaction) {
                    throw RuntimeException("Deposit Test Failed")
                }
            })
        }
        val world = testWorld()
        val tax = requireNotNull(taxAccount)
        assertEquals(20 * 1000 * 0.06, economy.getBalance(tax, world, null))
        assertEquals(1000 * 0.94, economy.getBalance(accounts[0], world, null))

        genTransaction(accounts[5], null, 1000.0, 0.0, true).commit(object : EconomyTransaction.TransactionCallback {
            override fun onSuccess(economyTransaction: EconomyTransaction) {
                assertEquals(-1000 * 0.06, economy.getBalance(requireNotNull(economyTransaction.from), world, null))
            }

            override fun onFailed(economyTransaction: EconomyTransaction) {
                throw RuntimeException("Loan Test Failed")
            }
        })

        genTransaction(accounts[4], accounts[5], 1000.0, 0.06, true).commit(object : EconomyTransaction.TransactionCallback {
            override fun onSuccess(economyTransaction: EconomyTransaction) {
                assertEquals(-1000 * 0.06, economy.getBalance(requireNotNull(economyTransaction.from), world, null))
                assertEquals(-1000 * 0.06 + 1000 * 0.94, economy.getBalance(requireNotNull(economyTransaction.to), world, null))
                assertEquals(20 * 1000 * 0.06 + 1000 * 0.06, economy.getBalance(tax, world, null))
            }

            override fun onFailed(economyTransaction: EconomyTransaction) {
                throw RuntimeException("Transfer Test Failed")
            }
        })
    }

    @Test
    fun testRollback() {
        val world = testWorld()
        val from = UUID.randomUUID()
        val to = UUID.randomUUID()
        economy.deposit(from, 99.0, world, null)
        assertEquals(99.0, economy.getBalance(from, world, null))
        assertEquals(0.0, economy.getBalance(to, world, null))
        EconomyTransaction.builder().core(economy).from(from).to(to).amount(100.0).taxAccount(taxAccount).taxModifier(0.0).world(world).build().failSafeCommit()
        assertEquals(99.0, economy.getBalance(from, world, null))
        assertEquals(0.0, economy.getBalance(to, world, null))
        EconomyTransaction.builder().core(economy).from(from).to(to).amount(100.0).taxAccount(taxAccount).taxModifier(0.2).world(world).build().failSafeCommit()
        assertEquals(99.0, economy.getBalance(from, world, null))
        assertEquals(0.0, economy.getBalance(to, world, null))
    }

    @Test
    fun testNull() {
        try {
            EconomyTransaction.builder().core(economy).from(null).to(null).amount(100.0).taxAccount(taxAccount).taxModifier(0.0).world(testWorld()).build().failSafeCommit()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw RuntimeException("Null Test Failed!")
    }

    /** 残高をメモリ上だけで管理するテスト用の経済プロバイダー */
    class TestEconomy : EconomyCore {
        private val playerBalanceMap = HashMap<UUID, Double>(10)

        private fun getOrCreateAccount(uuid: UUID): Double = playerBalanceMap.getOrPut(uuid) { 0.0 }

        override fun deposit(name: UUID, amount: Double, world: World, currency: String?): Boolean {
            playerBalanceMap[name] = amount + getBalance(name, world, currency)
            return true
        }

        override fun deposit(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
            deposit(trader.uniqueId, amount, world, currency)

        override fun format(balance: Double, world: World, currency: String?): String = balance.toString()

        override fun getBalance(name: UUID, world: World, currency: String?): Double = getOrCreateAccount(name)

        override fun getBalance(player: OfflinePlayer, world: World, currency: String?): Double =
            getBalance(player.uniqueId, world, currency)

        override fun transfer(from: UUID, to: UUID, amount: Double, world: World, currency: String?): Boolean {
            val fromBalance = getBalance(from, world, currency)
            playerBalanceMap[from] = 0.0
            playerBalanceMap[to] = getBalance(from, world, currency) + fromBalance
            return true
        }

        override fun withdraw(name: UUID, amount: Double, world: World, currency: String?): Boolean {
            playerBalanceMap[name] = getBalance(name, world, currency) - amount
            return true
        }

        override fun withdraw(trader: OfflinePlayer, amount: Double, world: World, currency: String?): Boolean =
            withdraw(trader.uniqueId, amount, world, currency)

        override fun hasCurrency(world: World, currency: String): Boolean = false

        override fun supportCurrency(): Boolean = false

        override val lastError: String
            get() = "ErrorTracing: Unit Test"

        override val isValid: Boolean
            get() = true

        override val name: String
            get() = "TestEconomy"

        override val plugin: Plugin
            get() = throw UnsupportedOperationException()
    }

    companion object {
        private val economy: EconomyCore = TestEconomy()
        private var taxAccount: Trader? = null

        private fun taxAccountOrCreate(): Trader = taxAccount ?: Trader.adapt(QuickShop.getInstance().server.getOfflinePlayer("Tax")).also {
            taxAccount = it
            economy.getBalance(it, testWorld(), null)
        }

        private fun genTransaction(from: UUID?, to: UUID?, amount: Double, taxModifier: Double, allowLoan: Boolean): EconomyTransaction =
            EconomyTransaction.builder().core(economy).from(from).to(to).amount(amount).taxAccount(taxAccountOrCreate())
                .taxModifier(taxModifier).allowLoan(allowLoan).world(testWorld()).build()
    }
}
