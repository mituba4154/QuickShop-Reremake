/*
 * This file is a part of project QuickShop, the name is UtilTest.kt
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

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import java.util.UUID

class UtilTest {

    @Test
    fun array2String() {
        Assertions.assertEquals("A, B, C", Util.array2String(arrayOf("A", "B", "C")))
    }

    @Test
    fun boolean2Status() {
        Assertions.assertEquals("Enabled", Util.boolean2Status(true))
        Assertions.assertEquals("Disabled", Util.boolean2Status(false))
    }

    @Test
    fun isClassAvailable() {
        Assertions.assertTrue(Util.isClassAvailable(javaClass.name))
        Assertions.assertFalse(Util.isClassAvailable("random.Class"))
    }

    @Test
    fun isUUID() {
        Assertions.assertTrue(Util.isUUID("b188beda-8bfb-ed66-65e5-25147a4617cf"))
        Assertions.assertFalse(Util.isUUID("b188beda8bfbed6665e525147a4617cf"))
        Assertions.assertFalse(Util.isUUID("?"))
    }

    @Test
    fun list2String() {
        Assertions.assertEquals("1, 2, 3, 4, 5", Util.list2String(listOf("1", "2", "3", "4", "5")))
    }

    @Test
    fun firstUppercase() {
        Assertions.assertEquals("Quickshop", Util.firstUppercase("quickshop"))
    }

    @Test
    fun mergeArgs() {
        Assertions.assertEquals("yaa hoo woo", Util.mergeArgs(arrayOf("yaa", "hoo", "woo")))
    }

    @Test
    fun testArray2String() {
        Assertions.assertEquals("aaa, bbb, ccc, ddd", Util.array2String(arrayOf("aaa", "bbb", "ccc", "ddd")))
    }

    @Test
    fun testIsClassAvailable() {
        Assertions.assertTrue(Util.isClassAvailable("java.lang.String"))
        Assertions.assertFalse(Util.isClassAvailable("java.lang.NotExistedClassLoL"))
    }

    @Test
    fun isMethodAvailable() {
        Assertions.assertTrue(Util.isMethodAvailable(String::class.java.name, "toLowerCase"))
        Assertions.assertFalse(Util.isMethodAvailable(String::class.java.name, "P90 RUSH B"))
    }

    @Test
    fun testIsUUID() {
        val uuid = UUID.randomUUID()
        Assertions.assertTrue(Util.isUUID(uuid.toString()))
        Assertions.assertTrue(Util.isUUID(Util.getNilUniqueId().toString()))
        Assertions.assertFalse(Util.isUUID(uuid.toString().replace("-", "")))
    }

    @Test
    fun prettifyText() {
        Assertions.assertEquals("Diamond", Util.prettifyText("DIAMOND"))
    }

    @Test
    fun testFirstUppercase() {
        Assertions.assertEquals("Foobar", Util.firstUppercase("foobar"))
    }

    @Test
    fun getNilUniqueId() {
        Assertions.assertEquals(UUID(0, 0), Util.getNilUniqueId())
    }
}
