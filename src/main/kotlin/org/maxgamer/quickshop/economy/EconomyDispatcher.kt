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
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.api.economy.EconomyCore
import org.maxgamer.quickshop.util.Util
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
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
    private val queueSlots = Semaphore(MAX_QUEUED)

    @Volatile
    private var active: Job<*>? = null
    private var watchdog: ScheduledTask? = null
    private val drainScheduled = AtomicBoolean()
    private val draining = AtomicBoolean()

    @Volatile
    private var stopped = true

    /**
     * [task] をキューに積む。停止後・プラグイン無効化後は実行せず、[CancellationException] で完了する。
     */
    fun <T> submit(description: String, task: Supplier<T>): CompletableFuture<T> =
        enqueue(description, false, task)

    internal fun <T> submit(core: EconomyCore, description: String, task: () -> T): CompletableFuture<T> {
        if (core !is Economy_Vault) {
            return if (Util.isFolia()) unsafeProvider(description) else submit(description, task)
        }
        val provider = core.currentBinding()
            ?: return CompletableFuture.failedFuture(RejectedExecutionException("The Vault economy is unavailable: $description"))
        if (provider.asynchronous == null && Util.isFolia()) return unsafeProvider(description)
        if (provider.asynchronous?.canAccept == false) {
            return CompletableFuture.failedFuture(RejectedExecutionException("A previous VaultUnlocked operation is unresolved: $description"))
        }
        return enqueue(description, provider.asynchronous != null) { core.withBinding(provider, task) }
    }

    private fun <T> unsafeProvider(description: String): CompletableFuture<T> =
        CompletableFuture.failedFuture(RejectedExecutionException("The economy provider has no supported Folia execution contract: $description"))

    private fun <T> enqueue(description: String, asynchronous: Boolean, task: Supplier<T>): CompletableFuture<T> {
        val job = Job(description, asynchronous, task)
        if (stopped || !plugin.isEnabled) {
            job.future.completeExceptionally(CancellationException("The QuickShop economy queue is stopped: $description"))
            return job.future
        }
        if (active?.stalled?.get() == true || !queueSlots.tryAcquire()) {
            job.future.completeExceptionally(RejectedExecutionException("The QuickShop economy queue cannot accept: $description"))
            return job.future
        }
        queue.add(job)
        if ((stopped || active?.stalled?.get() == true) && queue.remove(job)) {
            queueSlots.release()
            job.future.completeExceptionally(CancellationException("The QuickShop economy queue is unavailable: $description"))
            return job.future
        }
        if (!asynchronous && !Util.isFolia() && Bukkit.isPrimaryThread()) {
            // Paper のメインスレッド = キューの実行スレッド。待たせずにその場で処理する
            drain(false, TICK_BUDGET_NANOS)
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
        watchdog?.cancel()
        watchdog = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, {
            val job = active ?: return@runAtFixedRate
            if (System.nanoTime() - job.startedAt < CALL_TIMEOUT_NANOS || !job.stalled.compareAndSet(false, true)) {
                return@runAtFixedRate
            }
            plugin.logger.severe("QuickShop economy call has not returned after 30 seconds: ${job.description}. " +
                "Economy admission is suspended. The call may have changed balances. Check the economy provider before taking action.")
            rejectQueued("An economy call has stalled")
        }, 1, 1, TimeUnit.SECONDS)
    }

    /**
     * 停止する。実行前のジョブは実行せずにキャンセルし、その件数を返す。
     * 実行中のジョブ（Folia でグローバルスレッドが動いている場合）はそのまま終わらせる。
     */
    fun stop(): Int {
        stopped = true
        watchdog?.cancel()
        watchdog = null
        return rejectQueued("QuickShop is shutting down")
    }

    private fun rejectQueued(reason: String): Int {
        var cancelled = 0
        while (true) {
            val job = queue.poll() ?: break
            queueSlots.release()
            job.future.completeExceptionally(CancellationException("$reason: ${job.description}"))
            cancelled++
        }
        return cancelled
    }

    private fun scheduleDrain() {
        if (stopped || draining.get() || !drainScheduled.compareAndSet(false, true)) return
        val head = queue.peek()
        if (head == null) {
            drainScheduled.set(false)
            if (queue.isNotEmpty()) scheduleDrain()
            return
        }
        try {
            val dispatch = Runnable {
                drainScheduled.set(false)
                drain(head.asynchronous, TICK_BUDGET_NANOS)
            }
            if (head.asynchronous) Bukkit.getAsyncScheduler().runNow(plugin) { dispatch.run() }
            else Bukkit.getGlobalRegionScheduler().run(plugin) { dispatch.run() }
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
    private fun drain(asynchronous: Boolean, budgetNanos: Long) {
        if (!draining.compareAndSet(false, true)) return
        val start = System.nanoTime()
        try {
            while (!stopped) {
                val job = queue.peek() ?: break
                if (job.asynchronous != asynchronous) break
                // 監視または停止が先頭を取り消した場合、次のジョブの実行契約を確認し直す。
                if (!queue.remove(job)) continue
                queueSlots.release()
                if (stopped) {
                    job.future.completeExceptionally(CancellationException("QuickShop is shutting down: ${job.description}"))
                    break
                }
                job.startedAt = System.nanoTime()
                active = job
                try {
                    job.run()
                } finally {
                    active = null
                    if (job.stalled.get() && !stopped) {
                        plugin.logger.info("The stalled economy call returned: ${job.description}. Economy admission resumed.")
                    }
                }
                if (System.nanoTime() - start > budgetNanos) break
            }
        } finally {
            draining.set(false)
        }
        if (!stopped && queue.isNotEmpty()) scheduleDrain()
    }

    private inner class Job<T>(val description: String, val asynchronous: Boolean, private val task: Supplier<T>) {
        val future = CompletableFuture<T>()
        val stalled = AtomicBoolean()
        var startedAt = 0L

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
        private const val MAX_QUEUED = 256
        private val CALL_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(30)
        private val TICK_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(40)
    }
}
