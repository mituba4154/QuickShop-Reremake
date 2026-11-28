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


/**
 * DatabaseCore abstract
 *
 * @author sandtechnology
 */
public abstract class AbstractDatabaseCore {
    private boolean closed;

    void waitForConnection() {
        try {
            wait();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for a database connection", e);
        }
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
        while (!closed) {
            DatabaseConnection connection = getConnection0();
            if (connection != null) {
                connection.markUsing();
                return connection;
            }
            waitForConnection();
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
