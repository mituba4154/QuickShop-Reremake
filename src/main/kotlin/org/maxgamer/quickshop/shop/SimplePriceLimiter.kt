/*
 * This file is a part of project QuickShop, the name is SimplePriceLimiter.kt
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

import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.PriceLimiter
import org.maxgamer.quickshop.api.shop.PriceLimiterCheckResult
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.util.CalculateUtil
import org.maxgamer.quickshop.util.Util
import java.math.BigDecimal
import java.math.RoundingMode

data class SimplePriceLimiter(
    var minPrice: Double,
    var maxPrice: Double,
    var isAllowFreeShop: Boolean,
    var isWholeNumberOnly: Boolean,
    var maximumDigitsInPrice: Int
) : PriceLimiter {
    constructor(plugin: QuickShop) : this(
        plugin.config.getDouble("shop.minimum-price"),
        plugin.config.getDouble("shop.maximum-price"),
        plugin.config.getBoolean("shop.allow-free-shop"),
        plugin.config.getBoolean("whole-number-prices-only"),
        plugin.config.getInt("shop.maximum-digits-in-price", -1)
    )

    override fun check(stack: ItemStack, price: Double): PriceLimiterCheckResult {
        val result = SimplePriceLimiterCheckResult(
            PriceLimiterStatus.PASS, minPrice, maxPrice, price, maximumDigitsInPrice
        )

        if (!price.isFinite() || stack.amount <= 0) {
            return result.status(PriceLimiterStatus.NOT_VALID).priceShouldBe(minPrice)
        }
        if (price < 0 || (price == 0.0 && !isAllowFreeShop)) {
            return result.status(PriceLimiterStatus.REACHED_PRICE_MIN_LIMIT).priceShouldBe(minPrice)
        }

        val decimal = BigDecimal.valueOf(price).stripTrailingZeros()
        if (maximumDigitsInPrice >= 0 && decimal.scale() > maximumDigitsInPrice) {
            val rounded = decimal.setScale(maximumDigitsInPrice, RoundingMode.DOWN)
            return result.status(PriceLimiterStatus.REACH_DIGITS_LIMIT).priceShouldBe(rounded.toDouble())
        }
        if (isWholeNumberOnly && decimal.scale() > 0) {
            return result.status(PriceLimiterStatus.NOT_A_WHOLE_NUMBER).priceShouldBe(kotlin.math.floor(price))
        }
        if (price != 0.0) {
            if (price < minPrice) {
                return result.status(PriceLimiterStatus.REACHED_PRICE_MIN_LIMIT).priceShouldBe(minPrice)
            }
            if (maxPrice != -1.0 && price > maxPrice) {
                return result.status(PriceLimiterStatus.REACHED_PRICE_MAX_LIMIT).priceShouldBe(maxPrice)
            }
        }

        val materialLimits = Util.getPriceRestriction(stack.type) ?: return result
        val (minimum, maximum) = materialLimits
        result.min(minimum).max(maximum)
        if (price == 0.0) return result

        val perItemPrice = if (QuickShop.getInstance().isAllowStack) {
            CalculateUtil.divide(price, stack.amount.toDouble())
        } else {
            price
        }
        return when {
            perItemPrice < minimum -> result.status(PriceLimiterStatus.PRICE_RESTRICTED).priceShouldBe(minimum)
            perItemPrice > maximum -> result.status(PriceLimiterStatus.PRICE_RESTRICTED).priceShouldBe(maximum)
            else -> result
        }
    }
}
