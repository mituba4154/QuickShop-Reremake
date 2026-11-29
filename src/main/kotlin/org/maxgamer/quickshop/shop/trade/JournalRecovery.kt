/*
 * This file is a part of project QuickShop, the name is JournalRecovery.kt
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

package org.maxgamer.quickshop.shop.trade

import com.google.gson.JsonObject
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.EconomyCore
import org.maxgamer.quickshop.economy.EconomyIdentity
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

/**
 * 起動時に見つかった未完了の記録の区分（指示書の 7 区分）。
 */
enum class RecoveryCategory {
    /** 副作用（品物の取り出し・決済）が起きていないと確定している。安全に閉じる */
    NO_SIDE_EFFECT,

    /** QuickShop が行うべき入出金の内容と未実行が確定している。自動で実行する */
    AUTO_RECOVERABLE,

    /** 決済の成否が分からない。管理者の照合を待つ */
    SETTLEMENT_UNKNOWN,

    /** 品物がワールド・プレイヤーデータに保存されたか分からない。管理者の照合を待つ */
    ITEMS_UNKNOWN,

    /** 記録された経済サービスが今は使えない、または別のサービスに変わっている。復旧を保留する */
    ECONOMY_UNAVAILABLE,

    /** 復旧・照合が済んでいる。再実行しない */
    DONE,

    /** 記録の内容が足りない・矛盾している（旧形式を含む）。管理者が確認する */
    INCONSISTENT
}

/**
 * 記録から導いた入出金の計画。口座・金額はすべて記録から取り、管理者が上書きすることはできない。
 *
 * 引き落としを先に、入金を最後に行う。途中で失敗したら、それまでの引き落としを元に戻す。
 * 戻しにも失敗した場合と、プロバイダーが例外を投げた場合は結果不明として記録し、再実行しない。
 */
class MoneyPlan(
    val tradeId: UUID,
    val purpose: String,
    val economy: EconomyIdentity,
    val worldName: String,
    val currency: String?,
    val steps: List<Step>
) {
    class Step(val withdraw: Boolean, val account: UUID, val amount: Double, val bestEffort: Boolean = false) {
        override fun toString(): String =
            "${if (withdraw) "withdraw" else "deposit"} $amount ${if (withdraw) "from" else "to"} $account" +
                if (bestEffort) " (up to the available balance)" else ""
    }

    /** 計画の内容が確認時と実行時で同じかを判定する指紋 */
    val fingerprint: String
        get() = listOf(tradeId, purpose, economy.stableKey, worldName, currency, steps.joinToString(";")).joinToString("|")

    fun describe(): String = buildString {
        appendLine("Trade $tradeId: $purpose")
        appendLine("Economy: $economy, world: $worldName, currency: ${currency ?: "default"}")
        steps.forEachIndexed { index, step -> appendLine("  ${index + 1}. $step") }
    }.trimEnd()
}

/** 入出金計画の実行結果 */
enum class MoneyOutcome {
    /** すべての手順が成功した */
    SUCCEEDED,

    /** 何も変更せずに失敗した（残高不足・拒否など）。同じ計画を後で再試行してよい */
    FAILED,

    /** 一部の手順の結果が分からない、または戻しに失敗した。再実行せず管理者が照合する */
    UNKNOWN
}

/**
 * 取引記録から、区分・管理者返金・自動復旧の計画を作る。I/O は行わず、判定だけを持つ。
 */
object JournalRecovery {
    private val TRADE_KINDS = setOf("PLAYER_BUYS", "PLAYER_SELLS")

    /** レビュー状態のうち「処理済み」として一覧から外すもの */
    val COMPLETED_REVIEW_STATES = setOf("ENQUEUED", "ACKNOWLEDGED", "REFUNDED", "AUTO_CLOSED", "AUTO_RECOVERED")

    /** 同じ取引に新しい入出金を始めてはいけないレビュー状態 */
    private val BLOCKING_REVIEW_STATES = setOf("PENDING", "REFUND_PENDING", "REFUNDED", "REFUND_UNKNOWN",
        "AUTO_RECOVERY_PENDING", "AUTO_RECOVERED", "AUTO_RECOVERY_UNKNOWN", "ENQUEUED")

    fun JsonObject.text(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString
    fun JsonObject.flag(key: String): Boolean? = get(key)?.takeUnless { it.isJsonNull }?.asBoolean
    private fun JsonObject.number(key: String): Double? = get(key)?.takeUnless { it.isJsonNull }?.asDouble
    private fun JsonObject.uuid(key: String): UUID? = text(key)?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    /** 管理者が経済サービスの記録で確認した決済結果（無ければ記録のまま） */
    private fun settlementOf(record: JsonObject, review: JsonObject?): String? =
        review?.text("settlementOverride") ?: record.text("settlement")

    /** 記録とレビュー状態から区分を決める。[currentEconomy] は現在使える経済サービス */
    fun classify(record: JsonObject, review: JsonObject?, currentEconomy: EconomyIdentity?): RecoveryCategory {
        val reviewState = review?.text("state") ?: if (review != null) "ACKNOWLEDGED" else null
        if (record.flag("resolved") == true || reviewState in COMPLETED_REVIEW_STATES) return RecoveryCategory.DONE
        if (reviewState in BLOCKING_REVIEW_STATES) {
            return if (reviewState == "REFUND_UNKNOWN" || reviewState == "AUTO_RECOVERY_UNKNOWN") {
                RecoveryCategory.SETTLEMENT_UNKNOWN
            } else {
                RecoveryCategory.INCONSISTENT
            }
        }
        val kind = record.text("kind") ?: return RecoveryCategory.INCONSISTENT
        val settlement = settlementOf(record, review)
        return when (kind) {
            in TRADE_KINDS -> classifyTrade(record, settlement)
            "SHOP_DELETION_REFUND", "SHOP_CREATION_FEE" -> {
                if (kind == "SHOP_CREATION_FEE" && settlement in setOf("PAYMENT_CONFIRMED", "SHOP_SAVED") && shopPresent(record)) {
                    // 徴収した作成費は、作成されたショップに使われた
                    RecoveryCategory.NO_SIDE_EFFECT
                } else if (settlement in setOf("UNKNOWN", "RECOVERY_REQUIRED", "PAYMENT_PENDING", "REFUND_PENDING")) {
                    RecoveryCategory.SETTLEMENT_UNKNOWN
                } else if (automaticPlan(record, review, currentEconomy) != null) {
                    RecoveryCategory.AUTO_RECOVERABLE
                } else if (recordedEconomy(record) != null && recordedEconomy(record)?.stableKey != currentEconomy?.stableKey) {
                    RecoveryCategory.ECONOMY_UNAVAILABLE
                } else {
                    RecoveryCategory.INCONSISTENT
                }
            }
            "ONGOING_FEE" -> if (settlement == "NOT_EXECUTED") RecoveryCategory.NO_SIDE_EFFECT else RecoveryCategory.SETTLEMENT_UNKNOWN
            else -> RecoveryCategory.INCONSISTENT
        }
    }

    private fun classifyTrade(record: JsonObject, settlement: String?): RecoveryCategory {
        val escrowOrigin = record.text("escrowOrigin") ?: "NONE"
        val nothingTaken = escrowOrigin == "NONE" && record.flag("escrowHeld") != true &&
            record.flag("itemsDelivered") != true && record.flag("pendingDeliveryIntent") != true
        if (settlement == "NOT_EXECUTED" && nothingTaken && record.text("compensation").let { it == null || it == "NONE" }) {
            return RecoveryCategory.NO_SIDE_EFFECT
        }
        if (settlement == "UNKNOWN" || settlement == "PENDING" || record.flag("economyOutcomeUnknown") == true) {
            return RecoveryCategory.SETTLEMENT_UNKNOWN
        }
        // 取り出し・受け渡しの途中で止まった品物は、ワールドの保存状態を確定できないので自動で配らない
        val itemsUnsettled = record.flag("escrowHeld") == true || record.flag("inventoryOutcomeUnknown") == true ||
            record.flag("pendingDeliveryIntent") == true || (escrowOrigin != "NONE" && record.flag("itemsDelivered") != true &&
            (record.text("goodsTo") ?: "NONE") == "NONE")
        if (itemsUnsettled) return RecoveryCategory.ITEMS_UNKNOWN
        // 品物の行き先は確定しているが、決済の取り消しが完了していないなど、決済の照合が必要
        return RecoveryCategory.SETTLEMENT_UNKNOWN
    }

    fun recordedEconomy(record: JsonObject): EconomyIdentity? =
        EconomyIdentity.fromJson(record.getAsJsonObject("payment")?.getAsJsonObject("economy"))
            ?: EconomyIdentity.fromJson(record.getAsJsonObject("economy"))

    /**
     * 起動時に自動で実行してよい入出金の計画。
     * - 削除返金: 未実行（NOT_EXECUTED）が確定し、その位置にショップが無い
     * - 作成費: 徴収が確定（PAYMENT_CONFIRMED）し、その位置に作成者のショップが無い
     * いずれも記録された経済サービスと現在のサービスが同じ場合だけ。
     */
    fun automaticPlan(record: JsonObject, review: JsonObject?, currentEconomy: EconomyIdentity?): MoneyPlan? {
        if (review != null) return null
        val recorded = recordedEconomy(record) ?: return null
        if (currentEconomy == null || recorded.stableKey != currentEconomy.stableKey) return null
        if (shopPresent(record)) return null
        return when (record.text("kind")) {
            "SHOP_DELETION_REFUND" -> if (record.text("settlement") == "NOT_EXECUTED") deletionRefundPlan(record, recorded) else null
            "SHOP_CREATION_FEE" -> if (record.text("settlement") == "PAYMENT_CONFIRMED") reversalPlan(record, recorded,
                "refund of a shop creation fee whose shop was not created") else null
            else -> null
        }
    }

    /**
     * 管理者返金の計画。支払った側が品物を受け取っていない、成功が確定した決済だけを戻す。
     * 計画を作れない場合は理由を返す。
     */
    fun refundPlan(record: JsonObject, review: JsonObject?, currentEconomy: EconomyIdentity?): Pair<MoneyPlan?, String?> {
        val id = record.uuid("id") ?: return null to "The record has no trade id."
        val reviewState = review?.text("state")
        if (record.flag("resolved") == true) return null to "Trade $id is already resolved."
        if (reviewState in BLOCKING_REVIEW_STATES || reviewState in COMPLETED_REVIEW_STATES || (review != null && reviewState == null)) {
            return null to "Trade $id already has a recorded resolution or recovery action ($reviewState). Inspect it before taking action."
        }
        val recorded = recordedEconomy(record)
            ?: return null to "Trade $id was recorded without its economy service (older record); refund it manually."
        if (currentEconomy == null) return null to "The economy service is not available now."
        if (recorded.stableKey != currentEconomy.stableKey) {
            return null to "Trade $id was settled by $recorded, but the current economy service is $currentEconomy."
        }
        val settlement = settlementOf(record, review)
        when (record.text("kind")) {
            in TRADE_KINDS -> {
                if (record.flag("economyOutcomeUnknown") == true && review?.text("settlementOverride") == null) {
                    return null to "The payment result of trade $id is unknown. Confirm it with the economy service first " +
                        "(quickshop tradestatus $id settlement <succeeded|failed> confirm)."
                }
                if (settlement != "SUCCEEDED") return null to "Trade $id has no confirmed successful payment ($settlement)."
                when (record.text("compensation")) {
                    "SUCCEEDED" -> return null to "The payment of trade $id was already reversed."
                    // 取り消しの途中で止まった記録は、口座がどこまで戻ったかを示さない
                    "PENDING" -> return null to "A reversal of trade $id was in progress when it was recorded. Check the balances " +
                        "with the economy service and use acknowledge after correcting them."
                }
                val payerSide = if (record.text("kind") == "PLAYER_BUYS") "TRADER" else "SHOP"
                val goodsTo = record.text("goodsTo") ?: return null to "Trade $id does not record where the items went (older record)."
                if (goodsTo == payerSide || (payerSide == "SHOP" && goodsTo == "CONSUMED")) {
                    return null to "The paying side of trade $id received the items; there is nothing to refund."
                }
                if (goodsTo == "NONE" && (record.flag("escrowHeld") == true || record.flag("inventoryOutcomeUnknown") == true ||
                        record.flag("pendingDeliveryIntent") == true)) {
                    return null to "The items of trade $id are still held or their state is unknown. Recover the items first."
                }
                if (review?.text("recipient") != null) {
                    return null to "Items of trade $id were already recovered by an administrator."
                }
                val plan = reversalPlan(record, recorded, "refund of trade $id to the paying side")
                    ?: return null to "Trade $id has no refundable payment."
                return plan to null
            }
            "SHOP_CREATION_FEE" -> {
                if (settlement !in setOf("PAYMENT_CONFIRMED", "SHOP_SAVED")) {
                    return null to "The creation fee of $id has no confirmed charge ($settlement)."
                }
                if (shopPresent(record)) return null to "A shop exists at the recorded location; the fee was used."
                return (reversalPlan(record, recorded, "refund of a shop creation fee") ?: return null to "No refundable fee.") to null
            }
            "SHOP_DELETION_REFUND" -> {
                if (settlement != "NOT_EXECUTED" && settlement != "FAILED") {
                    return null to "The deletion refund $id is not in a confirmed unpaid state ($settlement)."
                }
                if (shopPresent(record)) return null to "A shop exists again at the recorded location."
                return (deletionRefundPlan(record, recorded) ?: return null to "No refundable amount.") to null
            }
            else -> return null to "Records of kind ${record.text("kind")} cannot be refunded."
        }
    }

    /** 記録された決済（payment）を逆向きに戻す計画。受取側・税口座から回収し、支払った口座へ入金する */
    private fun reversalPlan(record: JsonObject, economy: EconomyIdentity, purpose: String): MoneyPlan? {
        val payment = record.getAsJsonObject("payment") ?: return null
        val id = record.uuid("id") ?: return null
        val world = payment.text("world") ?: record.text("world") ?: return null
        val payer = payment.uuid("from") ?: return null
        if (record.flag("withdrawalRefunded") == true) return null
        val steps = ArrayList<MoneyPlan.Step>()
        val credit = payment.number("credit") ?: 0.0
        val payee = payment.uuid("to")
        if (payee != null && credit > 0 && record.flag("depositReclaimed") != true) {
            steps += MoneyPlan.Step(true, payee, credit)
        }
        val taxPayment = payment.number("taxPayment") ?: 0.0
        val taxAccount = payment.uuid("taxAccount")
        if (payment.flag("taxDeposited") == true && taxAccount != null && taxPayment > 0 && record.flag("taxReclaimed") != true) {
            steps += MoneyPlan.Step(true, taxAccount, taxPayment)
        }
        val debit = payment.number("debit") ?: return null
        if (!debit.isFinite() || debit <= 0) return null
        steps += MoneyPlan.Step(false, payer, debit)
        return MoneyPlan(id, purpose, economy, world, payment.text("currency"), steps)
    }

    /** 未実行の削除返金を実行する計画。返金元口座は記録のとおり残高の範囲で使い、残りはサーバーが負担する（従来と同じ） */
    private fun deletionRefundPlan(record: JsonObject, economy: EconomyIdentity): MoneyPlan? {
        val id = record.uuid("id") ?: return null
        val owner = record.uuid("shopOwner") ?: return null
        val cost = record.number("total") ?: return null
        if (!cost.isFinite() || cost <= 0) return null
        val world = record.text("world") ?: return null
        val steps = ArrayList<MoneyPlan.Step>()
        record.uuid("fundingAccount")?.let { steps += MoneyPlan.Step(true, it, cost, bestEffort = true) }
        steps += MoneyPlan.Step(false, owner, cost)
        return MoneyPlan(id, "unpaid shop deletion refund", economy, world, record.text("currency"), steps)
    }

    /** 記録された位置に現在ショップがあるか（座標による登録済みショップの検索のみで、ブロックには触れない） */
    private fun shopPresent(record: JsonObject): Boolean {
        val world = record.text("world")?.let { Bukkit.getWorld(it) } ?: return true
        val x = record.get("x")?.asInt ?: return true
        val y = record.get("y")?.asInt ?: return true
        val z = record.get("z")?.asInt ?: return true
        return QuickShop.getInstance().shopManager.getShop(Location(world, x.toDouble(), y.toDouble(), z.toDouble()), true) != null
    }

    /**
     * 計画を QuickShop の経済キューで実行する。実行直前に経済サービスが記録と同じか確かめる。
     * 結果は経済キューのスレッドで完了する。
     */
    fun execute(plugin: QuickShop, plan: MoneyPlan): CompletableFuture<Pair<MoneyOutcome, String>> {
        val core: EconomyCore = plugin.economy
            ?: return CompletableFuture.completedFuture(MoneyOutcome.FAILED to "The economy service is not available.")
        val world: World = Bukkit.getWorld(plan.worldName)
            ?: return CompletableFuture.completedFuture(MoneyOutcome.FAILED to "World ${plan.worldName} is not loaded.")
        return plugin.economyDispatcher.submit(core, "journal recovery ${plan.tradeId}") {
            val current = EconomyIdentity.of(core)
            if (current?.stableKey != plan.economy.stableKey) {
                return@submit MoneyOutcome.FAILED to "The economy service changed to $current before the operation started."
            }
            run(plugin, core, world, plan)
        }.handle { result, failure ->
            result ?: (MoneyOutcome.FAILED to "The operation was not started: ${failure?.message}")
        }
    }

    private fun run(plugin: QuickShop, core: EconomyCore, world: World, plan: MoneyPlan): Pair<MoneyOutcome, String> {
        val done = ArrayList<Pair<MoneyPlan.Step, Double>>()
        for (step in plan.steps) {
            val amount = try {
                if (step.bestEffort) {
                    val balance = core.getBalance(step.account, world, plan.currency)
                    if (!balance.isFinite() || balance <= 0) continue
                    minOf(step.amount, balance)
                } else {
                    step.amount
                }
            } catch (failure: RuntimeException) {
                return undo(plugin, core, world, plan, done, "balance lookup threw for ${step.account}: ${failure.message}")
            }
            val ok = try {
                if (step.withdraw) core.withdraw(step.account, amount, world, plan.currency)
                else core.deposit(step.account, amount, world, plan.currency)
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.SEVERE, "Economy call threw during journal recovery ${plan.tradeId}: $step", failure)
                // 例外を投げた手順は結果不明。戻しを試みても全体は不明のまま
                undo(plugin, core, world, plan, done, "economy call threw: $step")
                return MoneyOutcome.UNKNOWN to "The economy call threw at \"$step\"; its result is unknown."
            }
            if (!ok) {
                if (step.bestEffort) continue
                return undo(plugin, core, world, plan, done, "the economy refused: $step")
            }
            done += step to amount
        }
        return MoneyOutcome.SUCCEEDED to "All steps succeeded."
    }

    /** 実行済みの手順を逆順に戻す。すべて戻せたら FAILED、戻せなければ UNKNOWN */
    private fun undo(plugin: QuickShop, core: EconomyCore, world: World, plan: MoneyPlan,
                     done: List<Pair<MoneyPlan.Step, Double>>, reason: String): Pair<MoneyOutcome, String> {
        for ((step, amount) in done.asReversed()) {
            val restored = try {
                if (step.withdraw) core.deposit(step.account, amount, world, plan.currency)
                else core.withdraw(step.account, amount, world, plan.currency)
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.SEVERE, "Could not undo $step during journal recovery ${plan.tradeId}", failure)
                false
            }
            if (!restored) {
                plugin.logger.severe("Journal recovery ${plan.tradeId} is partially applied: could not undo $step ($reason).")
                return MoneyOutcome.UNKNOWN to "Partially applied; could not undo \"$step\" after $reason."
            }
        }
        return MoneyOutcome.FAILED to "Nothing was changed: $reason."
    }
}
