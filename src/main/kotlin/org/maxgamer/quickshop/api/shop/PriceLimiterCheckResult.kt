/*
 * This file is a part of project QuickShop, the name is PriceLimiterCheckResult.kt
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

package org.maxgamer.quickshop.api.shop

import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.MsgUtil

/**
 * Result of PriceLimiter check
 */
interface PriceLimiterCheckResult {
    /**
     * Getting final result
     *
     * @return Result
     */
    val status: PriceLimiterStatus

    /**
     * Getting this type of item min allowed price is
     *
     * @return Min price
     */
    val min: Double

    /**
     * Getting this type of item max allowed price is
     *
     * @return Max price
     */
    val max: Double

    /**
     * Get the price max digit should be
     *
     * @return the max digit limit
     */
    val maxDigit: Int
        get() = -1

    /**
     * Get the price should be in this limitation
     *
     * @return the price after adjusted
     */
    val priceShouldBe: Double
        get() = min

    fun sendErrorMsg(plugin: QuickShop, sender: CommandSender, input: String, itemName: String) {
        val maxPriceStr: String
        val minPriceStr: String
        if (plugin.config.getBoolean("use-decimal-format")) {
            maxPriceStr = MsgUtil.decimalFormat(max)
            minPriceStr = MsgUtil.decimalFormat(min)
        } else {
            maxPriceStr = max.toString()
            minPriceStr = min.toString()
        }
        when (status) {
            PriceLimiterStatus.REACHED_PRICE_MIN_LIMIT -> plugin.text().of(sender, "price-too-cheap", minPriceStr).send()
            PriceLimiterStatus.REACHED_PRICE_MAX_LIMIT -> plugin.text().of(sender, "price-too-high", maxPriceStr).send()
            PriceLimiterStatus.NOT_VALID -> plugin.text().of(sender, "not-a-number", input).send()
            PriceLimiterStatus.NOT_A_WHOLE_NUMBER -> plugin.text().of(sender, "not-a-integer", input).send()
            PriceLimiterStatus.REACH_DIGITS_LIMIT -> plugin.text().of(sender, "digits-reach-the-limit", maxDigit.toString()).send()
            else -> plugin.text().of(sender, "restricted-prices", itemName, minPriceStr, maxPriceStr).send()
        }
    }
}
