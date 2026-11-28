package org.maxgamer.quickshop.util

import java.util.TreeMap

/**
 * @author "Ben-Hur Langoni Junior" on StackOverFlow page "https://stackoverflow.com/a/19759564"
 */
object RomanNumber {
    private val MAP = TreeMap<Int, String>().apply {
        put(1000, "M")
        put(900, "CM")
        put(500, "D")
        put(400, "CD")
        put(100, "C")
        put(90, "XC")
        put(50, "L")
        put(40, "XL")
        put(10, "X")
        put(9, "IX")
        put(5, "V")
        put(4, "IV")
        put(1, "I")
    }

    @JvmStatic
    fun toRoman(number: Int?): String = toRoman(number ?: 1)

    @JvmStatic
    fun toRoman(number: Int): String {
        // 1 未満は従来どおり "I"
        if (number < 1) {
            return "I"
        }
        val builder = StringBuilder()
        var rest = number
        while (rest > 0) {
            val key = MAP.floorKey(rest)
            builder.append(MAP.getValue(key))
            rest -= key
        }
        return builder.toString()
    }
}
