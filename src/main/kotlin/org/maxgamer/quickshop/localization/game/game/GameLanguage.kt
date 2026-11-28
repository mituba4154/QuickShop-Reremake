/*
 * This file is a part of project QuickShop, the name is GameLanguage.kt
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
import org.bukkit.plugin.Plugin
import org.bukkit.potion.PotionEffectType

interface GameLanguage {
    /**
     * Getting GameLanguage impl name
     */
    val name: String

    /**
     * Getting GameLanguage impl owned by
     */
    val plugin: Plugin

    /**
     * Getting a ItemStack in-game language string
     *
     * @param itemStack The ItemStack
     * @return In-game string
     */
    fun getItem(itemStack: ItemStack): String

    /**
     * Getting a Material in-game language string
     *
     * @param material Material type
     * @return In-game string
     */
    fun getItem(material: Material): String

    /**
     * Getting a PotionEffectType in-game language string
     *
     * @param potionEffectType The potion effect type
     * @return In-game string
     */
    fun getPotion(potionEffectType: PotionEffectType): String

    /**
     * Getting a Enchantment in-game language string
     *
     * @param enchantment The Enchantment
     * @return In-game string
     */
    fun getEnchantment(enchantment: Enchantment): String

    /**
     * Getting a type of Entity in-game language string
     *
     * @param entityType Type of Entity
     * @return In-game string
     */
    fun getEntity(entityType: EntityType): String
}
