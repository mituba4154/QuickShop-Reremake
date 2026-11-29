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
 *   ファイルを `unresolved/` へ移して件数とパスを SEVERE で通知する。自動の再試行・返金はしない。
 * - `pending/<uuid>.json` は、切断などで本人へ渡せなかったアイテム（受け取り待ち）。次回参加時に渡す。
 *
 * 書き込みはすべて一本の専用スレッドで順番に行う（ファイル I/O をティックスレッドで行わない）。
 */
class TradeJournal(private val plugin: QuickShop) {
    private val directory = File(plugin.dataFolder, "trade-journal")
    private val pendingDirectory = File(directory, "pending")
    private val unresolvedDirectory = File(directory, "unresolved")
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

    internal fun listUnresolved(page: Int): CompletableFuture<String> = submit("list unresolved trades") {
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
        val unresolved = latest.entries.mapNotNull { (id, record) ->
            val tradeId = runCatching { UUID.fromString(id) }.getOrNull() ?: return@mapNotNull null
            if (record.get("resolved")?.asBoolean == true || hasCompletedReview(tradeId)) return@mapNotNull null
            val stage = record.get("stage")?.asString ?: record.get("kind")?.asString ?: "unknown"
            val settlement = record.get("settlement")?.asString ?: "unknown"
            Triple(tradeId, "$stage / $settlement", record.time())
        }.sortedByDescending { it.third }
        val pageSize = 20
        val pages = ((unresolved.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        if (page !in 1..pages) return@submit "Page $page is outside the available range (1-$pages)."
        if (unresolved.isEmpty()) return@submit "No unresolved journal entries."
        buildString {
            appendLine("Unresolved journal entries ($page/$pages, ${unresolved.size} total):")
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
            if (review.isFile) return@submit "Trade $id already has a recorded administrator review."
            review.parentFile.mkdirs()
            val confirmation = JsonObject().apply {
                addProperty("trade", id.toString())
                addProperty("operator", operator)
                addProperty("time", System.currentTimeMillis())
            }
            writeReview(review, confirmation)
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
            if (review.isFile || record.get("resolved")?.asBoolean == true) {
                return@submit "Trade $id already has a resolution or a recovery intent. Inspect its record before taking action."
            }
            if (record.get("escrowHeld")?.asBoolean != true || record.get("itemsDelivered")?.asBoolean != false ||
                record.get("inventoryOutcomeUnknown")?.asBoolean != false || record.get("pendingDeliveryIntent")?.asBoolean != false) {
                return@submit "Trade $id has no confirmed undelivered escrow."
            }
            val settlement = record.get("settlement")?.asString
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
            val action = JsonObject().apply {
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
            plugin.logger.info("Administrator $operator recovered the escrow of $id for $owner.")
            "Queued ${items.size} item stacks for $owner from trade $id."
        }

    private fun hasCompletedReview(id: UUID): Boolean {
        val review = reviewFile(id)
        if (!review.isFile) return false
        return JsonParser.parseString(Files.readString(review.toPath())).asJsonObject.get("state")?.asString != "PENDING"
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
            plugin.logger.severe("QuickShop does NOT retry or refund them automatically. Review the last record of each trade id and")
            plugin.logger.severe("reconcile balances/items manually (escrow items are stored as Util.serialize YAML), then delete the files:")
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
    }
}
