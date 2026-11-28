/*
 * This file is a part of project QuickShop, the name is DatabaseConnection.kt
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

import java.sql.Connection
import java.sql.SQLException
import java.util.logging.Level

class DatabaseConnection(
    private val databaseCore: AbstractDatabaseCore,
    private val connection: Connection
) : AutoCloseable {

    @Volatile
    var isUsing: Boolean = false
        private set

    val isValid: Boolean
        @Synchronized get() = try {
            !connection.isClosed && connection.isValid(8000)
        } catch (ignored: SQLException) {
            false
        } catch (ignored: AbstractMethodError) {
            // driver not supported
            true
        }

    /**
     * 未使用の接続を閉じる。使用中なら [ConnectionIsUsingException] を投げ、貸し出し状態には触れない。
     */
    override fun close() {
        // markUsing が失敗した場合は他者が使用中なので、release せずに例外を伝える。
        markUsing()
        try {
            closeQuietly()
        } finally {
            release()
        }
    }

    /**
     * 返却されないまま停止処理に入った接続を、貸し出し状態に関係なく閉じる。
     */
    internal fun forceClose() = closeQuietly()

    private fun closeQuietly() {
        try {
            connection.close()
        } catch (failure: SQLException) {
            databaseCore.plugin.logger.log(Level.WARNING, "Could not close the database connection cleanly", failure)
        }
    }

    @Synchronized
    internal fun markUsing() {
        if (isUsing) {
            throw ConnectionIsUsingException()
        }
        isUsing = true
    }

    @Synchronized
    fun get(): Connection {
        if (!isUsing) {
            throw ConnectionIsNotUsingException()
        }
        return connection
    }

    fun release() {
        synchronized(this) {
            if (!isUsing) {
                throw ConnectionIsNotUsingException()
            }
            isUsing = false
        }
        databaseCore.signalForNewConnection()
    }

    class ConnectionIsUsingException : IllegalStateException()

    class ConnectionIsNotUsingException : IllegalStateException()
}
