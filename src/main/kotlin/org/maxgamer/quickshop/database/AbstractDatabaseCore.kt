/*
 * This file is a part of project QuickShop, the name is AbstractDatabaseCore.kt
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

package org.maxgamer.quickshop.database

import org.bukkit.plugin.Plugin
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * DatabaseCore abstract
 *
 * 接続の貸し出しと返却待ちはこのクラスのロックで直列化する。[getConnection0] と [close] はロックを保持した状態で呼ばれる。
 *
 * @author sandtechnology
 */
abstract class AbstractDatabaseCore {
    private val lock = ReentrantLock()
    private val released = lock.newCondition()
    private var closed = false

    open val tablePrefix: String
        get() = ""

    /**
     * Getting DatabaseCore impl name
     */
    abstract val name: String

    /**
     * Getting DatabaseCore owned by
     */
    abstract val plugin: Plugin

    /**
     * 新しい接続を閉じ、使用中の接続の返却を待ってから全接続を閉じる。
     */
    internal fun close() = lock.withLock {
        closed = true
        released.signalAll()
        closeConnections(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONNECTION_WAIT_TIMEOUT_MILLIS))
    }

    /**
     * Close all connections created by DatabaseCore. 呼び出し時はロック保持済み。
     */
    internal abstract fun closeConnections(deadlineNanos: Long)

    /**
     * 空いている接続を返す。無ければ null。呼び出し時はロック保持済み。
     */
    internal abstract fun getConnection0(): DatabaseConnection?

    /**
     * Gets the database connection for executing queries on.
     *
     * @return The database connection, PLEASE MAKE SURE USING DatabaseConnection#release to CLOSE THE CONNECTION
     */
    internal fun getConnection(): DatabaseConnection = lock.withLock {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONNECTION_WAIT_TIMEOUT_MILLIS)
        while (!closed) {
            val connection = getConnection0()
            if (connection != null) {
                connection.markUsing()
                return connection
            }
            if (!awaitSignal(deadline)) {
                throw IllegalStateException("Timed out waiting for a database connection; a connection may have leaked")
            }
        }
        throw IllegalStateException("Database is closed")
    }

    internal fun signalForNewConnection() = lock.withLock { released.signalAll() }

    /**
     * 使用中の接続が返却されるまで待つ。期限内に返却されなければ false。呼び出し時はロック保持済み。
     */
    internal fun awaitRelease(connection: DatabaseConnection, deadlineNanos: Long): Boolean {
        while (connection.isUsing) {
            if (!awaitSignal(deadlineNanos)) {
                return false
            }
        }
        return true
    }

    private fun awaitSignal(deadlineNanos: Long): Boolean {
        val remaining = deadlineNanos - System.nanoTime()
        if (remaining <= 0) {
            return false
        }
        try {
            released.awaitNanos(remaining)
            return true
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted while waiting for a database connection", interrupted)
        }
    }

    internal companion object {
        /**
         * 接続の空きを待つ上限。単一接続の SQLite で解放漏れがあっても全 DB 処理が永久に止まらないようにする。
         */
        val CONNECTION_WAIT_TIMEOUT_MILLIS: Long = TimeUnit.SECONDS.toMillis(60)
    }
}
