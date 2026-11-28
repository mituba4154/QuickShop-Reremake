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
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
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

    /** 現在のファイルに書かれた取引のうち、まだ閉じていない（または対応が必要な）ものの最後の行。ローテーション時に引き継ぐ */
    private val carried = LinkedHashMap<String, String>()

    /** 前回までの記録を確認してから、新しい記録ファイルを開く */
    fun open() {
        execute("open the trade journal") {
            directory.mkdirs()
            pendingDirectory.mkdirs()
            reviewPreviousJournals()
            openNewFile()
        }
    }

    /** 取引の現在の状態を追記する。取引の段階が変わるたびに呼ぶ */
    fun record(session: TradeSession) {
        val record = session.toJournal()
        execute("record trade ${session.id}") { append(record) }
    }

    /**
     * [owner] の受け取り待ちに [items]（Util.serialize の YAML）を加える。
     */
    fun addPending(owner: UUID, tradeId: UUID, items: List<String>, reason: String) {
        if (items.isEmpty()) return
        execute("save pending items for $owner") {
            val entries = readPending(owner)
            for (item in items) {
                entries.add(JsonObject().apply {
                    addProperty("id", UUID.randomUUID().toString())
                    addProperty("trade", tradeId.toString())
                    addProperty("reason", reason)
                    addProperty("time", System.currentTimeMillis())
                    addProperty("item", item)
                })
            }
            writePending(owner, entries)
            plugin.logger.info("Saved ${items.size} item stacks from trade $tradeId as pending delivery for $owner ($reason).")
        }
    }

    /**
     * [owner] の受け取り待ちを取り出し、専用スレッド上で [callback] に渡す（無ければ空）。
     *
     * 渡す前にファイルから取り除く（取り除けなければ何も渡さない）。渡した後に取り除く順序だと、
     * 書き込みに失敗したときに次回の参加でもう一度渡してしまう（アイテムの複製）ため。
     * [callback] が false を返した（受け取らなかった）場合は、その場でファイルへ戻す。
     * 受け取ったものは、渡しきれなかった分を [restorePending] で戻す責任を呼び出し側が持つ。
     */
    fun claimPending(owner: UUID, callback: (List<PendingItem>) -> Boolean) {
        execute("claim pending items for $owner") {
            val claimed = try {
                val entries = readPending(owner)
                val claimable = entries.filter { it.get("id")?.isJsonPrimitive == true && it.get("item")?.isJsonPrimitive == true }
                if (claimable.isNotEmpty()) {
                    // 読めない項目はファイルに残し、管理者が確認できるようにする
                    writePending(owner, entries.filterNot { it in claimable })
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

    /** [claimPending] で取り出したが渡せなかった受け取り待ちを戻す */
    fun restorePending(owner: UUID, items: Collection<PendingItem>) {
        if (items.isEmpty()) return
        // 停止後などで書けなかった場合に管理者が復元できるよう、説明に内容を含める
        execute("restore pending items for $owner: ${items.map { it.item }}") { restoreNow(owner, items) }
    }

    private fun restoreNow(owner: UUID, items: Collection<PendingItem>) {
        try {
            val entries = readPending(owner)
            val present = entries.mapNotNullTo(HashSet()) { it.get("id")?.takeIf { id -> id.isJsonPrimitive }?.asString }
            items.filter { it.id !in present }.forEach { entries.add(it.entry) }
            writePending(owner, entries)
        } catch (failure: Exception) {
            plugin.logger.log(Level.SEVERE, "Could not put back the pending trade items of $owner; restore them manually: " +
                items.map { it.item }, failure)
        }
    }

    /**
     * 停止時に呼ぶ。積まれた書き込みを終えてからファイルを閉じる（最大 10 秒待つ）。
     */
    fun close() {
        execute("close the trade journal") {
            try {
                writer?.close()
            } catch (failure: IOException) {
                plugin.logger.log(Level.WARNING, "Could not close the trade journal", failure)
            }
            writer = null
            // 閉じていない取引が無ければ、このファイルは復旧に不要
            val current = file
            if (current != null && carried.isEmpty()) current.delete()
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

    private fun execute(description: String, task: () -> Unit) {
        try {
            executor.execute {
                try {
                    task()
                } catch (failure: Exception) {
                    plugin.logger.log(Level.SEVERE, "Trade journal failure: could not $description", failure)
                }
            }
        } catch (_: RejectedExecutionException) {
            plugin.logger.severe("Trade journal is closed: could not $description")
        }
    }

    private fun openNewFile() {
        val name = "journal-${SimpleDateFormat("yyyyMMdd-HHmmss").format(Date())}-${UUID.randomUUID().toString().substring(0, 8)}.jsonl"
        val next = File(directory, name)
        val nextWriter = Files.newBufferedWriter(next.toPath(), StandardCharsets.UTF_8,
            StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        // ローテーション時は閉じていない取引の最新状態を新しいファイルへ引き継ぐ
        for (line in carried.values) {
            nextWriter.write(line)
            nextWriter.newLine()
        }
        nextWriter.flush()
        val previous = file
        writer?.close()
        file = next
        writer = nextWriter
        previous?.delete()
    }

    private fun append(record: JsonObject) {
        val output = writer ?: run {
            plugin.logger.severe("Trade journal is not open; lost record: $record")
            return
        }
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
            val last = LinkedHashMap<String, JsonObject>()
            try {
                Files.readAllLines(journal.toPath(), StandardCharsets.UTF_8).forEach { line ->
                    if (line.isBlank()) return@forEach
                    try {
                        val record = JsonParser.parseString(line).asJsonObject
                        last[record.get("id").asString] = record
                    } catch (failure: RuntimeException) {
                        // 書き込み途中で止まった最後の行など。残りは読み進める
                        plugin.logger.warning("Skipped an unreadable line in trade journal ${journal.path}")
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
            if (unresolved == 0) {
                journal.delete()
                continue
            }
            unresolvedTrades += unresolved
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
        if (entries.isEmpty()) {
            pending.delete()
            return
        }
        pendingDirectory.mkdirs()
        val array = JsonArray().apply { entries.forEach { add(it) } }
        // 途中で止まっても元のファイルが壊れないよう、一時ファイルに書いてから置き換える
        val temporary = File(pendingDirectory, "$owner.json.tmp")
        Files.write(temporary.toPath(), gson.toJson(array).toByteArray(StandardCharsets.UTF_8))
        Files.move(temporary.toPath(), pending.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** 受け取り待ちの一件（[item] は Util.serialize の YAML、[entry] は保存されていた項目そのもの） */
    class PendingItem(val id: String, val item: String, internal val entry: JsonObject)

    private companion object {
        const val ROTATE_BYTES = 8L * 1024 * 1024
    }
}
