/*
 * This file is a part of project QuickShop, the name is Result.kt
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

package org.maxgamer.quickshop.util.holder

import java.util.Objects

open class Result() {
    private var succeeded = false

    open var message: String? = null

    open var listener: String? = null

    constructor(message: String?) : this() {
        this.message = message
    }

    open val isSuccess: Boolean
        get() = succeeded

    open fun setResult(result: Boolean) {
        succeeded = result
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is Result && isSuccess == other.isSuccess && message == other.message && listener == other.listener)

    override fun hashCode(): Int = Objects.hash(isSuccess, message, listener)

    override fun toString(): String = "Result(result=$isSuccess, message=$message, listener=$listener)"

    companion object {
        /** 常に成功を表す不変の結果 */
        @JvmField
        val SUCCESS: Result = object : Result() {
            override var message: String?
                get() = ""
                set(_) {}

            override var listener: String?
                get() = ""
                set(_) {}

            override val isSuccess: Boolean
                get() = true

            override fun setResult(result: Boolean) {}
        }
    }
}
