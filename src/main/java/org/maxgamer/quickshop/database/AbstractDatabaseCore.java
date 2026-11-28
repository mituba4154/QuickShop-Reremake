/*
 * This file is a part of project QuickShop, the name is AbstractDatabaseCore.java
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

import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.TimeUnit;


/**
 * DatabaseCore abstract
 *
 * @author sandtechnology
 */
public abstract class AbstractDatabaseCore {
    /**
     * 接続の空きを待つ上限。単一接続の SQLite で解放漏れがあっても全 DB 処理が永久に止まらないようにする。
     */
    static final long CONNECTION_WAIT_TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(60);
    private boolean closed;

    /**
     * 呼び出し側は this のモニタを保持していること。期限を過ぎていれば false を返す。
     */
    boolean waitForConnection(long deadlineNanos) {
        long remainingMillis = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
        if (remainingMillis <= 0) {
            return false;
        }
        try {
            wait(remainingMillis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for a database connection", e);
        }
    }

    /**
     * 使用中の接続が返却されるまで待つ。期限内に返却されなければ false を返す。
     * 呼び出し側は this のモニタを保持していること。
     */
    boolean awaitRelease(DatabaseConnection connection, long deadlineNanos) {
        while (connection.isUsing()) {
            if (!waitForConnection(deadlineNanos)) {
                return false;
            }
        }
        return true;
    }

    synchronized void signalForNewConnection() {
        notifyAll();
    }

    void markClosed() {
        closed = true;
        notifyAll();
    }

    public String getTablePrefix() {
        return "";
    }

    /**
     * Close all not in-use connections created by DatabaseCore.
     */
    abstract void close();

    /**
     * Gets the database connection for executing queries on.
     *
     * @return The database connection, PLEASE MAKE SURE USING DatabaseConnection#release to CLOSE THE CONNECTION
     */
    @NotNull
    synchronized DatabaseConnection getConnection() {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONNECTION_WAIT_TIMEOUT_MILLIS);
        while (!closed) {
            DatabaseConnection connection = getConnection0();
            if (connection != null) {
                connection.markUsing();
                return connection;
            }
            if (!waitForConnection(deadline)) {
                throw new IllegalStateException("Timed out waiting for a database connection; a connection may have leaked");
            }
        }
        throw new IllegalStateException("Database is closed");
    }

    @Nullable
    abstract DatabaseConnection getConnection0();

    /**
     * Getting DatabaseCore impl name
     *
     * @return Impl name
     */
    public abstract @NotNull String getName();

    /**
     * Getting DatabaseCore owned by
     *
     * @return Owned by
     */
    public abstract @NotNull Plugin getPlugin();

}
