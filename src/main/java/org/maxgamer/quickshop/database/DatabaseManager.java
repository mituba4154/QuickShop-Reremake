/*
 * This file is a part of project QuickShop, the name is DatabaseManager.java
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

package org.maxgamer.quickshop.database;

import lombok.Getter;
import org.bukkit.plugin.IllegalPluginAccessException;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.util.Timer;
import org.maxgamer.quickshop.util.Util;
import org.maxgamer.quickshop.util.WarningSender;
import org.maxgamer.quickshop.util.reload.ReloadResult;
import org.maxgamer.quickshop.util.reload.ReloadStatus;
import org.maxgamer.quickshop.util.reload.Reloadable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Queued database manager. Use queue to solve run SQL make server lagg issue.
 */
public class DatabaseManager implements Reloadable {

    private final Queue<DatabaseTask> sqlQueue = new LinkedBlockingQueue<>();

    @NotNull
    @Getter
    private final AbstractDatabaseCore database;

    @NotNull
    private final QuickShop plugin;

    @NotNull
    private final WarningSender warningSender;
    private boolean useQueue;
    @Nullable
    private ScheduledTask task;

    /**
     * Queued database manager. Use queue to solve run SQL make server lagg issue.
     *
     * @param plugin plugin main class
     * @param dbCore database core
     * @throws ConnectionException when database connection failed
     */
    public DatabaseManager(@NotNull QuickShop plugin, @NotNull AbstractDatabaseCore dbCore) throws ConnectionException {
        this.plugin = plugin;
        this.warningSender = new WarningSender(plugin, 600000);
        this.database = dbCore;
        try {
            // 最も長いテーブル名で検証し、全テーブル名が識別子の制約に収まることを保証する。
            validateIdentifier(dbCore.getTablePrefix() + "external_cache");
        } catch (SQLException failure) {
            throw new ConnectionException("Invalid database table prefix. Use letters, digits, and underscores.");
        }
        plugin.getReloadManager().register(this);
        init();

    }

    private void init() throws ConnectionException {
        this.useQueue = plugin.getConfig().getBoolean("database.queue");
        if (task != null) {
            task.cancel();
            runTask();
        }
        DatabaseConnection connection = database.getConnection();
        try {
            if (!connection.isValid()) {
                throw new DatabaseManager.ConnectionException("The database does not appear to be valid!");
            }
        } finally {
            connection.release();
        }
        if (useQueue) {
            try {
                long interval = Math.max(1, plugin.getConfig().getLong("database.queue-commit-interval"));
                task = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, scheduled -> runTask(),
                        50, TimeUnit.SECONDS.toMillis(interval), TimeUnit.MILLISECONDS);
            } catch (IllegalPluginAccessException e) {
                Util.debugLog("Plugin is disabled but trying create database task, move to Main Thread...");
                runTask();
            }
        }
    }

    /**
     * SQL 識別子（テーブル名・列名）を検証する。英数字とアンダースコアのみ、64 文字以内（MySQL の上限）。
     */
    static void validateIdentifier(String identifier) throws SQLException {
        if (identifier == null || !identifier.matches("[A-Za-z0-9_]{1,64}")) {
            throw new SQLException("Invalid database identifier");
        }
    }

    /**
     * 識別子を検証し、バッククォートで引用して返す。
     * MySQL の既定 sql_mode ではダブルクォートが識別子にならないため、MySQL と SQLite の両方が受け付けるバッククォートを使う。
     */
    static String quoteIdentifier(String identifier) throws SQLException {
        validateIdentifier(identifier);
        return "`" + identifier + "`";
    }

    /**
     * Returns true if the table exists
     *
     * @param table The table to check for
     * @return True if the table is found
     * @throws SQLException Throw exception when failed execute somethins on SQL
     */
    boolean hasTable(@NotNull String table) throws SQLException {
        DatabaseConnection connection = database.getConnection();
        boolean match = false;
        try (ResultSet rs = connection.get().getMetaData().getTables(null, null, "%", null)) {
            while (rs.next()) {
                if (table.equalsIgnoreCase(rs.getString("TABLE_NAME"))) {
                    match = true;
                    break;
                }
            }
        } finally {
            connection.release();
        }
        return match;
    }

    /**
     * Returns true if the given table has the given column
     *
     * @param table  The table
     * @param column The column
     * @return True if the given table has the given column
     * @throws SQLException If the database isn't connected
     */
    public boolean hasColumn(@NotNull String table, @NotNull String column) throws SQLException {
        String quotedTable = quoteIdentifier(table);
        if (!hasTable(table)) {
            return false;
        }

        DatabaseConnection connection = database.getConnection();
        String query = "SELECT * FROM " + quotedTable + " LIMIT 1";
        boolean match = false;
        try (PreparedStatement ps = connection.get().prepareStatement(query); ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData metaData = rs.getMetaData();
            for (int i = 1; i <= metaData.getColumnCount(); i++) {
                if (metaData.getColumnLabel(i).equals(column)) {
                    match = true;
                    break;
                }
            }
        } catch (SQLException e) {
            return match;
        } finally {
            connection.release();
        }
        return match; // Uh, wtf.
    }

    /**
     * Internal method, runTasks in queue.
     * <p>
     * キュー内のタスクを一つのトランザクションで実行する。各タスクの成否通知はコミット結果が確定してから行い、
     * コミットに失敗した場合や処理が中断した場合はロールバックして、成功扱いだったタスクにも失敗を通知する。
     */
    private synchronized void runTask() { // synchronized for QUICKSHOP-WX
        if (sqlQueue.isEmpty()) {
            return;
        }
        List<DatabaseTask> succeeded = new ArrayList<>();
        List<Map.Entry<DatabaseTask, SQLException>> failed = new ArrayList<>();
        DatabaseConnection dbconnection = this.database.getConnection();
        try {
            if (!dbconnection.isValid()) {
                warningSender.sendWarn("Database connection unavailable. Queued writes will retry on the next flush.");
                return;
            }
            Connection connection = dbconnection.get();
            //start our commit
            connection.setAutoCommit(false);
            Timer ctimer = new Timer(true);
            while (true) {
                Timer timer = new Timer(true);
                DatabaseTask task = sqlQueue.poll();
                if (task == null) {
                    break;
                }

                SQLException failure = task.execute(connection);
                if (failure == null) {
                    succeeded.add(task);
                } else {
                    failed.add(new AbstractMap.SimpleImmutableEntry<>(task, failure));
                    if (isTransactionRolledBack(failure)) {
                        // デッドロック等でトランザクション全体が巻き戻された。以降をコミットすると前段だけが失われる。
                        throw failure;
                    }
                }
                long tookTime = timer.stopAndGetTimePassed();
                if (tookTime > 300) {
                    warningSender.sendWarn(
                            "Database performance warning: It took too long time ("
                                    + tookTime
                                    + "ms) to execute the task, it may cause the network connection with MySQL server or just MySQL server too slow, change to a better MySQL server or switch to a local SQLite database!");
                }
            }
            connection.commit();
            connection.setAutoCommit(true);
            long tookTime = ctimer.stopAndGetTimePassed();
            if (tookTime > 5500) {
                warningSender.sendWarn(
                        "Database performance warning: It took too long time ("
                                + tookTime
                                + "ms) to execute the task, it may cause the network connection with MySQL server or just MySQL server too slow, change to a better MySQL server or switch to a local SQLite database!");
            }

        } catch (SQLException | RuntimeException failure) {
            Connection connection = dbconnection.get();
            try {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
                try {
                    // 状態の分からない接続は閉じ、次回の取得で作り直させる。
                    connection.close();
                } catch (SQLException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            SQLException cause = failure instanceof SQLException
                    ? (SQLException) failure
                    : new SQLException("Queued database writes were rolled back", failure);
            for (DatabaseTask task : succeeded) {
                failed.add(new AbstractMap.SimpleImmutableEntry<>(task, cause));
            }
            succeeded.clear();
            plugin.getLogger().log(Level.WARNING, "Could not flush queued database writes; " + failed.size() + " write(s) were rolled back", failure);
        } finally {
            dbconnection.release();
        }
        // コールバックは接続を返却してから呼ぶ。コールバック内で DB を使っても接続待ちにならない。
        for (DatabaseTask task : succeeded) {
            try {
                task.notifySuccess();
            } catch (RuntimeException callbackFailure) {
                plugin.getLogger().log(Level.WARNING, "A database task success callback failed", callbackFailure);
            }
        }
        for (Map.Entry<DatabaseTask, SQLException> entry : failed) {
            try {
                entry.getKey().notifyFailed(entry.getValue());
            } catch (RuntimeException callbackFailure) {
                plugin.getLogger().log(Level.WARNING, "A database task failure callback failed", callbackFailure);
            }
        }
    }

    /**
     * SQLState クラス 40（トランザクションのロールバック）かどうか。
     */
    private static boolean isTransactionRolledBack(SQLException failure) {
        String state = failure.getSQLState();
        return state != null && state.startsWith("40");
    }

    /**
     * Add DatabaseTask to queue waiting flush to database,
     *
     * @param task The DatabaseTask you want add in queue.
     */
    public void runInstantTask(DatabaseTask task) {
        DatabaseConnection connection = database.getConnection();
        try {
            task.run(connection.get());
        } finally {
            connection.release();
        }
    }

    /**
     * Add DatabaseTask to queue waiting flush to database,
     *
     * @param task The DatabaseTask you want add in queue.
     */
    public void addDelayTask(DatabaseTask task) {
        if (useQueue) {
            sqlQueue.offer(task);
        } else {
            runInstantTask(task);
        }
    }

    /**
     * Unload the DatabaseManager, run at onDisable()
     */
    public synchronized void unInit() {
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
        plugin.getLogger().info("Please wait for the data to flush its data...");
        runTask();
        database.close();
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    @Override
    public ReloadResult reloadModule() throws Exception {
        //init();
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build();
    }


    /**
     * Represents a connection error, generally when the server can't connect to MySQL or something.
     */
    public static final class ConnectionException extends Exception {
        private static final long serialVersionUID = 8348749992936357317L;

        private ConnectionException(String msg) {
            super(msg);
        }

    }
}