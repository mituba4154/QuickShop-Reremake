/*
 * This file is a part of project QuickShop, the name is DatabaseManager.kt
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

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.plugin.IllegalPluginAccessException
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.Timer
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.WarningSender
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.sql.SQLException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * Queued database manager. Use queue to solve run SQL make server lagg issue.
 *
 * @param plugin plugin main class
 * @param database database core
 * @throws ConnectionException when database connection failed
 */
class DatabaseManager @Throws(DatabaseManager.ConnectionException::class) constructor(
    private val plugin: QuickShop,
    val database: AbstractDatabaseCore
) : Reloadable {
    private val sqlQueue = LinkedBlockingQueue<DatabaseTask>()
    private val warningSender = WarningSender(plugin, 600000)
    private var useQueue = false
    private var task: ScheduledTask? = null

    init {
        try {
            // 最も長いテーブル名で検証し、全テーブル名が識別子の制約に収まることを保証する。
            validateIdentifier(database.tablePrefix + "external_cache")
        } catch (failure: SQLException) {
            throw ConnectionException("Invalid database table prefix. Use letters, digits, and underscores.")
        }
        plugin.reloadManager.register(this)
        init()
    }

    @Throws(ConnectionException::class)
    private fun init() {
        useQueue = plugin.config.getBoolean("database.queue")
        task?.let {
            it.cancel()
            runTask()
        }
        val connection = database.getConnection()
        try {
            if (!connection.isValid) {
                throw ConnectionException("The database does not appear to be valid!")
            }
        } finally {
            connection.release()
        }
        if (useQueue) {
            try {
                val interval = plugin.config.getLong("database.queue-commit-interval").coerceAtLeast(1)
                task = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, { runTask() },
                    50, TimeUnit.SECONDS.toMillis(interval), TimeUnit.MILLISECONDS)
            } catch (e: IllegalPluginAccessException) {
                Util.debugLog("Plugin is disabled but trying create database task, move to Main Thread...")
                runTask()
            }
        }
    }

    /**
     * Returns true if the table exists
     *
     * @param table The table to check for
     * @return True if the table is found
     * @throws SQLException Throw exception when failed execute somethins on SQL
     */
    @Throws(SQLException::class)
    internal fun hasTable(table: String): Boolean {
        val connection = database.getConnection()
        try {
            connection.get().metaData.getTables(null, null, "%", null).use { rs ->
                while (rs.next()) {
                    if (table.equals(rs.getString("TABLE_NAME"), ignoreCase = true)) {
                        return true
                    }
                }
            }
        } finally {
            connection.release()
        }
        return false
    }

    /**
     * Returns true if the given table has the given column
     *
     * @param table  The table
     * @param column The column
     * @return True if the given table has the given column
     * @throws SQLException If the database isn't connected
     */
    @Throws(SQLException::class)
    fun hasColumn(table: String, column: String): Boolean {
        val quotedTable = quoteIdentifier(table)
        if (!hasTable(table)) {
            return false
        }
        val connection = database.getConnection()
        try {
            connection.get().prepareStatement("SELECT * FROM $quotedTable LIMIT 1").use { ps ->
                ps.executeQuery().use { rs ->
                    val metaData = rs.metaData
                    return (1..metaData.columnCount).any { metaData.getColumnLabel(it) == column }
                }
            }
        } catch (e: SQLException) {
            return false
        } finally {
            connection.release()
        }
    }

    /**
     * Internal method, runTasks in queue.
     *
     * キュー内のタスクを一つのトランザクションで実行する。各タスクの成否通知はコミット結果が確定してから行い、
     * コミットに失敗した場合や処理が中断した場合はロールバックして、成功扱いだったタスクにも失敗を通知する。
     */
    @Synchronized
    private fun runTask() { // synchronized for QUICKSHOP-WX
        if (sqlQueue.isEmpty()) {
            return
        }
        val succeeded = ArrayList<DatabaseTask>()
        val failed = ArrayList<Pair<DatabaseTask, SQLException>>()
        val dbConnection = database.getConnection()
        try {
            if (!dbConnection.isValid) {
                warningSender.sendWarn("Database connection unavailable. Queued writes will retry on the next flush.")
                return
            }
            val connection = dbConnection.get()
            //start our commit
            connection.autoCommit = false
            val commitTimer = Timer(true)
            while (true) {
                val timer = Timer(true)
                val task = sqlQueue.poll() ?: break
                val failure = task.execute(connection)
                if (failure == null) {
                    succeeded.add(task)
                } else {
                    failed.add(task to failure)
                    if (isTransactionRolledBack(failure)) {
                        // デッドロック等でトランザクション全体が巻き戻された。以降をコミットすると前段だけが失われる。
                        throw failure
                    }
                }
                warnIfSlow(timer.stopAndGetTimePassed(), 300)
            }
            connection.commit()
            connection.autoCommit = true
            warnIfSlow(commitTimer.stopAndGetTimePassed(), 5500)
        } catch (failure: Exception) {
            val connection = dbConnection.get()
            try {
                if (!connection.autoCommit) {
                    connection.rollback()
                    connection.autoCommit = true
                }
            } catch (rollbackFailure: SQLException) {
                failure.addSuppressed(rollbackFailure)
                try {
                    // 状態の分からない接続は閉じ、次回の取得で作り直させる。
                    connection.close()
                } catch (closeFailure: SQLException) {
                    failure.addSuppressed(closeFailure)
                }
            }
            val cause = failure as? SQLException ?: SQLException("Queued database writes were rolled back", failure)
            succeeded.forEach { failed.add(it to cause) }
            succeeded.clear()
            plugin.logger.log(Level.WARNING, "Could not flush queued database writes; ${failed.size} write(s) were rolled back", failure)
        } finally {
            dbConnection.release()
        }
        // コールバックは接続を返却してから呼ぶ。コールバック内で DB を使っても接続待ちにならない。
        for (task in succeeded) {
            try {
                task.notifySuccess()
            } catch (callbackFailure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "A database task success callback failed", callbackFailure)
            }
        }
        for ((task, failure) in failed) {
            try {
                task.notifyFailed(failure)
            } catch (callbackFailure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "A database task failure callback failed", callbackFailure)
            }
        }
    }

    private fun warnIfSlow(tookTime: Long, threshold: Long) {
        if (tookTime > threshold) {
            warningSender.sendWarn(
                "Database performance warning: It took too long time ($tookTime" +
                    "ms) to execute the task, it may cause the network connection with MySQL server or just MySQL server too slow, change to a better MySQL server or switch to a local SQLite database!"
            )
        }
    }

    /**
     * Run the DatabaseTask immediately with a dedicated connection.
     *
     * @param task The DatabaseTask you want to run.
     */
    fun runInstantTask(task: DatabaseTask) {
        val connection = database.getConnection()
        try {
            task.run(connection.get())
        } finally {
            connection.release()
        }
    }

    /**
     * Add DatabaseTask to queue waiting flush to database,
     *
     * @param task The DatabaseTask you want add in queue.
     */
    fun addDelayTask(task: DatabaseTask) {
        if (useQueue) {
            sqlQueue.offer(task)
        } else {
            runInstantTask(task)
        }
    }

    /**
     * Unload the DatabaseManager, run at onDisable()
     */
    @Synchronized
    fun unInit() {
        task?.let {
            if (!it.isCancelled) {
                it.cancel()
            }
        }
        plugin.logger.info("Please wait for the data to flush its data...")
        runTask()
        database.close()
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult(ReloadStatus.SUCCESS, null, null)

    /**
     * Represents a connection error, generally when the server can't connect to MySQL or something.
     */
    class ConnectionException internal constructor(msg: String) : Exception(msg) {
        private companion object {
            private const val serialVersionUID = 8348749992936357317L
        }
    }

    internal companion object {
        /**
         * SQL 識別子（テーブル名・列名）を検証する。英数字とアンダースコアのみ、64 文字以内（MySQL の上限）。
         */
        @Throws(SQLException::class)
        fun validateIdentifier(identifier: String?) {
            if (identifier == null || !IDENTIFIER.matches(identifier)) {
                throw SQLException("Invalid database identifier")
            }
        }

        /**
         * 識別子を検証し、バッククォートで引用して返す。
         * MySQL の既定 sql_mode ではダブルクォートが識別子にならないため、MySQL と SQLite の両方が受け付けるバッククォートを使う。
         */
        @Throws(SQLException::class)
        fun quoteIdentifier(identifier: String?): String {
            validateIdentifier(identifier)
            return "`$identifier`"
        }

        /**
         * SQLState クラス 40（トランザクションのロールバック）かどうか。
         */
        private fun isTransactionRolledBack(failure: SQLException): Boolean =
            failure.sqlState?.startsWith("40") == true

        private val IDENTIFIER = Regex("[A-Za-z0-9_]{1,64}")
    }
}
