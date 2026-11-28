/*
 * This file is a part of project QuickShop, the name is SimplePriceLimiterCheckResult.kt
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

package org.maxgamer.quickshop.shop

import org.maxgamer.quickshop.api.shop.PriceLimiterCheckResult
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus

data class SimplePriceLimiterCheckResult(
    private var status: PriceLimiterStatus,
    private var min: Double,
    private var max: Double,
    private var priceShouldBe: Double,
    private var maxDigit: Int
) : PriceLimiterCheckResult {
    override fun getStatus(): PriceLimiterStatus = status

    override fun getMin(): Double = min

    override fun getMax(): Double = max

    override fun getPriceShouldBe(): Double = priceShouldBe

    override fun getMaxDigit(): Int = maxDigit

    fun min(min: Double): SimplePriceLimiterCheckResult = apply { this.min = min }

    fun max(max: Double): SimplePriceLimiterCheckResult = apply { this.max = max }

    fun priceShouldBe(priceShouldBe: Double): SimplePriceLimiterCheckResult = apply { this.priceShouldBe = priceShouldBe }

    fun status(status: PriceLimiterStatus): SimplePriceLimiterCheckResult = apply { this.status = status }
}
