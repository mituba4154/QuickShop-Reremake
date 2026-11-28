/*
 * This file is a part of project QuickShop, the name is ReloadResult.kt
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

package org.maxgamer.quickshop.util.reload

data class ReloadResult(
    var status: ReloadStatus,
    var reason: String?,
    var exception: Throwable?
) {
    /**
     * Lombok の @Builder と同じ API を保つビルダー（Java・Kotlin の各モジュールから使われている）。
     */
    class ReloadResultBuilder internal constructor() {
        private var status: ReloadStatus? = null
        private var reason: String? = null
        private var exception: Throwable? = null

        fun status(status: ReloadStatus) = apply { this.status = status }
        fun reason(reason: String?) = apply { this.reason = reason }
        fun exception(exception: Throwable?) = apply { this.exception = exception }

        fun build(): ReloadResult = ReloadResult(requireNotNull(status) { "status" }, reason, exception)

        override fun toString(): String =
            "ReloadResult.ReloadResultBuilder(status=$status, reason=$reason, exception=$exception)"
    }

    companion object {
        @JvmStatic
        fun builder(): ReloadResultBuilder = ReloadResultBuilder()
    }
}
