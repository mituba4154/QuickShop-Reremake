/*
 * This file is a part of project QuickShop, the name is DatabaseConnection.java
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

import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Level;

public class DatabaseConnection implements AutoCloseable {

    private final Connection connection;
    private final AbstractDatabaseCore databaseCore;
    private volatile boolean using;

    public DatabaseConnection(AbstractDatabaseCore databaseCore, Connection connection) {
        this.databaseCore = databaseCore;
        this.connection = connection;
    }

    public synchronized boolean isValid() {
        try {
            return !connection.isClosed() && connection.isValid(8000);
        } catch (SQLException ignored) {
            return false;
        } catch (AbstractMethodError ignored) {
            //driver not supported
            return true;
        }
    }

    /**
     * 未使用の接続を閉じる。使用中なら {@link ConnectionIsUsingException} を投げ、貸し出し状態には触れない。
     */
    @Override
    public void close() {
        // markUsing が失敗した場合は他者が使用中なので、release せずに例外を伝える。
        markUsing();
        try {
            closeQuietly();
        } finally {
            release();
        }
    }

    /**
     * 返却されないまま停止処理に入った接続を、貸し出し状態に関係なく閉じる。
     */
    void forceClose() {
        closeQuietly();
    }

    private void closeQuietly() {
        try {
            connection.close();
        } catch (SQLException failure) {
            databaseCore.getPlugin().getLogger().log(Level.WARNING, "Could not close the database connection cleanly", failure);
        }
    }

    synchronized void markUsing() {
        if (!using) {
            using = true;
        } else {
            throw new ConnectionIsUsingException();
        }
    }

    public synchronized Connection get() {
        if (using) {
            return connection;
        } else {
            throw new ConnectionIsNotUsingException();
        }
    }

    public void release() {
        synchronized (this) {
            if (!using) {
                throw new ConnectionIsNotUsingException();
            }
            using = false;
        }
        databaseCore.signalForNewConnection();
    }

    public boolean isUsing() {
        return using;
    }

    public static class ConnectionIsUsingException extends IllegalStateException {
    }

    public static class ConnectionIsNotUsingException extends IllegalStateException {
    }
}
