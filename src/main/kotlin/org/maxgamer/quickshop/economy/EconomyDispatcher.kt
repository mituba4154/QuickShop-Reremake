/*
 * This file is a part of project QuickShop, the name is EconomyDispatcher.kt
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

import org.bukkit.Bukkit
import org.bukkit.plugin.Plugin
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Supplier
import java.util.logging.Level

/**
 * QuickShop 内部の経済処理（残高照会・入出金・EconomyTransaction の commit と補償）を一本の直列キューで実行する。
 *
 * 実行スレッドは GlobalRegionScheduler とする。
 * - Paper ではメインスレッドになり、Vault 系の経済プラグインの多くが前提とするスレッドと一致する。
 * - Folia では単一のグローバルリージョンで一件ずつ実行されるので、リージョンスレッドを止めずに直列化できる。
 *   旧 EconomyLock のような時間待ちのロックは不要で、同じ口座への並行操作も到着順に処理される。
 *
 * 呼び出し側は結果を [CompletableFuture] で受け取り、所有スレッド（プレイヤー・ショップ）へスケジュールし直して適用する。
 * 完了コールバックはキューのスレッドで同期的に呼ばれるので、そこでブロックや実体に触れてはいけない。
 *
 * Paper のメインスレッドから投入された場合はその場でキューを処理する。取引が従来どおり同じティックで完結し、
 * Paper での体感が変わらない。Folia ではリージョンスレッドから投入されるため、常に次のグローバルティックで処理する。
 *
 * EconomyCommitEvent など、決済の中で発火するイベントはキューのスレッドで発火する。
 *
 * 公開 API の同期メソッド（EconomyTransaction#commit など）はキューを経由せず呼び出し元のスレッドで実行される。
 * キュー外からの呼び出しとプロバイダーのスレッド安全性は、その呼び出し元の責任とする。
 */
class EconomyDispatcher(private val plugin: Plugin) {
    private val queue = ConcurrentLinkedQueue<Job<*>>()
    private val drainScheduled = AtomicBoolean()
    private val draining = AtomicBoolean()

    @Volatile
    private var stopped = false

    /**
     * [task] をキューに積む。停止後・プラグイン無効化後は実行せず、[CancellationException] で完了する。
     */
    fun <T> submit(description: String, task: Supplier<T>): CompletableFuture<T> {
        val job = Job(description, task)
        if (stopped || !plugin.isEnabled) {
            job.future.completeExceptionally(CancellationException("The QuickShop economy queue is stopped: $description"))
            return job.future
        }
        queue.add(job)
        if (stopped && queue.remove(job)) {
            // stop() と入れ違いになった。積んだままだと誰も完了させない
            job.future.completeExceptionally(CancellationException("The QuickShop economy queue is stopped: $description"))
            return job.future
        }
        if (!FOLIA && Bukkit.isPrimaryThread()) {
            // Paper のメインスレッド = キューの実行スレッド。待たせずにその場で処理する
            drain(Long.MAX_VALUE)
        } else {
            scheduleDrain()
        }
        return job.future
    }

    fun <T> submit(description: String, task: () -> T): CompletableFuture<T> = submit(description, Supplier(task))

    /** 有効化時に呼ぶ（同じインスタンスが再び有効化された場合に受け付けを再開する） */
    fun start() {
        // 無効化時に予約済みの処理がスケジューラごと取り消されていると、予約中の印が残って二度と処理されなくなる
        drainScheduled.set(false)
        stopped = false
    }

    /**
     * 停止する。実行前のジョブは実行せずにキャンセルし、その件数を返す。
     * 実行中のジョブ（Folia でグローバルスレッドが動いている場合）はそのまま終わらせる。
     */
    fun stop(): Int {
        stopped = true
        var cancelled = 0
        while (true) {
            val job = queue.poll() ?: break
            job.future.completeExceptionally(CancellationException("QuickShop is shutting down: ${job.description}"))
            cancelled++
        }
        return cancelled
    }

    private fun scheduleDrain() {
        if (!drainScheduled.compareAndSet(false, true)) return
        try {
            Bukkit.getGlobalRegionScheduler().run(plugin) {
                drainScheduled.set(false)
                drain(TICK_BUDGET_NANOS)
            }
        } catch (failure: RuntimeException) {
            // プラグイン無効化中などでスケジュールできない。積まれたジョブは実行しない
            drainScheduled.set(false)
            plugin.logger.log(Level.WARNING, "Could not schedule the economy queue; pending economy calls are cancelled.", failure)
            stop()
        }
    }

    /**
     * キューを処理する。同時に処理するのは一か所だけで、処理中に積まれたジョブも同じループで拾う。
     * 一回のティックで [budgetNanos] を超えたら残りは次のティックへ回す（グローバルリージョンの他の処理を止めすぎない）。
     */
    private fun drain(budgetNanos: Long) {
        if (!draining.compareAndSet(false, true)) return
        val start = System.nanoTime()
        try {
            while (!stopped) {
                val job = queue.poll() ?: break
                job.run()
                if (System.nanoTime() - start > budgetNanos) break
            }
        } finally {
            draining.set(false)
        }
        if (!stopped && queue.isNotEmpty()) scheduleDrain()
    }

    private inner class Job<T>(val description: String, private val task: Supplier<T>) {
        val future = CompletableFuture<T>()

        fun run() {
            val value = try {
                task.get()
            } catch (failure: Throwable) {
                plugin.logger.log(Level.SEVERE, "Economy call failed with an unexpected exception: $description", failure)
                future.completeExceptionally(failure)
                return
            }
            future.complete(value)
        }
    }

    companion object {
        private val TICK_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(40)

        /** Folia（リージョン化されたサーバー）かどうか。Paper では isPrimaryThread がキューの実行スレッドと一致する */
        @JvmField
        val FOLIA: Boolean = try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer")
            true
        } catch (_: ClassNotFoundException) {
            false
        }
    }
}
