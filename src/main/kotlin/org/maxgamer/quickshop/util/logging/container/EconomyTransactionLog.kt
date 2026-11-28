/*
 * This file is a part of project QuickShop, the name is EconomyTransactionLog.kt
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

package org.maxgamer.quickshop.util.logging.container

import java.util.UUID

data class EconomyTransactionLog(
    @get:JvmName("isSuccess")
    var success: Boolean,
    var from: UUID?,
    var to: UUID?,
    var currency: String?,
    var tax: Double,
    var taxAccount: UUID?,
    var amount: Double,
    var lastError: String?
) : ReadableLog {
    override fun toReadableLog(): String =
        "Economy transaction (Last error: $lastError) ${if (success) "Success" else "Failed"},$from => $to for $amount(currency $currency, tax $tax), tax account is$taxAccount"
}
