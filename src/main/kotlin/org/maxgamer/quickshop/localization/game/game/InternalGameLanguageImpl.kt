/*
 * This file is a part of project QuickShop, the name is InternalGameLanguageImpl.kt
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

package org.maxgamer.quickshop.localization.game.game

import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffectType
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.Util

open class InternalGameLanguageImpl(override val plugin: QuickShop) : GameLanguage {
    override val name: String
        get() = plugin.name

    override fun getItem(itemStack: ItemStack): String = Util.prettifyText(itemStack.type.name)

    override fun getItem(material: Material): String = Util.prettifyText(material.name)

    @Suppress("DEPRECATION")
    override fun getPotion(potionEffectType: PotionEffectType): String = Util.prettifyText(potionEffectType.name)

    override fun getEnchantment(enchantment: Enchantment): String = Util.prettifyText(enchantment.key.key)

    override fun getEntity(entityType: EntityType): String = Util.prettifyText(entityType.name)
}
