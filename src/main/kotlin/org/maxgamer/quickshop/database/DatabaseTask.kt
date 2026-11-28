/*
 * This file is a part of project QuickShop, the name is DatabaseTask.kt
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
import java.sql.PreparedStatement
import java.sql.SQLException

class DatabaseTask @JvmOverloads constructor(
    private val statement: String,
    private val task: Task = Task {}
) {
    fun run(connection: Connection) {
        try {
            connection.prepareStatement(statement).use { prepared ->
                task.edit(prepared)
                prepared.execute()
            }
        } catch (exception: SQLException) {
            task.onFailed(exception)
            return
        }
        task.onSuccess()
    }

    override fun toString(): String = "DatabaseTask(statement=$statement, task=$task)"

    fun interface Task {
        @Throws(SQLException::class)
        fun edit(statement: PreparedStatement)

        fun onSuccess() = Unit

        fun onFailed(exception: SQLException) {
            exception.printStackTrace()
        }
    }
}
