/*
 * This file is a part of project QuickShop, the name is CalculateUtil.kt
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
package org.maxgamer.quickshop.util

import java.math.BigDecimal
import java.math.MathContext

/** 経済計算は既存の DECIMAL32 の丸め規則を使う。 */
class CalculateUtil private constructor() {
    companion object {
        private val mathContext = MathContext.DECIMAL32

        @JvmStatic
        fun divide(dividend: Double, divisor: Double): Double =
            BigDecimal.valueOf(dividend).divide(BigDecimal.valueOf(divisor), mathContext).toDouble()

        @JvmStatic
        fun subtract(minuend: Double, subtrahend: Double): Double =
            BigDecimal.valueOf(minuend).subtract(BigDecimal.valueOf(subtrahend), mathContext).toDouble()

        @JvmStatic
        fun multiply(left: Double, right: Double): Double =
            BigDecimal.valueOf(left).multiply(BigDecimal.valueOf(right), mathContext).toDouble()

        @JvmStatic
        fun add(left: Double, right: Double): Double =
            BigDecimal.valueOf(left).add(BigDecimal.valueOf(right), mathContext).toDouble()
    }
}
