/*
 * This file is a part of project QuickShop, the name is DisplayItemPersistentDataType.kt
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

import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataAdapterContext
import org.bukkit.persistence.PersistentDataType
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.Util

class DisplayItemPersistentDataType : PersistentDataType<String, ShopProtectionFlag> {
    override fun getPrimitiveType(): Class<String> = String::class.java

    override fun getComplexType(): Class<ShopProtectionFlag> = ShopProtectionFlag::class.java

    override fun toPrimitive(complex: ShopProtectionFlag, context: PersistentDataAdapterContext): String = try {
        JsonUtil.getGson().toJson(complex)
    } catch (exception: Exception) {
        RuntimeException("Cannot to toPrimitive the shop protection flag.").printStackTrace()
        ""
    }

    override fun fromPrimitive(primitive: String, context: PersistentDataAdapterContext): ShopProtectionFlag = try {
        JsonUtil.getGson().fromJson(primitive, ShopProtectionFlag::class.java)
    } catch (exception: Exception) {
        RuntimeException("Cannot to fromPrimitive the shop protection flag.").printStackTrace()
        ShopProtectionFlag("", Util.serialize(ItemStack(Material.STONE)))
    }

    companion object {
        @JvmField
        val INSTANCE = DisplayItemPersistentDataType()
    }
}
