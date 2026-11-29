/*
 * This file is a part of project QuickShop, the name is TradeJournal.kt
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

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.maxgamer.quickshop.QuickShop
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * 取引記録（ジャーナル）と「受け取り待ち」アイテムの保存。
 *
 * - `plugins/QuickShop/trade-journal/journal-*.jsonl` に、取引の段階が変わるたびに状態全体を一行（JSON Lines）で追記する。
 *   取引ごとに最後の行が最新の状態で、`closed`（終了）と `resolved`（管理者の対応が不要）を持つ。
 * - 起動時に前回までのファイルを読み、閉じていない取引・決済結果が不明な取引・補償に失敗した取引があれば
 *   ファイルを `unresolved/` へ移して件数とパスを SEVERE で通知する。経済サービスの準備後に [startupRecovery] が
 *   各取引を [RecoveryCategory] に区分し、副作用が無いと確定したものを閉じ、内容と未実行が確定した入出金だけを自動実行する。
 *   決済結果・品物の保存状態が不明なものは自動で再試行・返金・配布しない。
 * - `unresolved/reviewed/<id>.json` は取引ごとの復旧・照合の状態、`admin-actions.jsonl` は管理操作の履歴。
 * - `pending/<uuid>.json` は、切断などで本人へ渡せなかったアイテム（受け取り待ち）。次回参加時に渡す。
 *
 * 書き込みはすべて一本の専用スレッドで順番に行う（ファイル I/O をティックスレッドで行わない）。
 */
class TradeJournal(private val plugin: QuickShop) {
    private val directory = File(plugin.dataFolder, "trade-journal")
    private val pendingDirectory = File(directory, "pending")
    private val unresolvedDirectory = File(directory, "unresolved")
    /** 管理操作の履歴。ジャーナルとして読み込まれないよう、別のディレクトリに置く */
    private val adminLog = File(File(directory, "audit"), "admin-actions.jsonl")

    /** 返金の確認トークン。専用スレッドだけが触る */
    private val refundTokens = HashMap<String, RefundToken>()

    private class RefundToken(val trade: UUID, val operator: String, val fingerprint: String, val expiresAt: Long)

    /**
     * 照合待ちの取引が残るショップの位置（"world:x:y:z" → 取引 ID）。起動時の区分で作り、照合・復旧で外す。
     * 取引の受付（各スレッド）から読むので並行安全な集合にする。
     */
    private val underReview = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    private fun reviewKey(world: String?, x: Int, y: Int, z: Int) = "$world:$x:$y:$z"

    /** [location] のショップに、照合が済んでいない前回までの取引があるか */
    fun isUnderReview(location: org.bukkit.Location): Boolean =
        underReview.isNotEmpty() && underReview.containsKey(reviewKey(location.world?.name, location.blockX, location.blockY, location.blockZ))

    private fun markUnderReview(id: String, record: JsonObject) {
        val world = record.get("world")?.takeUnless { it.isJsonNull }?.asString ?: return
        val x = record.get("x")?.asInt ?: return
        val y = record.get("y")?.asInt ?: return
        val z = record.get("z")?.asInt ?: return
        underReview.computeIfAbsent(reviewKey(world, x, y, z)) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(id)
    }

    private fun clearUnderReview(id: UUID) {
        val key = id.toString()
        underReview.entries.removeIf { (_, ids) -> ids.remove(key); ids.isEmpty() }
    }
    private val gson = Gson()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "QuickShop-TradeJournal").apply { isDaemon = true }
    }

    // 以下は専用スレッドだけが触る
    private var file: File? = null
    private var writer: BufferedWriter? = null
    private var outputChannel: FileChannel? = null
    private var leaseChannel: FileChannel? = null
    private var lease: FileLock? = null

    @Volatile
    var accepting = false
        private set

    /** 現在のファイルに書かれた取引のうち、まだ閉じていない（または対応が必要な）ものの最後の行。ローテーション時に引き継ぐ */
    private val carried = LinkedHashMap<String, String>()

    /** 前回までの記録を確認してから、新しい記録ファイルを開く */
    fun open() {
        execute("open the trade journal") {
            directory.mkdirs()
            val channel = FileChannel.open(File(directory, "journal.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val dataLock = try {
                channel.tryLock() ?: throw IOException("The trade journal is already in use")
            } catch (failure: Exception) {
                channel.close()
                throw failure
            }
            leaseChannel = channel
            lease = dataLock
            try {
                pendingDirectory.mkdirs()
                reviewPreviousJournals()
                openNewFile()
                accepting = true
            } catch (failure: Exception) {
                releaseLease()
                throw failure
            }
        }
    }

    /** 取引の現在の状態を追記する。取引の段階が変わるたびに呼ぶ */
    fun record(session: TradeSession) {
        val record = session.toJournal()
        execute("record trade ${session.id}") { append(record) }
    }

    /** 取引以外（維持費など）の記録を追記する */
    internal fun record(record: JsonObject) {
        execute("record journal entry ${record.get("id")?.asString}") { append(record) }
    }

    internal fun recordDurably(session: TradeSession): CompletableFuture<Unit> =
        recordDurably(session.toJournal())

    internal fun recordDurably(record: JsonObject): CompletableFuture<Unit> {
        val id = record.get("id").asString
        return submit("persist journal record $id") {
            append(record)
            checkNotNull(outputChannel).force(false)
        }
    }

    /** アクティブおよび隔離済みの記録から、管理者が取引 ID を照合する。 */
    internal fun lookup(id: UUID): CompletableFuture<JsonObject?> = submit("look up journal entry $id") {
        val record = lookupNow(id) ?: return@submit null
        val review = reviewFile(id)
        if (review.isFile) {
            record.add("review", JsonParser.parseString(Files.readString(review.toPath())))
        }
        record
    }

    internal fun listUnresolved(page: Int, filter: String? = null): CompletableFuture<String> = submit("list unresolved trades") {
        requireLease()
        val latest = LinkedHashMap<String, JsonObject>()
        for (journal in archivedJournals()) {
            Files.lines(journal.toPath(), StandardCharsets.UTF_8).use { lines ->
                lines.map(::parseRecord).filter { it != null }.forEach { record ->
                    if (record != null) {
                        val id = requireNotNull(record.first)
                        val prior = latest[id]
                        if (prior == null || record.second.time() >= prior.time()) latest[id] = record.second
                    }
                }
            }
        }
        carried.forEach { (id, line) -> parseRecord(line)?.let { latest[id] = it.second } }
        val economy = org.maxgamer.quickshop.economy.EconomyIdentity.of(plugin.economy)
        val unresolved = latest.entries.mapNotNull { (id, record) ->
            val tradeId = runCatching { UUID.fromString(id) }.getOrNull() ?: return@mapNotNull null
            if (record.get("resolved")?.asBoolean == true || hasCompletedReview(tradeId)) return@mapNotNull null
            val stage = record.get("stage")?.asString ?: record.get("kind")?.asString ?: "unknown"
            val settlement = record.get("settlementState")?.asString ?: record.get("settlement")?.asString ?: "unknown"
            val category = JournalRecovery.classify(record, readReview(tradeId), economy)
            val reviewState = readReview(tradeId)?.get("state")?.asString
            val accounts = listOf("trader", "shopOwner", "payer", "payee").mapNotNull { record.get(it)?.takeUnless { v -> v.isJsonNull }?.asString } +
                listOfNotNull(record.getAsJsonObject("payment")?.get("from")?.takeUnless { it.isJsonNull }?.asString,
                    record.getAsJsonObject("payment")?.get("to")?.takeUnless { it.isJsonNull }?.asString)
            if (filter != null && !filter.equals(category.name, true) && !filter.equals(settlement, true) &&
                !filter.equals(stage, true) && !filter.equals(reviewState, true) && accounts.none { it.equals(filter, true) }) {
                return@mapNotNull null
            }
            Triple(tradeId, "$stage / $settlement / ${category.name}${reviewState?.let { " / review=$it" } ?: ""}", record.time())
        }.sortedByDescending { it.third }
        val pageSize = 20
        val pages = ((unresolved.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        if (page !in 1..pages) return@submit "Page $page is outside the available range (1-$pages)."
        if (unresolved.isEmpty()) return@submit "No unresolved journal entries."
        buildString {
            appendLine("Unresolved journal entries ($page/$pages, ${unresolved.size} total${filter?.let { ", filter=$it" } ?: ""}):")
            unresolved.drop((page - 1) * pageSize).take(pageSize).forEach { (id, state) -> appendLine("$id $state") }
        }.trimEnd()
    }

    /** 管理者による照合の完了を監査用に記録する。品物と残高は管理者が別途確認する。 */
    internal fun acknowledge(id: UUID, operator: String): CompletableFuture<String> =
        submit("record administrator review of $id") {
            val record = lookupNow(id) ?: return@submit "No active or unresolved journal entry for $id."
            if (record.get("closed")?.asBoolean != true && carried.containsKey(id.toString())) {
                return@submit "Trade $id is still active."
            }
            if (record.get("resolved")?.asBoolean == true) return@submit "Trade $id is already resolved."
            val review = reviewFile(id)
            val before = readReview(id)
            val beforeState = before?.get("state")?.asString ?: before?.let { "ACKNOWLEDGED" }
            // 実行中の入出金（意図だけが残っている状態を含む）は照合済みにできない。結果不明・失敗は管理者が照合して閉じられる
            if (beforeState != null && beforeState !in setOf("REFUND_UNKNOWN", "REFUND_FAILED", "AUTO_RECOVERY_UNKNOWN",
                    "AUTO_RECOVERY_FAILED", "SETTLEMENT_CONFIRMED")) {
                return@submit "Trade $id already has a recorded review ($beforeState)."
            }
            val confirmation = (before?.deepCopy() ?: JsonObject()).apply {
                addProperty("trade", id.toString())
                addProperty("operator", operator)
                addProperty("time", System.currentTimeMillis())
                addProperty("state", "ACKNOWLEDGED")
            }
            writeReview(review, confirmation)
            logAdmin(operator, id, "ACKNOWLEDGE", beforeState, "ACKNOWLEDGED", null, "SUCCEEDED", null)
            clearUnderReview(id)
            plugin.logger.info("Administrator $operator recorded a manual review of $id.")
            "Recorded the manual review of $id."
        }

    /** 管理者がワールドと経済の実状態を照合した後、確定した預かり品だけを受け取り待ちへ移す。 */
    internal fun recoverItems(id: UUID, operator: String): CompletableFuture<String> =
        submit("recover escrow for $id") {
            val record = lookupNow(id) ?: return@submit "No journal entry for $id."
            if (record.get("closed")?.asBoolean != true && carried.containsKey(id.toString())) {
                return@submit "Trade $id is still active."
            }
            val review = reviewFile(id)
            val previous = readReview(id)
            // 管理者が決済結果を確認しただけの状態からは復旧できる。それ以外のレビューがあれば二重実行を防ぐ
            if ((previous != null && previous.get("state")?.asString != "SETTLEMENT_CONFIRMED") ||
                record.get("resolved")?.asBoolean == true) {
                return@submit "Trade $id already has a resolution or a recovery intent. Inspect its record before taking action."
            }
            if (record.get("escrowHeld")?.asBoolean != true || record.get("itemsDelivered")?.asBoolean != false ||
                record.get("inventoryOutcomeUnknown")?.asBoolean != false || record.get("pendingDeliveryIntent")?.asBoolean != false) {
                return@submit "Trade $id has no confirmed undelivered escrow."
            }
            val settlement = previous?.get("settlementOverride")?.asString ?: record.get("settlement")?.asString
            val compensation = record.get("compensation")?.asString
            val paid = when {
                settlement == "SUCCEEDED" && compensation == "NONE" -> true
                settlement == "SUCCEEDED" && compensation == "SUCCEEDED" -> false
                settlement in setOf("NOT_EXECUTED", "FAILED") && compensation == "NONE" -> false
                else -> return@submit "Trade $id has no confirmed settlement state."
            }
            val accountKey = if (paid) {
                when (record.get("kind")?.asString) {
                    "PLAYER_BUYS" -> "trader"
                    "PLAYER_SELLS" -> {
                        if (record.get("virtualStock")?.asBoolean != false) {
                            return@submit "An unlimited shop has no stock recipient for this transaction."
                        }
                        "shopOwner"
                    }
                    else -> return@submit "Trade $id has no supported trade direction."
                }
            } else {
                when (record.get("escrowOrigin")?.asString) {
                    "SHOP" -> "shopOwner"
                    "PLAYER" -> "trader"
                    else -> return@submit "Trade $id has no recorded escrow owner."
                }
            }
            val owner = UUID.fromString(record.get(accountKey).asString)
            val items = record.getAsJsonArray("escrow")?.map { it.asString }.orEmpty()
            if (items.isEmpty()) return@submit "Trade $id has no recoverable items."
            val action = (previous?.deepCopy() ?: JsonObject()).apply {
                addProperty("trade", id.toString())
                addProperty("operator", operator)
                addProperty("time", System.currentTimeMillis())
                addProperty("action", "RECOVER_ITEMS")
                addProperty("recipient", owner.toString())
                addProperty("state", "PENDING")
            }
            // 受け取り後に pending から消えても、永続化した実行意図が同じ ID の再実行を防ぐ。
            writeReview(review, action)
            savePendingNow(owner, id, items, "administrator escrow recovery")
            action.addProperty("state", "ENQUEUED")
            writeReview(review, action)
            logAdmin(operator, id, "RECOVER_ITEMS", null, "ENQUEUED", null, "SUCCEEDED", "items queued for $owner")
            clearUnderReview(id)
            plugin.logger.info("Administrator $operator recovered the escrow of $id for $owner.")
            "Queued ${items.size} item stacks for $owner from trade $id."
        }

    private fun hasCompletedReview(id: UUID): Boolean {
        val review = readReview(id) ?: return false
        // 旧形式（state 無し）の照合記録は照合済みとして扱う
        val state = review.get("state")?.asString ?: return true
        return state in JournalRecovery.COMPLETED_REVIEW_STATES
    }

    private fun readReview(id: UUID): JsonObject? {
        val review = reviewFile(id)
        if (!review.isFile) return null
        return JsonParser.parseString(Files.readString(review.toPath())).asJsonObject
    }

    /** 管理操作の履歴を追記して書き出す（コンソールからの操作と自動復旧を含む） */
    private fun logAdmin(operator: String, trade: UUID, action: String, before: String?, after: String?,
                         amount: Double?, result: String, reason: String?) {
        val entry = JsonObject().apply {
            addProperty("time", System.currentTimeMillis())
            addProperty("operator", operator)
            addProperty("trade", trade.toString())
            addProperty("action", action)
            addProperty("before", before)
            addProperty("after", after)
            amount?.let { addProperty("amount", it) }
            addProperty("result", result)
            reason?.let { addProperty("reason", it) }
        }
        adminLog.parentFile.mkdirs()
        FileChannel.open(adminLog.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { channel ->
            channel.write(java.nio.ByteBuffer.wrap((gson.toJson(entry) + System.lineSeparator()).toByteArray(StandardCharsets.UTF_8)))
            channel.force(false)
        }
    }

    /**
     * 返金の内容を表示し、確認トークンを発行する。トークンは取引 ID・計画の内容・実行者に結び付き、2 分で失効する。
     */
    internal fun refundPreview(id: UUID, operator: String): CompletableFuture<String> = submit("preview refund for $id") {
        val record = lookupNow(id) ?: return@submit "No journal entry for $id."
        if (record.get("closed")?.asBoolean != true && carried.containsKey(id.toString())) {
            return@submit "Trade $id is still active."
        }
        val (plan, reason) = JournalRecovery.refundPlan(record, readReview(id),
            org.maxgamer.quickshop.economy.EconomyIdentity.of(plugin.economy))
        if (plan == null) return@submit reason ?: "Trade $id cannot be refunded."
        val now = System.currentTimeMillis()
        refundTokens.entries.removeIf { it.value.expiresAt < now }
        val token = UUID.randomUUID().toString().substring(0, 8)
        refundTokens[token] = RefundToken(id, operator, plan.fingerprint, now + TOKEN_LIFETIME_MILLIS)
        logAdmin(operator, id, "REFUND_PREVIEW", readReview(id)?.get("state")?.asString, null, null, "PREVIEWED", null)
        plan.describe() + "\nRun within 2 minutes to execute: quickshop tradestatus $id refund confirm $token"
    }

    /**
     * 確認済みの返金を実行する。トークンの一致、計画の不変、二重実行が無いことを専用スレッドで確かめ、
     * 実行意図を保存してから経済キューへ送る。結果不明になった返金は再実行できない。
     */
    internal fun refundConfirm(id: UUID, token: String, operator: String): CompletableFuture<String> =
        submit("confirm refund for $id") {
            val issued = refundTokens.remove(token)
            if (issued == null || issued.trade != id || issued.operator != operator || issued.expiresAt < System.currentTimeMillis()) {
                return@submit null to "The confirmation token is invalid, expired or belongs to another trade or operator. Preview again."
            }
            val record = lookupNow(id) ?: return@submit null to "No journal entry for $id."
            val review = readReview(id)
            val (plan, reason) = JournalRecovery.refundPlan(record, review,
                org.maxgamer.quickshop.economy.EconomyIdentity.of(plugin.economy))
            if (plan == null) return@submit null to (reason ?: "Trade $id cannot be refunded.")
            if (plan.fingerprint != issued.fingerprint) {
                return@submit null to "Trade $id changed after the preview. Preview it again."
            }
            val before = review?.get("state")?.asString
            writeReview(reviewFile(id), (review?.deepCopy() ?: JsonObject()).apply {
                addProperty("trade", id.toString())
                addProperty("operator", operator)
                addProperty("time", System.currentTimeMillis())
                addProperty("state", "REFUND_PENDING")
                addProperty("plan", plan.describe())
            })
            logAdmin(operator, id, "REFUND", before, "REFUND_PENDING", plan.steps.lastOrNull()?.amount, "STARTED", null)
            plan to null
        }.thenCompose { (plan, message) ->
            if (plan == null) CompletableFuture.completedFuture(message ?: "Refund was not started.")
            else JournalRecovery.execute(plugin, plan).thenCompose { (outcome, detail) ->
                finishMoneyAction(id, operator, "REFUND", plan, outcome, detail, "REFUNDED", "REFUND_FAILED", "REFUND_UNKNOWN")
            }
        }

    /** 入出金の結果をレビュー状態と履歴に保存する */
    private fun finishMoneyAction(id: UUID, operator: String, action: String, plan: MoneyPlan, outcome: MoneyOutcome,
                                  detail: String, succeeded: String, failed: String, unknown: String): CompletableFuture<String> =
        submit("record $action result for $id") {
            val state = when (outcome) {
                MoneyOutcome.SUCCEEDED -> succeeded
                MoneyOutcome.FAILED -> failed
                MoneyOutcome.UNKNOWN -> unknown
            }
            val review = readReview(id)
            writeReview(reviewFile(id), (review?.deepCopy() ?: JsonObject()).apply {
                addProperty("trade", id.toString())
                addProperty("state", state)
                addProperty("time", System.currentTimeMillis())
                addProperty("result", detail)
            })
            logAdmin(operator, id, action, review?.get("state")?.asString, state, plan.steps.lastOrNull()?.amount, outcome.name, detail)
            if (outcome == MoneyOutcome.SUCCEEDED) clearUnderReview(id)
            if (outcome != MoneyOutcome.SUCCEEDED) {
                plugin.logger.severe("$action for $id finished as $outcome: $detail")
            }
            "$action for $id: $outcome. $detail"
        }

    /**
     * 管理者が経済サービスの記録で確かめた決済結果を登録する。以後の区分と返金の判定はこの結果を使う。
     * 取引の記録そのものは変更しない。
     */
    internal fun confirmSettlement(id: UUID, succeeded: Boolean, operator: String): CompletableFuture<String> =
        submit("confirm settlement of $id") {
            val record = lookupNow(id) ?: return@submit "No journal entry for $id."
            if (record.get("closed")?.asBoolean != true && carried.containsKey(id.toString())) {
                return@submit "Trade $id is still active."
            }
            val review = readReview(id)
            val before = review?.get("state")?.asString
            if (before != null && before != "SETTLEMENT_CONFIRMED") {
                return@submit "Trade $id already has a recorded action ($before)."
            }
            val outcome = if (succeeded) "SUCCEEDED" else "FAILED"
            writeReview(reviewFile(id), (review?.deepCopy() ?: JsonObject()).apply {
                addProperty("trade", id.toString())
                addProperty("operator", operator)
                addProperty("time", System.currentTimeMillis())
                addProperty("state", "SETTLEMENT_CONFIRMED")
                addProperty("settlementOverride", outcome)
            })
            logAdmin(operator, id, "CONFIRM_SETTLEMENT", before, "SETTLEMENT_CONFIRMED", null, outcome, null)
            "Recorded that the payment of $id $outcome according to the economy service."
        }

    /**
     * 経済サービスの準備後に呼ぶ。隔離済みの記録を区分し、副作用の無いものを閉じ、自動で戻せる入出金を実行する。
     * 同じ取引を何度処理しても、レビュー状態により二度目は実行しない。
     */
    internal fun startupRecovery(): CompletableFuture<String> = submit("classify unresolved journal entries") {
        val economy = org.maxgamer.quickshop.economy.EconomyIdentity.of(plugin.economy)
        val latest = LinkedHashMap<String, JsonObject>()
        for (journal in archivedJournals()) {
            Files.lines(journal.toPath(), StandardCharsets.UTF_8).use { lines ->
                lines.map(::parseRecord).forEach { entry ->
                    if (entry != null && (latest[entry.first]?.time() ?: 0L) <= entry.second.time()) latest[entry.first] = entry.second
                }
            }
        }
        val counts = java.util.EnumMap<RecoveryCategory, Int>(RecoveryCategory::class.java)
        val plans = ArrayList<MoneyPlan>()
        for ((key, record) in latest) {
            val id = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
            if (carried.containsKey(key)) continue
            val review = readReview(id)
            val category = JournalRecovery.classify(record, review, economy)
            counts.merge(category, 1, Int::plus)
            if (record.get("kind")?.asString in setOf("PLAYER_BUYS", "PLAYER_SELLS") &&
                category in setOf(RecoveryCategory.ITEMS_UNKNOWN, RecoveryCategory.SETTLEMENT_UNKNOWN, RecoveryCategory.INCONSISTENT,
                    RecoveryCategory.ECONOMY_UNAVAILABLE)) {
                markUnderReview(key, record)
            }
            when (category) {
                RecoveryCategory.NO_SIDE_EFFECT -> {
                    writeReview(reviewFile(id), JsonObject().apply {
                        addProperty("trade", id.toString())
                        addProperty("operator", AUTO_OPERATOR)
                        addProperty("time", System.currentTimeMillis())
                        addProperty("state", "AUTO_CLOSED")
                        addProperty("result", "no item or payment side effect was recorded")
                    })
                    logAdmin(AUTO_OPERATOR, id, "AUTO_CLOSE", null, "AUTO_CLOSED", null, "SUCCEEDED", null)
                }
                RecoveryCategory.AUTO_RECOVERABLE -> {
                    val plan = JournalRecovery.automaticPlan(record, review, economy) ?: continue
                    writeReview(reviewFile(id), JsonObject().apply {
                        addProperty("trade", id.toString())
                        addProperty("operator", AUTO_OPERATOR)
                        addProperty("time", System.currentTimeMillis())
                        addProperty("state", "AUTO_RECOVERY_PENDING")
                        addProperty("plan", plan.describe())
                    })
                    logAdmin(AUTO_OPERATOR, id, "AUTO_RECOVER", null, "AUTO_RECOVERY_PENDING", plan.steps.lastOrNull()?.amount, "STARTED", null)
                    plans += plan
                }
                else -> Unit
            }
        }
        for (plan in plans) {
            JournalRecovery.execute(plugin, plan).thenCompose { (outcome, detail) ->
                finishMoneyAction(plan.tradeId, AUTO_OPERATOR, "AUTO_RECOVER", plan, outcome, detail,
                    "AUTO_RECOVERED", "AUTO_RECOVERY_FAILED", "AUTO_RECOVERY_UNKNOWN")
            }
        }
        if (counts.isEmpty()) "No unresolved journal entries."
        else "Journal recovery: " + counts.entries.joinToString(", ") { "${it.key}=${it.value}" }
    }

    private fun writeReview(review: File, action: JsonObject) {
        review.parentFile.mkdirs()
        val temporary = File(review.parentFile, "${review.nameWithoutExtension}.tmp").toPath()
        Files.writeString(temporary, gson.toJson(action), StandardCharsets.UTF_8)
        FileChannel.open(temporary, StandardOpenOption.WRITE).use { it.force(true) }
        Files.move(temporary, review.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun reviewFile(id: UUID) = File(File(unresolvedDirectory, "reviewed"), "$id.json")

    private fun lookupNow(id: UUID): JsonObject? {
        requireLease()
        carried[id.toString()]?.let { return JsonParser.parseString(it).asJsonObject }
        var result: JsonObject? = null
        for (journal in archivedJournals()) {
            Files.lines(journal.toPath(), StandardCharsets.UTF_8).use { lines ->
                lines.filter { id.toString() in it }.forEach { line ->
                    val entry = parseRecord(line) ?: return@forEach
                    if (entry.first == id.toString() && (result?.time() ?: 0L) <= entry.second.time()) {
                        result = entry.second
                    }
                }
            }
        }
        return result
    }

    private fun archivedJournals(): List<File> =
        unresolvedDirectory.listFiles { item -> item.isFile && item.extension == "jsonl" }.orEmpty().toList()

    private fun parseRecord(line: String): Pair<String, JsonObject>? = runCatching {
        val record = JsonParser.parseString(line).asJsonObject
        val id = record.get("id").asString
        record.get("resolved")?.asBoolean
        id to record
    }.getOrNull()

    private fun JsonObject.time(): Long = runCatching { get("time")?.asLong ?: 0L }.getOrDefault(0L)

    /**
     * [owner] の受け取り待ちに [items]（Util.serialize の YAML）を加える。
     */
    fun addPending(owner: UUID, tradeId: UUID, items: List<String>, reason: String) {
        addPendingDurably(owner, tradeId, items, reason)
    }

    internal fun addPendingDurably(owner: UUID, tradeId: UUID, items: List<String>, reason: String): CompletableFuture<Unit> {
        if (items.isEmpty()) return CompletableFuture.completedFuture(Unit)
        return submit("save pending items for $owner") { savePendingNow(owner, tradeId, items, reason) }
    }

    // 停止で executor を閉じる前に、受け取り待ちと最終状態を一つの I/O タスクに入れる。
    internal fun recordShutdownDelivery(session: TradeSession, owner: UUID, items: List<String>) {
        val recoveryRecord = session.toJournal()
        recoveryRecord.addProperty("resolved", false)
        recoveryRecord.addProperty("pendingDeliveryIntent", true)
        val completeRecord = recoveryRecord.deepCopy()
        completeRecord.addProperty("itemsDelivered", true)
        completeRecord.addProperty("pendingDeliveryIntent", false)
        completeRecord.addProperty("escrowHeld", false)
        completeRecord.addProperty("goodsTo", if (owner == session.trader) GoodsDestination.TRADER.name else GoodsDestination.SHOP.name)
        completeRecord.addProperty("resolved", !session.needsAttention)
        execute("persist shutdown delivery for trade ${session.id}") {
            // 異常終了で二つのファイルの一方だけが残った場合も、再配布の根拠にはしない。
            append(recoveryRecord)
            checkNotNull(outputChannel).force(false)
            savePendingNow(owner, session.id, items, "server stopped during the trade")
            append(completeRecord)
            checkNotNull(outputChannel).force(false)
        }
    }

    private fun savePendingNow(owner: UUID, tradeId: UUID, items: List<String>, reason: String) {
        requireLease()
        val entries = readPending(owner)
        val present = entries.mapNotNullTo(HashSet()) { it.get("id")?.asString }
        for ((index, item) in items.withIndex()) {
            val id = "$tradeId:$index"
            if (!present.add(id)) continue
            entries.add(JsonObject().apply {
                addProperty("id", id)
                addProperty("trade", tradeId.toString())
                addProperty("reason", reason)
                addProperty("time", System.currentTimeMillis())
                addProperty("item", item)
            })
        }
        writePending(owner, entries)
        plugin.logger.info("Saved ${items.size} item stacks from trade $tradeId as pending delivery for $owner ($reason).")
    }

    /**
     * [owner] の受け取り待ちを取り出し、専用スレッド上で [callback] に渡す（無ければ空）。
     *
     * 渡す前に受け取り処理中として保存する。クラッシュ後に残った処理中の品は、
     * ワールド保存の有無を判定できないため、同じ品物を自動で配布しない。
     */
    fun claimPending(owner: UUID, callback: (List<PendingItem>) -> Boolean) {
        execute("claim pending items for $owner") {
            val claimed = try {
                requireLease()
                val entries = readPending(owner)
                val claimable = entries.filter {
                    it.get("id")?.isJsonPrimitive == true && it.get("item")?.isJsonPrimitive == true &&
                        it.get("claiming")?.asBoolean != true
                }
                if (claimable.isNotEmpty()) {
                    claimable.forEach { it.addProperty("claiming", true) }
                    writePending(owner, entries)
                }
                claimable.map { PendingItem(it.get("id").asString, it.get("item").asString, it) }
            } catch (failure: Exception) {
                plugin.logger.log(Level.SEVERE, "Could not claim the pending trade items of $owner; they are kept for the next attempt.", failure)
                emptyList()
            }
            val accepted = try {
                callback(claimed)
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.SEVERE, "Pending trade item delivery for $owner failed to start", failure)
                false
            }
            if (!accepted && claimed.isNotEmpty()) restoreNow(owner, claimed)
        }
    }

    /** 渡し終えた品を消し、入らなかった品を次回の受け取り待ちへ戻す。 */
    internal fun finishClaim(owner: UUID, claimed: List<PendingItem>, kept: List<PendingItem>) {
        execute("finish pending item delivery for $owner") {
            val ids = claimed.mapTo(HashSet()) { it.id }
            val retained = kept.mapTo(HashSet()) { it.id }
            val entries = readPending(owner)
            entries.removeIf { it.get("id")?.asString.let { id -> id in ids && id !in retained } }
            entries.filter { it.get("id")?.asString in retained }.forEach { it.remove("claiming") }
            writePending(owner, entries)
        }
    }

    /** [claimPending] で予約したが、配布処理を開始しなかった品を戻す。 */
    fun restorePending(owner: UUID, items: Collection<PendingItem>) {
        if (items.isEmpty()) return
        execute("release unstarted pending item delivery for $owner") { restoreNow(owner, items) }
    }

    private fun restoreNow(owner: UUID, items: Collection<PendingItem>) {
        requireLease()
        val ids = items.mapTo(HashSet()) { it.id }
        val entries = readPending(owner)
        entries.filter { it.get("id")?.asString in ids }.forEach { it.remove("claiming") }
        writePending(owner, entries)
    }

    /**
     * 停止時に呼ぶ。積まれた書き込みを終えてからファイルを閉じる（最大 10 秒待つ）。
     */
    fun close() {
        accepting = false
        execute("close the trade journal") {
            try {
                writer?.close()
            } catch (failure: IOException) {
                plugin.logger.log(Level.WARNING, "Could not close the trade journal", failure)
            }
            writer = null
            // 閉じていない取引が無ければ、このファイルは復旧に不要
            val current = file
            try {
                if (current != null && carried.isEmpty()) current.delete()
            } finally {
                releaseLease()
            }
        }
        executor.shutdown()
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.logger.severe("The trade journal did not finish writing within 10 seconds; the latest trade states may be missing from $directory.")
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun releaseLease() {
        try {
            lease?.release()
        } finally {
            leaseChannel?.close()
            lease = null
            leaseChannel = null
        }
    }

    private fun requireLease() {
        check(lease?.isValid == true) { "The trade journal data directory is not locked by this server" }
    }

    private fun execute(description: String, task: () -> Unit) {
        submit(description, task)
    }

    private fun <T> submit(description: String, task: () -> T): CompletableFuture<T> {
        val result = CompletableFuture<T>()
        try {
            executor.execute {
                try {
                    result.complete(task())
                } catch (failure: Exception) {
                    plugin.logger.log(Level.SEVERE, "Trade journal failure: could not $description", failure)
                    result.completeExceptionally(failure)
                }
            }
        } catch (failure: RejectedExecutionException) {
            plugin.logger.severe("Trade journal is closed: could not $description")
            result.completeExceptionally(failure)
        }
        return result
    }

    private fun openNewFile() {
        val name = "journal-${SimpleDateFormat("yyyyMMdd-HHmmss").format(Date())}-${UUID.randomUUID().toString().substring(0, 8)}.jsonl"
        val next = File(directory, name)
        val nextChannel = FileChannel.open(next.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        val nextWriter = Channels.newWriter(nextChannel, StandardCharsets.UTF_8).buffered()
        try {
            for (line in carried.values) {
                nextWriter.write(line)
                nextWriter.newLine()
            }
            nextWriter.flush()
            nextChannel.force(false)
        } catch (failure: IOException) {
            nextWriter.close()
            throw failure
        }
        val previous = file
        writer?.close()
        file = next
        writer = nextWriter
        outputChannel = nextChannel
        previous?.delete()
    }

    private fun append(record: JsonObject) {
        val output = writer ?: throw IOException("The trade journal is not open")
        val line = gson.toJson(record)
        output.write(line)
        output.newLine()
        // クラッシュしても直前までの状態が残るよう、一行ごとに書き出す
        output.flush()
        val id = record.get("id").asString
        if (record.get("closed")?.asBoolean == true && record.get("resolved")?.asBoolean == true) {
            carried.remove(id)
        } else {
            carried[id] = line
        }
        if ((file?.length() ?: 0) > ROTATE_BYTES) openNewFile()
    }

    /**
     * 前回までのジャーナルを読む。対応が必要な取引を含むファイルは unresolved/ へ移し、それ以外は削除する。
     */
    private fun reviewPreviousJournals() {
        val previous = directory.listFiles { candidate -> candidate.isFile && candidate.name.endsWith(".jsonl") }.orEmpty()
        val moved = ArrayList<String>()
        var unresolvedTrades = 0
        for (journal in previous.sortedBy { it.name }) {
            var damaged = false
            val last = LinkedHashMap<String, JsonObject>()
            try {
                Files.readAllLines(journal.toPath(), StandardCharsets.UTF_8).forEach { line ->
                    if (line.isBlank()) return@forEach
                    try {
                        val record = JsonParser.parseString(line).asJsonObject
                        val id = record.get("id").asString
                        record.get("closed")?.asBoolean
                        record.get("resolved")?.asBoolean
                        last[id] = record
                    } catch (failure: RuntimeException) {
                        // 書き込み途中で止まった最後の行など。残りは読み進める
                        damaged = true
                        plugin.logger.warning("Retaining an unreadable line in trade journal ${journal.path}")
                    }
                }
            } catch (failure: IOException) {
                plugin.logger.log(Level.SEVERE, "Could not read trade journal ${journal.path}; it is kept for manual review.", failure)
                moved += journal.path
                continue
            }
            val unresolved = last.values.count {
                it.get("closed")?.asBoolean != true || it.get("resolved")?.asBoolean != true
            }
            if (unresolved == 0 && !damaged) {
                journal.delete()
                continue
            }
            unresolvedTrades += unresolved
            if (damaged) plugin.logger.severe("Trade journal ${journal.name} contains damaged records and requires review.")
            unresolvedDirectory.mkdirs()
            val target = File(unresolvedDirectory, journal.name)
            try {
                Files.move(journal.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                moved += target.path
            } catch (failure: IOException) {
                plugin.logger.log(Level.WARNING, "Could not move ${journal.path} to ${unresolvedDirectory.path}", failure)
                moved += journal.path
            }
        }
        if (unresolvedTrades > 0) {
            plugin.logger.severe("============================================================")
            plugin.logger.severe("QuickShop found $unresolvedTrades trades that did not finish cleanly before the last shutdown or crash")
            plugin.logger.severe("(unknown payment result, interrupted while items were held, or failed compensation).")
            plugin.logger.severe("After the economy loads, QuickShop closes entries without side effects and runs only refunds whose")
            plugin.logger.severe("amount, account and economy service are confirmed. Unknown payments and items are never retried, refunded")
            plugin.logger.severe("or handed out automatically: review them with /qs tradestatus list. Journal files:")
            moved.forEach { plugin.logger.severe(" - $it") }
            plugin.logger.severe("============================================================")
        }
        val older = unresolvedDirectory.listFiles { candidate -> candidate.isFile && candidate.path !in moved }.orEmpty()
        if (older.isNotEmpty()) {
            plugin.logger.severe("There are still ${older.size} unresolved trade journal files from earlier runs in ${unresolvedDirectory.path}. Delete them after reconciliation.")
        }
    }

    private fun pendingFile(owner: UUID) = File(pendingDirectory, "$owner.json")

    private fun readPending(owner: UUID): MutableList<JsonObject> {
        val pending = pendingFile(owner)
        if (!pending.isFile) return ArrayList()
        val text = String(Files.readAllBytes(pending.toPath()), StandardCharsets.UTF_8)
        if (text.isBlank()) return ArrayList()
        return JsonParser.parseString(text).asJsonArray.mapNotNullTo(ArrayList()) { it as? JsonObject }
    }

    private fun writePending(owner: UUID, entries: List<JsonObject>) {
        val pending = pendingFile(owner)
        pendingDirectory.mkdirs()
        val array = JsonArray().apply { entries.forEach { add(it) } }
        // 途中で止まっても元のファイルが壊れないよう、一時ファイルに書いてから置き換える
        val temporary = File(pendingDirectory, "$owner.json.tmp")
        Files.write(temporary.toPath(), gson.toJson(array).toByteArray(StandardCharsets.UTF_8))
        FileChannel.open(temporary.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
        Files.move(temporary.toPath(), pending.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** 受け取り待ちの一件（[item] は Util.serialize の YAML、[entry] は保存されていた項目そのもの） */
    class PendingItem(val id: String, val item: String, internal val entry: JsonObject)

    private companion object {
        const val ROTATE_BYTES = 8L * 1024 * 1024
        const val TOKEN_LIFETIME_MILLIS = 120_000L
        const val AUTO_OPERATOR = "QuickShop startup recovery"
    }
}
