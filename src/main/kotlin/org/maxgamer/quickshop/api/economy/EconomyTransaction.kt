/*
 * This file is a part of project QuickShop, the name is EconomyTransaction.kt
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

package org.maxgamer.quickshop.api.economy

import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.EconomyCommitEvent
import org.maxgamer.quickshop.economy.Trader
import org.maxgamer.quickshop.economy.EconomyIdentity
import org.maxgamer.quickshop.economy.Economy_Vault
import org.maxgamer.quickshop.util.CalculateUtil
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.EconomyTransactionLog
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

/**
 * Create a transaction
 *
 * @param from        The account that money from, but null will be ignored.
 * @param to          The account that money to, but null will be ignored.
 * @param core        economy core
 * @param allowLoan   allow loan?
 * @param amount      the amount of money
 * @param taxAccount  tax account
 * @param taxModifier tax modifier
 */
open class EconomyTransaction(
    val from: UUID?,
    val to: UUID?,
    val amount: Double,
    taxModifier: Double,
    taxAccount: Trader?,
    core: EconomyCore?,
    allowLoan: Boolean,
    val world: World,
    val currency: String?
) {
    @field:JsonUtil.Hidden
    val plugin: QuickShop = QuickShop.getInstance()

    @field:JsonUtil.Hidden
    val core: EconomyCore
    private val vaultProvider: Economy_Vault.ProviderBinding?

    /** 取引の生成時に確定した経済サービス。以後の補償・返金はこれと同じサービスでなければ実行しない */
    internal val identity: EconomyIdentity?
    private var nativeTransferCompleted = false
    internal var requireTaxPayment = false
    internal var insufficientFunds = false
        private set

    val actualAmount: Double

    val tax: Double

    private var debit = amount
    private var credit = 0.0
    private var taxPayment = 0.0

    val taxer: Trader? = taxAccount

    @get:JvmName("isAllowLoan")
    val allowLoan: Boolean = allowLoan

    @get:JvmName("isTryingFixBalanceInsufficient")
    val tryingFixBalanceInsufficient: Boolean

    @Volatile
    var steps: TransactionSteps = TransactionSteps.WAIT
        private set

    @get:JvmName("isWithdrawalRefunded")
    var withdrawalRefunded = false
        private set

    @get:JvmName("isDepositReclaimed")
    var depositReclaimed = false
        private set

    @get:JvmName("isTaxDeposited")
    var taxDeposited = false
        private set

    @get:JvmName("isTaxReclaimed")
    var taxReclaimed = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    internal var outcomeUnknown = false
        private set

    internal val hasUnreconciledFailure: Boolean
        get() = outcomeUnknown || (steps == TransactionSteps.DEPOSIT && from != null && !withdrawalRefunded) ||
            (requireTaxPayment && steps == TransactionSteps.TAX &&
                ((from != null && !withdrawalRefunded) || (depositNeedsReclaim() && !depositReclaimed)))

    init {
        require(amount.isFinite() && amount >= 0) { "Transaction amount must be finite and non-negative" }
        require(taxModifier.isFinite() && taxModifier >= 0 && taxModifier < 1) { "Tax must be in [0, 1)" }
        this.core = core ?: requireNotNull(QuickShop.getInstance().economy) { "No economy core is available" }
        vaultProvider = (this.core as? Economy_Vault)?.currentBinding()
        identity = vaultProvider?.let { EconomyIdentity.of(this.core as Economy_Vault, it) }
            ?: EconomyIdentity.of(this.core)
        //Calc total money and apply tax
        actualAmount = if (taxModifier.toRawBits() != 0.0.toRawBits()) {
            CalculateUtil.multiply(CalculateUtil.subtract(1.0, taxModifier), amount)
        } else {
            amount
        }
        tax = CalculateUtil.subtract(amount, actualAmount) //Calc total tax
        credit = actualAmount
        taxPayment = tax
        if (from == null && to == null) {
            lastError = "From and To cannot be null in same time."
            throw IllegalArgumentException("From and To cannot be null in same time.")
        }
        //For passing Test
        @Suppress("SENSELESS_COMPARISON")
        tryingFixBalanceInsufficient = QuickShop.getInstance() != null &&
            QuickShop.getInstance().config.getBoolean("trying-fix-banlance-insuffient")
        if (tryingFixBalanceInsufficient && amount != 0.0) {
            //Fetch some stupid plugin caching
            refreshProviderCache()
        }
    }

    private fun refreshProviderCache() {
        from?.let { core.getBalance(it, world, currency) }
        to?.let { core.getBalance(it, world, currency) }
    }

    /**
     * Commit the transaction by the Fail-Safe way
     * Automatic rollback when commit failed
     *
     * @return The transaction success.
     */
    @Synchronized
    open fun failSafeCommit(): Boolean {
        if (steps != TransactionSteps.WAIT) {
            return false
        }
        Util.debugLog("Transaction begin: FailSafe Commit --> $from => $to; Amount: $amount, EconomyCore: ${core.name}")
        val result = commit()
        if (!result && !outcomeUnknown) {
            rollback(steps != TransactionSteps.TAX)
        }
        return result
    }

    /**
     * Commit the transaction
     *
     * @return The transaction success.
     */
    open fun commit(): Boolean = commit(object : TransactionCallback {
        override fun onSuccess(economyTransaction: EconomyTransaction) {
            if (tryingFixBalanceInsufficient && amount != 0.0) {
                //Fetch some stupid plugin caching
                refreshProviderCache()
            }
        }
    })

    /**
     * Commit the transaction with callback
     *
     * @param callback The result callback
     * @return The transaction success.
     */
    @Synchronized
    open fun commit(callback: TransactionCallback): Boolean {
        if (steps != TransactionSteps.WAIT) {
            return false
        }
        Util.debugLog("Transaction begin: Regular Commit --> $from => $to; Amount: $amount Total(include tax): $actualAmount Tax: $tax, EconomyCore: ${core.name}")
        steps = TransactionSteps.CHECK
        if (!representable()) {
            lastError = "The amount $amount exceeds the precision the economy can represent."
            return false
        }
        if (!callback.onCommit(this)) {
            lastError = "Plugin cancelled this transaction."
            return false
        }
        // QuickShop 内部の取引は EconomyDispatcher の直列キュー上でここに来るので、残高確認から入出金までの間に
        // QuickShop の別の取引が割り込むことはない。キュー外（外部アドオン）から同期的に呼ばれた場合は
        // 呼び出し元のスレッドでそのまま実行し、プロバイダーのスレッド安全性はその呼び出し元の責任とする。
        val outcome = commitLocked()
        when (outcome) {
            CommitOutcome.FAILED -> {
                callback.onFailed(this)
                return false
            }
            CommitOutcome.TAX_FAILED -> callback.onTaxFailed(this)
            CommitOutcome.SUCCESS -> Unit
        }
        steps = TransactionSteps.DONE
        callback.onSuccess(this)
        return true
    }

    private fun commitLocked(): CommitOutcome {
        if (amount == 0.0) return CommitOutcome.SUCCESS
        var taxFailed = false
        try {
            checkVaultProvider()
            if (requireTaxPayment) roundPayments()
            if (debit == 0.0) {
                lastError = "Transaction amount is below the economy provider's minimum unit"
                return CommitOutcome.FAILED
            }
            if (from != null && !allowLoan) {
                val balance = core.getBalance(from, world, currency)
                if (!balance.isFinite() || balance < debit) {
                    insufficientFunds = true
                    lastError = "Source account has insufficient or invalid balance"
                    return CommitOutcome.FAILED
                }
            }
            if (requireTaxPayment && !checkDestinations()) return CommitOutcome.FAILED
            steps = TransactionSteps.WITHDRAW
            if (core is Economy_Vault && from != null && to != null && from != to && !allowLoan && taxPayment == 0.0) {
                val transfer = core.transfer(from, to, debit)
                if (transfer != null) {
                    nativeTransferCompleted = transfer.succeeded
                    lastError = transfer.error
                    return if (transfer.succeeded) CommitOutcome.SUCCESS else CommitOutcome.FAILED
                }
            }
            if (from != null && !core.withdraw(from, debit, world, currency)) {
                lastError = "Failed to withdraw $debit from player $from account. LastError: ${core.lastError}"
                return CommitOutcome.FAILED
            }
            steps = TransactionSteps.DEPOSIT
            if (to != null && credit > 0.0 && !core.deposit(to, credit, world, currency)) {
                lastError = "Failed to deposit $credit to player $to account. LastError: ${core.lastError}"
                return CommitOutcome.FAILED
            }
            steps = TransactionSteps.TAX
            if (taxPayment > 0 && taxer != null) {
                taxDeposited = core.deposit(taxer, taxPayment, world, currency)
                if (!taxDeposited) {
                    lastError = "Failed to deposit tax account: $taxPayment. LastError: ${core.lastError}"
                    if (requireTaxPayment) return CommitOutcome.FAILED
                    taxFailed = true
                }
            }
        } catch (failure: RuntimeException) {
            // 残高変更中に例外が返った場合、その呼び出しが反映されたかは確定できない。
            outcomeUnknown = steps != TransactionSteps.CHECK
            lastError = "Economy provider threw an exception at step $steps: $failure"
            plugin.logger.log(
                Level.SEVERE,
                "Economy provider ${core.name} threw an exception during a transaction at step $steps; the result of that step is unknown. ${describe()}",
                failure
            )
            return CommitOutcome.FAILED
        }
        return if (taxFailed) CommitOutcome.TAX_FAILED else CommitOutcome.SUCCESS
    }

    /**
     * 金額を経済サービスの精度で正確に表せるか。小数桁数を公開するサービスはその桁、それ以外は 2 桁で判定し、
     * 倍精度で 1 単位未満を表せなくなる金額（2^53 / 10^桁）を拒否する。丸め方は変えない。
     */
    private fun representable(): Boolean {
        val digits = ((core as? Economy_Vault)?.fractionalDigits() ?: DEFAULT_FRACTIONAL_DIGITS).coerceIn(0, 8)
        return amount <= MAX_EXACT_INTEGER / Math.pow(10.0, digits.toDouble())
    }

    /** 取引記録に保存する決済の内容。復旧時に、どの経済サービスのどの口座へいくら動いたかを照合する */
    internal fun toJournal(): com.google.gson.JsonObject = com.google.gson.JsonObject().apply {
        addProperty("from", from?.toString())
        addProperty("to", to?.toString())
        addProperty("taxAccount", taxer?.uniqueId?.toString())
        addProperty("taxAccountName", taxer?.name)
        addProperty("amount", amount)
        addProperty("debit", debit)
        addProperty("credit", credit)
        addProperty("taxPayment", taxPayment)
        addProperty("taxDeposited", taxDeposited)
        addProperty("world", world.name)
        addProperty("currency", currency)
        identity?.let { add("economy", it.toJson()) }
    }

    private fun roundPayments() {
        val digits = (core as? Economy_Vault)?.fractionalDigits() ?: return
        // 各口座で独立に丸めると支払総額と入金の合計が一致しない。税を丸めて差額を受取額にする。
        val gross = BigDecimal.valueOf(amount).setScale(digits, RoundingMode.HALF_UP)
        val levy = BigDecimal.valueOf(tax).setScale(digits, RoundingMode.HALF_UP).min(gross)
        debit = gross.toDouble()
        credit = gross.subtract(levy).toDouble()
        taxPayment = levy.toDouble()
    }

    private fun checkDestinations(): Boolean {
        val vault = core as? Economy_Vault ?: return true
        val taxAccount = taxer?.uniqueId
        val checks = mutableMapOf<UUID, Double>()
        if (to != null && to != from && credit > 0.0) checks[to] = credit
        if (taxAccount != null && taxAccount != from && taxPayment > 0.0) {
            checks[taxAccount] = (checks[taxAccount] ?: 0.0) + taxPayment
        }
        for ((account, value) in checks) {
            if (vault.canDeposit(account, value) == false) {
                lastError = "Destination account cannot receive $value: $account"
                return false
            }
        }
        return true
    }

    /**
     * Rolling back the transaction
     *
     * @param continueWhenFailed Continue when some parts of the rollback fails.
     * @return A list contains all steps executed. If "continueWhenFailed" is false, it only contains all success steps before hit the error. Else all.
     */
    @Synchronized
    open fun rollback(continueWhenFailed: Boolean): MutableList<RollbackSteps> {
        val rollbackSteps = ArrayList<RollbackSteps>(3)
        if (debit == 0.0 || outcomeUnknown || steps == TransactionSteps.WAIT || steps == TransactionSteps.CHECK || steps == TransactionSteps.WITHDRAW) {
            return rollbackSteps
        }
        rollbackLocked(continueWhenFailed, rollbackSteps)
        val failedSteps = ArrayList<String>(3)
        if (taxDeposited && !taxReclaimed) {
            failedSteps.add("reclaim tax $tax from ${taxer?.uniqueId}")
        }
        if (depositNeedsReclaim() && !depositReclaimed) {
            failedSteps.add("reclaim deposit $actualAmount from $to")
        }
        if (from != null && !withdrawalRefunded) {
            failedSteps.add("refund withdrawal $amount to $from")
        }
        if (failedSteps.isNotEmpty()) {
            // 補償に失敗した取引は残高の不整合として残るため、管理者が手動で照合できる情報を記録する。
            plugin.logger.severe("Economy rollback incomplete, manual correction required. Failed: $failedSteps. ${describe()}")
        }
        return rollbackSteps
    }

    private fun depositNeedsReclaim(): Boolean =
        (steps == TransactionSteps.TAX || steps == TransactionSteps.DONE) && to != null && credit > 0.0

    private fun rollbackLocked(continueWhenFailed: Boolean, rollbackSteps: MutableList<RollbackSteps>) {
        if (nativeTransferCompleted) {
            if (!withdrawalRefunded && compensate("reverse native transfer") {
                    requireNotNull((core as Economy_Vault).transfer(requireNotNull(to), requireNotNull(from), debit)).succeeded
                }) {
                withdrawalRefunded = true
                depositReclaimed = true
                rollbackSteps.add(RollbackSteps.ROLLBACK_DONE)
            }
            return
        }
        val taxAccount = taxer
        if (taxDeposited && !taxReclaimed && taxAccount != null) {
            taxReclaimed = compensate("reclaim tax") { core.withdraw(taxAccount, taxPayment, world, currency) }
            rollbackSteps.add(RollbackSteps.ROLLBACK_TAX)
            if (outcomeUnknown || (!taxReclaimed && !continueWhenFailed)) {
                return
            }
        }
        if (depositNeedsReclaim() && to != null && !depositReclaimed) {
            depositReclaimed = compensate("reclaim deposit") { core.withdraw(to, credit, world, currency) }
            rollbackSteps.add(RollbackSteps.ROLLBACK_DEPOSIT)
            if (outcomeUnknown || (!depositReclaimed && !continueWhenFailed)) {
                return
            }
        }
        if (from != null && !withdrawalRefunded) {
            withdrawalRefunded = compensate("refund withdrawal") { core.deposit(from, debit, world, currency) }
            rollbackSteps.add(RollbackSteps.ROLLBACK_WITHDRAW)
            if (outcomeUnknown || (!withdrawalRefunded && !continueWhenFailed)) {
                return
            }
        }
        rollbackSteps.add(RollbackSteps.ROLLBACK_DONE)
    }

    private inline fun compensate(description: String, action: () -> Boolean): Boolean = try {
        checkVaultProvider()
        action()
    } catch (failure: RuntimeException) {
        outcomeUnknown = true
        plugin.logger.log(
            Level.SEVERE,
            "Economy provider ${core.name} threw an exception while trying to $description. ${describe()}",
            failure
        )
        false
    }

    private fun checkVaultProvider() {
        val vault = core as? Economy_Vault ?: return
        vault.requireTransactionThread(requireNotNull(vaultProvider) { "This transaction has no original Vault provider" })
    }

    /**
     * 管理者が残高を照合するための取引内容。
     */
    private fun describe(): String =
        "Transaction: from=$from, to=$to, amount=$amount, actualAmount=$actualAmount, tax=$tax, taxAccount=${taxer?.uniqueId}" +
            ", world=${world.name}, currency=$currency, step=$steps, economy=${core.name}"

    @Synchronized
    open fun compensateCompletedTransaction(): Boolean {
        if (steps != TransactionSteps.DONE) {
            return false
        }
        if (debit == 0.0) return true
        // 受け取り側（税・入金先）から取り戻せなかったら、支払った側へは返さずに止める。
        // 続けて返金すると、受け取り側が既に使った分だけ通貨が増える（取り消しの失敗を通貨の複製にしない）。
        // 止めた時点の状態は withdrawalRefunded などで分かり、呼び出し側は支払った側に品物を渡す。
        rollback(false)
        return (from == null || withdrawalRefunded) && (!depositNeedsReclaim() || depositReclaimed) && (!taxDeposited || taxReclaimed)
    }

    /**
     * [failSafeCommit] を QuickShop の経済キューで実行する（呼び出しスレッドを止めない）。
     *
     * 結果はプロバイダーの契約に対応するスレッドで完了する。
     * ブロックやエンティティに触れる続きの処理は、呼び出し側が所有スレッドへスケジュールし直すこと。
     * キューが停止していれば実行せずに例外で完了する。
     */
    open fun failSafeCommitAsync(): CompletableFuture<Boolean> =
        plugin.economyDispatcher.submit(core, "fail-safe commit ${describe()}") { failSafeCommit() }

    /**
     * [commit] を QuickShop の経済キューで実行する。スレッドの扱いは [failSafeCommitAsync] と同じ。
     */
    open fun commitAsync(): CompletableFuture<Boolean> =
        plugin.economyDispatcher.submit(core, "commit ${describe()}") { commit() }

    /**
     * [compensateCompletedTransaction] を QuickShop の経済キューで実行する。スレッドの扱いは [failSafeCommitAsync] と同じ。
     */
    open fun compensateCompletedTransactionAsync(): CompletableFuture<Boolean> =
        plugin.economyDispatcher.submit(core, "compensate ${describe()}") { compensateCompletedTransaction() }

    private enum class CommitOutcome {
        SUCCESS,
        TAX_FAILED,
        FAILED
    }

    enum class RollbackSteps {
        ROLLBACK_WITHDRAW,
        ROLLBACK_DEPOSIT,
        ROLLBACK_TAX,
        ROLLBACK_DONE
    }

    enum class TransactionSteps {
        WAIT,
        CHECK,
        WITHDRAW,
        DEPOSIT,
        TAX,
        DONE
    }

    interface TransactionCallback {
        /**
         * Calling while Transaction commit
         *
         * @param economyTransaction Transaction
         * @return Does commit event has been cancelled
         */
        fun onCommit(economyTransaction: EconomyTransaction): Boolean =
            !Util.fireCancellableEvent(EconomyCommitEvent(economyTransaction))

        /**
         * Calling while Transaction commit successfully
         *
         * @param economyTransaction Transaction
         */
        fun onSuccess(economyTransaction: EconomyTransaction) {
            Util.debugLog("Transaction succeed.")
            log(true, economyTransaction)
        }

        /**
         * Calling while Transaction commit failed
         * Use EconomyTransaction#getLastError() to getting reason
         * Use EconomyTransaction#getSteps() to getting the fail step
         *
         * @param economyTransaction Transaction
         */
        fun onFailed(economyTransaction: EconomyTransaction) {
            Util.debugLog("Transaction failed: ${economyTransaction.lastError}.")
            log(false, economyTransaction)
        }

        /**
         * Calling while Tax processing failed
         * Use EconomyTransaction#getLastError() to getting reason
         * Use EconomyTransaction#getSteps() to getting the fail step
         *
         * @param economyTransaction Transaction
         */
        fun onTaxFailed(economyTransaction: EconomyTransaction) {
            Util.debugLog("Tax Transaction failed: ${economyTransaction.lastError}.")
            log(false, economyTransaction)
        }

        private fun log(success: Boolean, transaction: EconomyTransaction) {
            QuickShop.getInstance().logEvent(
                EconomyTransactionLog(
                    success, transaction.from, transaction.to, transaction.currency, transaction.tax,
                    transaction.taxer?.uniqueId ?: Util.getNilUniqueId(), transaction.amount, transaction.lastError
                )
            )
        }
    }

    /**
     * Lombok の @Builder と同じ API を保つビルダー（外部アドオン互換のため維持）。
     */
    class EconomyTransactionBuilder {
        private var from: UUID? = null
        private var to: UUID? = null
        private var amount = 0.0
        private var taxModifier = 0.0
        private var taxAccount: Trader? = null
        private var core: EconomyCore? = null
        private var allowLoan = false
        private var world: World? = null
        private var currency: String? = null

        fun from(from: UUID?): EconomyTransactionBuilder = apply { this.from = from }

        fun to(to: UUID?): EconomyTransactionBuilder = apply { this.to = to }

        fun amount(amount: Double): EconomyTransactionBuilder = apply { this.amount = amount }

        fun taxModifier(taxModifier: Double): EconomyTransactionBuilder = apply { this.taxModifier = taxModifier }

        fun taxAccount(taxAccount: Trader?): EconomyTransactionBuilder = apply { this.taxAccount = taxAccount }

        fun core(core: EconomyCore?): EconomyTransactionBuilder = apply { this.core = core }

        fun allowLoan(allowLoan: Boolean): EconomyTransactionBuilder = apply { this.allowLoan = allowLoan }

        fun world(world: World?): EconomyTransactionBuilder = apply { this.world = world }

        fun currency(currency: String?): EconomyTransactionBuilder = apply { this.currency = currency }

        fun build(): EconomyTransaction = EconomyTransaction(
            from, to, amount, taxModifier, taxAccount, core, allowLoan,
            requireNotNull(world) { "Transaction world must be set" }, currency
        )

        override fun toString(): String =
            "EconomyTransaction.EconomyTransactionBuilder(from=$from, to=$to, amount=$amount, taxModifier=$taxModifier, " +
                "taxAccount=$taxAccount, core=$core, allowLoan=$allowLoan, world=$world, currency=$currency)"
    }

    companion object {
        /** 倍精度で連続して表せる最大の整数（2^53） */
        private const val MAX_EXACT_INTEGER = 9007199254740992.0
        private const val DEFAULT_FRACTIONAL_DIGITS = 2

        @JvmStatic
        fun builder(): EconomyTransactionBuilder = EconomyTransactionBuilder()
    }
}
