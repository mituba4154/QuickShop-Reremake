/*
 * This file is a part of project QuickShop, the name is PreviewGuiPersistentDataType.kt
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

import org.bukkit.persistence.PersistentDataAdapterContext
import org.bukkit.persistence.PersistentDataType
import java.util.UUID

class PreviewGuiPersistentDataType : PersistentDataType<String, UUID> {
    override fun getPrimitiveType(): Class<String> = String::class.java

    override fun getComplexType(): Class<UUID> = UUID::class.java

    override fun toPrimitive(complex: UUID, context: PersistentDataAdapterContext): String = complex.toString()

    override fun fromPrimitive(primitive: String, context: PersistentDataAdapterContext): UUID = try {
        UUID.fromString(primitive)
    } catch (exception: Exception) {
        UUID(0L, 0L)
    }

    companion object {
        @JvmField
        val INSTANCE = PreviewGuiPersistentDataType()
    }
}
