// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.util.matcher.item

import net.kyori.adventure.nbt.BinaryTagIO
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import java.io.IOException

object ShopItemIds {
    @JvmStatic
    fun matches(plugin: QuickShop, first: ItemStack, second: ItemStack): Boolean {
        if (!plugin.config.getBoolean("matcher.match-shop-item-id")) return false
        val id = read(first)
        return id.isNotEmpty() && id == read(second)
    }

    private fun read(stack: ItemStack): String {
        if (stack.type.isAir) return ""
        return try {
            val data = BinaryTagIO.reader().read(stack.serializeAsBytes().inputStream(), BinaryTagIO.Compression.GZIP)
            val customData = data.getCompound("components").getCompound("minecraft:custom_data")
            customData.getString("shopItemId").ifEmpty { data.getCompound("tag").getString("shopItemId") }
        } catch (_: IOException) {
            ""
        } catch (_: IllegalArgumentException) {
            ""
        }
    }
}
