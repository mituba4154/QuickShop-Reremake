/*
 * This file is a part of project QuickShop, the name is SQLiteCore.kt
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

import org.maxgamer.quickshop.QuickShop
import java.io.File
import java.io.IOException
import java.sql.DriverManager
import java.sql.SQLException

class SQLiteCore(
    override val plugin: QuickShop,
    private val dbFile: File
) : AbstractDatabaseCore() {
    private var connection: DatabaseConnection? = null

    override val name: String
        get() = "BuiltIn-SQLite"

    override fun closeConnections(deadlineNanos: Long) {
        val current = connection ?: return
        if (awaitRelease(current, deadlineNanos)) {
            current.close()
        } else {
            plugin.logger.warning("A SQLite connection was not released before shutdown; closing it anyway.")
            current.forceClose()
        }
        connection = null
    }

    override fun getConnection0(): DatabaseConnection? {
        val current = connection ?: return genConnection()
        if (current.isUsing) {
            return null
        }
        if (current.isValid) {
            return current
        }
        current.close()
        return genConnection()
    }

    private fun genConnection(): DatabaseConnection {
        if (!dbFile.exists()) {
            try {
                // So we need a new file.
                dbFile.createNewFile()
            } catch (e: IOException) {
                throw IllegalStateException("Sqlite database file create failed", e)
            }
        }
        try {
            Class.forName("org.sqlite.JDBC")
            return DatabaseConnection(this, DriverManager.getConnection("jdbc:sqlite:$dbFile")).also { connection = it }
        } catch (e: ClassNotFoundException) {
            throw IllegalStateException("Sqlite driver is not found", e)
        } catch (e: SQLException) {
            throw IllegalStateException("Start sqlite database connection failed", e)
        }
    }
}
