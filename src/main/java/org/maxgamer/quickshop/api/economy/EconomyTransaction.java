/*
 * This file is a part of project QuickShop, the name is EconomyTransaction.java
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

package org.maxgamer.quickshop.api.economy;

import lombok.Builder;
import lombok.Getter;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.event.EconomyCommitEvent;
import org.maxgamer.quickshop.economy.EconomyLock;
import org.maxgamer.quickshop.economy.Trader;
import org.maxgamer.quickshop.util.CalculateUtil;
import org.maxgamer.quickshop.util.JsonUtil;
import org.maxgamer.quickshop.util.Util;
import org.maxgamer.quickshop.util.logging.container.EconomyTransactionLog;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

@Getter
public class EconomyTransaction {
    @Nullable
    private final UUID from;
    @Nullable
    private final UUID to;
    private final double amount;
    @NotNull
    @JsonUtil.Hidden
    private final EconomyCore core;
    private final double actualAmount;
    private final double tax;
    @Nullable
    private final Trader taxer;
    private final boolean allowLoan;
    private final boolean tryingFixBalanceInsufficient;
    @Getter
    private final World world;
    @Getter
    @Nullable
    private final String currency;
    @JsonUtil.Hidden
    private final QuickShop plugin = QuickShop.getInstance();
    @Getter
    private volatile TransactionSteps steps;
    private boolean withdrawalRefunded;
    private boolean depositReclaimed;
    private boolean taxDeposited;
    private boolean taxReclaimed;
    @Nullable
    @Getter
    private volatile String lastError = null;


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

    @Builder
    public EconomyTransaction(@Nullable UUID from, @Nullable UUID to, double amount, double taxModifier, @Nullable Trader taxAccount, EconomyCore core, boolean allowLoan, @NotNull World world, @Nullable String currency) {
        if (!Double.isFinite(amount) || amount < 0) {
            throw new IllegalArgumentException("Transaction amount must be finite and non-negative");
        }
        if (!Double.isFinite(taxModifier) || taxModifier < 0 || taxModifier >= 1) {
            throw new IllegalArgumentException("Tax must be in [0, 1)");
        }
        this.from = from;
        this.to = to;
        this.core = core == null ? QuickShop.getInstance().getEconomy() : core;
        this.amount = amount;
        this.steps = TransactionSteps.WAIT;
        this.taxer = taxAccount;
        this.allowLoan = allowLoan;
        this.world = world;
        this.currency = currency;

        if (Double.doubleToLongBits(taxModifier) != Double.doubleToLongBits(0.0d)) { //Calc total money and apply tax
            this.actualAmount = CalculateUtil.multiply(CalculateUtil.subtract(1, taxModifier), amount);
        } else {
            this.actualAmount = amount;
        }
        this.tax = CalculateUtil.subtract(amount, actualAmount); //Calc total tax
        if (from == null && to == null) {
            lastError = "From and To cannot be null in same time.";
            throw new IllegalArgumentException("From and To cannot be null in same time.");
        }
        //For passing Test
        //noinspection ConstantConditions
        if (QuickShop.getInstance() != null) {
            this.tryingFixBalanceInsufficient = QuickShop.getInstance().getConfig().getBoolean("trying-fix-banlance-insuffient");
        } else {
            this.tryingFixBalanceInsufficient = false;
        }
        if (tryingFixBalanceInsufficient) {
            //Fetch some stupid plugin caching
            if (from != null) {
                this.core.getBalance(from, world, currency);
            }
            if (to != null) {
                this.core.getBalance(to, world, currency);
            }
        }
    }

    /**
     * Commit the transaction by the Fail-Safe way
     * Automatic rollback when commit failed
     *
     * @return The transaction success.
     */
    public synchronized boolean failSafeCommit() {
        if (steps != TransactionSteps.WAIT) {
            return false;
        }
        Util.debugLog("Transaction begin: FailSafe Commit --> " + from + " => " + to + "; Amount: " + amount + ", EconomyCore: " + core.getName());
        boolean result = commit();
        if (!result) {
            rollback(true);
        }
        return result;
    }

    /**
     * Commit the transaction
     *
     * @return The transaction success.
     */
    public boolean commit() {
        return this.commit(new TransactionCallback() {
            @Override
            public void onSuccess(@NotNull EconomyTransaction economyTransaction) {
                if (tryingFixBalanceInsufficient) {
                    //Fetch some stupid plugin caching
                    if (from != null) {
                        core.getBalance(from, world, currency);
                    }
                    if (to != null) {
                        core.getBalance(to, world, currency);
                    }
                }
            }
        });
    }

    /**
     * Commit the transaction with callback
     *
     * @param callback The result callback
     * @return The transaction success.
     */
    public synchronized boolean commit(@NotNull TransactionCallback callback) {
        if (steps != TransactionSteps.WAIT) {
            return false;
        }
        Util.debugLog("Transaction begin: Regular Commit --> " + from + " => " + to + "; Amount: " + amount + " Total(include tax): " + actualAmount + " Tax: " + tax + ", EconomyCore: " + core.getName());
        steps = TransactionSteps.CHECK;
        if (!callback.onCommit(this)) {
            this.lastError = "Plugin cancelled this transaction.";
            return false;
        }
        // 残高確認から入出金までを直列化し、別スレッドの取引が間に割り込まないようにする。
        // 外部経済プロバイダーのスレッド安全性は仮定しない。コールバックはロックを放してから呼ぶ。
        CommitOutcome outcome = EconomyLock.withLock(this::commitLocked, () -> {
            this.lastError = "Timed out waiting for other economy transactions to finish.";
            return CommitOutcome.FAILED;
        });
        switch (outcome) {
            case FAILED:
                callback.onFailed(this);
                return false;
            case TAX_FAILED:
                callback.onTaxFailed(this);
                break;
            default:
                break;
        }
        steps = TransactionSteps.DONE;
        callback.onSuccess(this);
        return true;
    }

    private enum CommitOutcome {
        SUCCESS,
        TAX_FAILED,
        FAILED
    }

    private CommitOutcome commitLocked() {
        boolean taxFailed = false;
        try {
            if (from != null && !allowLoan) {
                double balance = core.getBalance(from, world, currency);
                if (!Double.isFinite(balance) || balance < amount) {
                    this.lastError = "Source account has insufficient or invalid balance";
                    return CommitOutcome.FAILED;
                }
            }
            steps = TransactionSteps.WITHDRAW;
            if (from != null && !core.withdraw(from, amount, world, currency)) {
                this.lastError = "Failed to withdraw " + amount + " from player " + from + " account. LastError: " + core.getLastError();
                return CommitOutcome.FAILED;
            }
            steps = TransactionSteps.DEPOSIT;
            if (to != null && !core.deposit(to, actualAmount, world, currency)) {
                this.lastError = "Failed to deposit " + actualAmount + " to player " + to + " account. LastError: " + core.getLastError();
                return CommitOutcome.FAILED;
            }
            steps = TransactionSteps.TAX;
            if (tax > 0 && taxer != null) {
                taxDeposited = core.deposit(taxer, tax, world, currency);
                if (!taxDeposited) {
                    this.lastError = "Failed to deposit tax account: " + tax + ". LastError: " + core.getLastError();
                    taxFailed = true;
                }
            }
        } catch (RuntimeException failure) {
            // プロバイダーの例外は失敗として扱う（戻り値 false と同じ扱いで、ロールバックは呼び出し側が行う）。
            // 例外を投げた操作が実際に反映されたかは分からないため、管理者が照合できるよう詳細を残す。
            this.lastError = "Economy provider threw an exception at step " + steps + ": " + failure;
            plugin.getLogger().log(Level.SEVERE, "Economy provider " + core.getName() + " threw an exception during a transaction at step "
                    + steps + "; the result of that step is unknown. " + describe(), failure);
            return CommitOutcome.FAILED;
        }
        return taxFailed ? CommitOutcome.TAX_FAILED : CommitOutcome.SUCCESS;
    }

    /**
     * Rolling back the transaction
     *
     * @param continueWhenFailed Continue when some parts of the rollback fails.
     * @return A list contains all steps executed. If "continueWhenFailed" is false, it only contains all success steps before hit the error. Else all.
     */
    @SuppressWarnings("UnusedReturnValue")
    @NotNull
    public synchronized List<RollbackSteps> rollback(boolean continueWhenFailed) {
        List<RollbackSteps> rollbackSteps = new ArrayList<>(3);
        if (steps == TransactionSteps.WAIT || steps == TransactionSteps.CHECK || steps == TransactionSteps.WITHDRAW) {
            return rollbackSteps;
        }
        boolean locked = EconomyLock.withLock(() -> {
            rollbackLocked(continueWhenFailed, rollbackSteps);
            return true;
        }, () -> false);
        if (!locked) {
            plugin.getLogger().severe("Economy rollback could not start because other economy transactions did not finish in time. " + describe());
            return rollbackSteps;
        }
        List<String> failedSteps = new ArrayList<>(3);
        if (taxDeposited && !taxReclaimed) {
            failedSteps.add("reclaim tax " + tax + " from " + (taxer == null ? null : taxer.getUniqueId()));
        }
        if ((steps == TransactionSteps.TAX || steps == TransactionSteps.DONE) && to != null && !depositReclaimed) {
            failedSteps.add("reclaim deposit " + actualAmount + " from " + to);
        }
        if (from != null && !withdrawalRefunded) {
            failedSteps.add("refund withdrawal " + amount + " to " + from);
        }
        if (!failedSteps.isEmpty()) {
            // 補償に失敗した取引は残高の不整合として残るため、管理者が手動で照合できる情報を記録する。
            plugin.getLogger().severe("Economy rollback incomplete, manual correction required. Failed: " + failedSteps + ". " + describe());
        }
        return rollbackSteps;
    }

    private void rollbackLocked(boolean continueWhenFailed, List<RollbackSteps> rollbackSteps) {
        if (taxDeposited && !taxReclaimed) {
            taxReclaimed = compensate(() -> core.withdraw(taxer, tax, world, currency), "reclaim tax");
            rollbackSteps.add(RollbackSteps.ROLLBACK_TAX);
            if (!taxReclaimed && !continueWhenFailed) {
                return;
            }
        }
        if ((steps == TransactionSteps.TAX || steps == TransactionSteps.DONE) && to != null && !depositReclaimed) {
            depositReclaimed = compensate(() -> core.withdraw(to, actualAmount, world, currency), "reclaim deposit");
            rollbackSteps.add(RollbackSteps.ROLLBACK_DEPOSIT);
            if (!depositReclaimed && !continueWhenFailed) {
                return;
            }
        }
        if (from != null && !withdrawalRefunded) {
            withdrawalRefunded = compensate(() -> core.deposit(from, amount, world, currency), "refund withdrawal");
            rollbackSteps.add(RollbackSteps.ROLLBACK_WITHDRAW);
            if (!withdrawalRefunded && !continueWhenFailed) {
                return;
            }
        }
        rollbackSteps.add(RollbackSteps.ROLLBACK_DONE);
    }

    private boolean compensate(java.util.function.BooleanSupplier action, String description) {
        try {
            return action.getAsBoolean();
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "Economy provider " + core.getName() + " threw an exception while trying to " + description + ". " + describe(), failure);
            return false;
        }
    }

    /**
     * 管理者が残高を照合するための取引内容。
     */
    private String describe() {
        return "Transaction: from=" + from + ", to=" + to + ", amount=" + amount + ", actualAmount=" + actualAmount
                + ", tax=" + tax + ", taxAccount=" + (taxer == null ? null : taxer.getUniqueId())
                + ", world=" + (world == null ? null : world.getName()) + ", currency=" + currency + ", step=" + steps
                + ", economy=" + core.getName();
    }

    public synchronized boolean compensateCompletedTransaction() {
        if (steps != TransactionSteps.DONE) {
            return false;
        }
        rollback(true);
        return (from == null || withdrawalRefunded) && (to == null || depositReclaimed) && (!taxDeposited || taxReclaimed);
    }

    private enum RollbackSteps {
        ROLLBACK_WITHDRAW,
        ROLLBACK_DEPOSIT,
        ROLLBACK_TAX,
        ROLLBACK_DONE
    }

    public enum TransactionSteps {
        WAIT,
        CHECK,
        WITHDRAW,
        DEPOSIT,
        TAX,
        DONE
    }

    public interface TransactionCallback {
        /**
         * Calling while Transaction commit
         *
         * @param economyTransaction Transaction
         * @return Does commit event has been cancelled
         */
        default boolean onCommit(@NotNull EconomyTransaction economyTransaction) {
            return !Util.fireCancellableEvent(new EconomyCommitEvent(economyTransaction));
        }

        /**
         * Calling while Transaction commit successfully
         *
         * @param economyTransaction Transaction
         */
        default void onSuccess(@NotNull EconomyTransaction economyTransaction) {
            Util.debugLog("Transaction succeed.");
            QuickShop.getInstance().logEvent(new EconomyTransactionLog(true, economyTransaction.getFrom(), economyTransaction.getTo(), economyTransaction.getCurrency(), economyTransaction.getTax(), economyTransaction.getTaxer() == null ? Util.getNilUniqueId() : economyTransaction.getTaxer().getUniqueId(), economyTransaction.getAmount(), economyTransaction.getLastError()));
        }

        /**
         * Calling while Transaction commit failed
         * Use EconomyTransaction#getLastError() to getting reason
         * Use EconomyTransaction#getSteps() to getting the fail step
         *
         * @param economyTransaction Transaction
         */
        default void onFailed(@NotNull EconomyTransaction economyTransaction) {
            Util.debugLog("Transaction failed: " + economyTransaction.getLastError() + ".");
            QuickShop.getInstance().logEvent(new EconomyTransactionLog(false, economyTransaction.getFrom(), economyTransaction.getTo(), economyTransaction.getCurrency(), economyTransaction.getTax(), economyTransaction.getTaxer() == null ? Util.getNilUniqueId() : economyTransaction.getTaxer().getUniqueId(), economyTransaction.getAmount(), economyTransaction.getLastError()));
        }

        /**
         * Calling while Tax processing failed
         * Use EconomyTransaction#getLastError() to getting reason
         * Use EconomyTransaction#getSteps() to getting the fail step
         *
         * @param economyTransaction Transaction
         */
        default void onTaxFailed(@NotNull EconomyTransaction economyTransaction) {
            Util.debugLog("Tax Transaction failed: " + economyTransaction.getLastError() + ".");
            QuickShop.getInstance().logEvent(new EconomyTransactionLog(false, economyTransaction.getFrom(), economyTransaction.getTo(), economyTransaction.getCurrency(), economyTransaction.getTax(), economyTransaction.getTaxer() == null ? Util.getNilUniqueId() : economyTransaction.getTaxer().getUniqueId(), economyTransaction.getAmount(), economyTransaction.getLastError()));
        }

    }

}
