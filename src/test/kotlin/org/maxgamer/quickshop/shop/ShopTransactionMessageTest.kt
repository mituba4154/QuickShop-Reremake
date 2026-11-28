/*
 * This file is a part of project QuickShop, the name is ShopTransactionMessageTest.kt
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

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.maxgamer.quickshop.TestBukkitBase
import org.maxgamer.quickshop.localization.LocalizedMessagePair

class ShopTransactionMessageTest : TestBukkitBase() {
    private fun roundTrip(json: String): ShopTransactionMessageContainer =
        ShopTransactionMessageContainer.fromJson(ShopTransactionMessageContainer.fromJson(json).toJson())

    private fun roundTrip(container: ShopTransactionMessageContainer): ShopTransactionMessageContainer =
        ShopTransactionMessageContainer.fromJson(container.toJson())

    @Test
    fun testV1PlainMessage() {
        val container = roundTrip("233333")
        Assertions.assertEquals("233333", container.getMessage(null))
        Assertions.assertNull(container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
    }

    @Test
    fun testV2PlainMessage() {
        val hoverItem = "item:\n  ==: org.bukkit.inventory.ItemStack\n  v: 2730\n  type: JUNGLE_LOG\n"
        var container = roundTrip("{\"message\":\"233333\",\"hoverItem\":\"item:\\n  \\u003d\\u003d: org.bukkit.inventory.ItemStack\\n  v: 2730\\n  type: JUNGLE_LOG\\n\",\"hoverText\":\"233333\"}")
        Assertions.assertEquals("233333", container.getMessage(null))
        Assertions.assertEquals(hoverItem, container.hoverItemStr)
        Assertions.assertEquals("233333", container.getHoverText(null))
        container = roundTrip("{\"message\":\"233333\",\"hoverItem\":\"item:\\n  \\u003d\\u003d: org.bukkit.inventory.ItemStack\\n  v: 2730\\n  type: JUNGLE_LOG\\n\"}")
        Assertions.assertEquals("233333", container.getMessage(null))
        Assertions.assertEquals(hoverItem, container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
        container = roundTrip("{\"message\":\"233333\"}")
        Assertions.assertEquals("233333", container.getMessage(null))
        Assertions.assertNull(container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
    }

    @Test
    fun testModernMessage() {
        // V1
        var container = roundTrip(ShopTransactionMessageContainer.ofPlainStr("ghost_chu is an lucky guy"))
        Assertions.assertEquals("ghost_chu is an lucky guy", container.getMessage(null))
        Assertions.assertNull(container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
        // V2
        container = roundTrip(ShopTransactionMessageContainer.ofStrWithItem("ghost_chu", null, null))
        Assertions.assertEquals("ghost_chu", container.getMessage(null))
        Assertions.assertNull(container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
        container = roundTrip(ShopTransactionMessageContainer.ofStrWithItem("ghost_chu", "is", null))
        Assertions.assertEquals("ghost_chu", container.getMessage(null))
        Assertions.assertEquals("is", container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
        container = roundTrip(ShopTransactionMessageContainer.ofStrWithItem("ghost_chu", "is", "an lucky guy"))
        Assertions.assertEquals("ghost_chu", container.getMessage(null))
        Assertions.assertEquals("is", container.hoverItemStr)
        Assertions.assertEquals("an lucky guy", container.getHoverText(null))
        // V3
        val message = LocalizedMessagePair.of("nearby-shop-this-way", "ghost_chu")
        container = roundTrip(ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, "is", LocalizedMessagePair.of("nearby-shop-this-way", "ghost_chu")))
        Assertions.assertTrue(container.getMessage(null).contains("ghost_chu"))
        Assertions.assertEquals("is", container.hoverItemStr)
        Assertions.assertTrue(container.getHoverText(null).orEmpty().contains("ghost_chu"))
        container = roundTrip(ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, "is", null))
        Assertions.assertTrue(container.getMessage(null).contains("ghost_chu"))
        Assertions.assertEquals("is", container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
        container = roundTrip(ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, null, null))
        Assertions.assertTrue(container.getMessage(null).contains("ghost_chu"))
        Assertions.assertNull(container.hoverItemStr)
        Assertions.assertNull(container.getHoverText(null))
    }
}
