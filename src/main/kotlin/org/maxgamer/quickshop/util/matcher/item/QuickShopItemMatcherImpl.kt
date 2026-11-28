/*
 * This file is a part of project QuickShop, the name is QuickShopItemMatcherImpl.kt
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

package org.maxgamer.quickshop.util.matcher.item

import org.bukkit.Bukkit
import org.bukkit.block.ShulkerBox
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.BannerMeta
import org.bukkit.inventory.meta.BlockStateMeta
import org.bukkit.inventory.meta.BookMeta
import org.bukkit.inventory.meta.Damageable
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.inventory.meta.FireworkMeta
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.inventory.meta.MapMeta
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.inventory.meta.Repairable
import org.bukkit.inventory.meta.SkullMeta
import org.bukkit.inventory.meta.SuspiciousStewMeta
import org.bukkit.inventory.meta.TropicalFishBucketMeta
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.ItemMatcher
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable

class QuickShopItemMatcherImpl(private val quickShop: QuickShop) : ItemMatcher, Reloadable {
    private lateinit var itemMetaMatcher: ItemMetaMatcher
    private var workType = 0

    init {
        quickShop.reloadManager.register(this)
        init()
    }

    private fun init() {
        itemMetaMatcher = ItemMetaMatcher(requireNotNull(quickShop.config.getConfigurationSection("matcher.item")), this)
        workType = quickShop.config.getInt("matcher.work-type")
    }

    /**
     * Gets the ItemMatcher provider name
     *
     * @return Provider name
     */
    override val name: String
        get() = quickShop.name

    /**
     * Gets the ItemMatcher provider plugin instance
     *
     * @return Provider Plugin instance
     */
    override val plugin: Plugin
        get() = quickShop

    /**
     * Tests ItemStacks is matches
     * BEWARE: Different order of itemstacks you might will got different results
     *
     * @param requireStack The original ItemStack
     * @param givenStack   The ItemStack will test matches with original itemstack.
     * @return The result of tests
     */
    fun matches(requireStack: Array<out ItemStack?>?, givenStack: Array<out ItemStack?>?): Boolean {
        if (requireStack == null || givenStack == null) {
            return requireStack == null && givenStack == null
        }
        if (requireStack.size != givenStack.size) {
            return false
        }
        //For performance, we just check really equals in each index,check isn't contain or match will cost n^n time in most
        for (i in requireStack.indices) {
            val require = requireStack[i]
            val given = givenStack[i]
            if (require != null && given != null && require.amount != given.amount) {
                return false
            }
            if (!matches(require, given)) {
                return false
            }
        }
        return true
    }

    /**
     * Compares two items to each other. Returns true if they match. Rewrite it to use more faster
     * hashCode.
     *
     * @param requireStack The first item stack
     * @param givenStack   The second item stack
     * @return true if the itemstacks match. (Material, durability, enchants, name)
     */
    override fun matches(requireStack: ItemStack?, givenStack: ItemStack?): Boolean {
        if (requireStack == null && givenStack == null) {
            return true
        }
        if (requireStack == null || givenStack == null) {
            Util.debugLog("Match failed: A stack is null: requireStack[$requireStack] givenStack[$givenStack]")
            return false // One of them is null (Can't be both, see above)
        }

        val require = requireStack.clone().apply { amount = 1 }
        val given = givenStack.clone().apply { amount = 1 }
        if (ShopItemIds.matches(quickShop, require, given)) {
            return true
        }
        if (workType == 1) {
            return require.isSimilar(given)
        }
        if (workType == 2) {
            return require == given
        }
        if (require.type != given.type) {
            return false
        }
        if (require.isSimilar(given)) {
            return true
        }
        //Check if both have item meta
        if (require.hasItemMeta() != given.hasItemMeta()) {
            return false
        }
        if (require.hasItemMeta()) {
            return itemMetaMatcher.matches(require, given)
        }
        return true
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    @Suppress("DEPRECATION")
    private class ItemMetaMatcher(itemMatcherConfig: ConfigurationSection, itemMatcher: QuickShopItemMatcherImpl) {
        private val matcherList = ArrayList<Matcher>()

        init {
            fun addIfEnable(path: String, matcher: Matcher) {
                if (itemMatcherConfig.getBoolean(path)) {
                    matcherList.add(matcher)
                }
            }

            addIfEnable("damage") { meta1, meta2 ->
                if ((meta1 is Damageable) != (meta2 is Damageable)) return@addIfEnable false
                if (meta1 is Damageable && meta2 is Damageable) {
                    //Given item damaged but matching item doesn't, allow it
                    if (meta1.hasDamage() && !meta2.hasDamage()) return@addIfEnable true
                    //Given item NOT damaged but matching item damaged, denied it
                    if (!meta1.hasDamage() && meta2.hasDamage()) return@addIfEnable false
                    //last condition: Check them damages, if givenDamage >= requireDamage, allow it.
                    return@addIfEnable meta2.damage <= meta1.damage
                }
                true
            }
            addIfEnable("repaircost") { meta1, meta2 ->
                if ((meta1 is Repairable) != (meta2 is Repairable)) return@addIfEnable false
                if (meta1 is Repairable && meta2 is Repairable) {
                    val hasRepairCost1 = meta1.hasRepairCost()
                    val hasRepairCost2 = meta2.hasRepairCost()
                    //Given item have repair cost but matching item doesn't, allow it
                    if (hasRepairCost1 && !hasRepairCost2) return@addIfEnable true
                    //Given item DOESN'T have repair cost but matching item have, denied it
                    if (!hasRepairCost1 && hasRepairCost2) return@addIfEnable false
                    //last condition: both having repair cost, so allow items lesser than or equals given item Repair Cost
                    return@addIfEnable meta2.repairCost <= meta1.repairCost
                }
                true
            }
            addIfEnable("displayname") { meta1, meta2 ->
                if (meta1.hasDisplayName() != meta2.hasDisplayName()) return@addIfEnable false
                !meta1.hasDisplayName() || meta1.displayName == meta2.displayName
            }
            // We didn't touch the loresMatches because many plugin use this check item.
            addIfEnable("lores") { meta1, meta2 ->
                if (meta1.hasLore() != meta2.hasLore()) return@addIfEnable false
                !meta1.hasLore() || requireNotNull(meta1.lore) == requireNotNull(meta2.lore)
            }
            addIfEnable("enchs") { meta1, meta2 ->
                if (meta1.hasEnchants() != meta2.hasEnchants()) return@addIfEnable false
                if (meta1.hasEnchants()) return@addIfEnable meta1.enchants == meta2.enchants
                if ((meta1 is EnchantmentStorageMeta) != (meta2 is EnchantmentStorageMeta)) return@addIfEnable false
                if (meta1 is EnchantmentStorageMeta && meta2 is EnchantmentStorageMeta) {
                    return@addIfEnable meta1.storedEnchants == meta2.storedEnchants
                }
                true
            }
            addIfEnable("potions") { meta1, meta2 ->
                if ((meta1 is PotionMeta) != (meta2 is PotionMeta)) return@addIfEnable false
                if (meta1 is PotionMeta && meta2 is PotionMeta) {
                    if (meta1.hasColor() != meta2.hasColor()) return@addIfEnable false
                    if (meta1.hasColor() && meta1.color != meta2.color) return@addIfEnable false
                    if (meta1.hasCustomEffects() != meta2.hasCustomEffects()) return@addIfEnable false
                    if (meta1.hasCustomEffects() && meta1.customEffects != meta2.customEffects) return@addIfEnable false
                    // 1.20.2+ は延長・強化も PotionType に含まれる。PotionData は旧 API で、新しい版では null になり得る
                    return@addIfEnable if (BASE_POTION_TYPE_AVAILABLE) {
                        meta1.basePotionType == meta2.basePotionType
                    } else {
                        meta1.basePotionData == meta2.basePotionData
                    }
                }
                true
            }
            addIfEnable("attributes") { meta1, meta2 ->
                if (meta1.hasAttributeModifiers() != meta2.hasAttributeModifiers()) return@addIfEnable false
                if (meta1.hasAttributeModifiers()) {
                    val modifiers1 = requireNotNull(meta1.attributeModifiers)
                    val modifiers2 = requireNotNull(meta2.attributeModifiers)
                    for (attribute in modifiers1.keySet()) {
                        if (!modifiers2.containsKey(attribute) || modifiers1.get(attribute) != modifiers2.get(attribute)) {
                            return@addIfEnable false
                        }
                    }
                }
                true
            }
            addIfEnable("itemflags") { meta1, meta2 -> meta1.itemFlags.toList() == meta2.itemFlags.toList() }
            addIfEnable("books") { meta1, meta2 ->
                if ((meta1 is BookMeta) != (meta2 is BookMeta)) return@addIfEnable false
                if (meta1 is BookMeta && meta2 is BookMeta) {
                    if (meta1.hasTitle() != meta2.hasTitle()) return@addIfEnable false
                    if (meta1.hasTitle() && meta1.title != meta2.title) return@addIfEnable false
                    if (meta1.hasPages() != meta2.hasPages()) return@addIfEnable false
                    if (meta1.hasPages() && meta1.pages != meta2.pages) return@addIfEnable false
                    if (meta1.hasAuthor() != meta2.hasAuthor()) return@addIfEnable false
                    if (meta1.hasAuthor() && meta1.author != meta2.author) return@addIfEnable false
                    if (meta1.hasGeneration() != meta2.hasGeneration()) return@addIfEnable false
                    return@addIfEnable !meta1.hasGeneration() || meta1.generation == meta2.generation
                }
                true
            }
            addIfEnable("banner") { meta1, meta2 ->
                if ((meta1 is BannerMeta) != (meta2 is BannerMeta)) return@addIfEnable false
                if (meta1 is BannerMeta && meta2 is BannerMeta) {
                    if (meta1.numberOfPatterns() != meta2.numberOfPatterns()) return@addIfEnable false
                    return@addIfEnable meta1.patterns.containsAll(meta2.patterns)
                }
                true
            }
            addIfEnable("skull") { meta1, meta2 ->
                if ((meta1 is SkullMeta) != (meta2 is SkullMeta)) return@addIfEnable false
                if (meta1 is SkullMeta && meta2 is SkullMeta) {
                    //getOwningPlayer will let server query playerProfile in server thread
                    //Causing huge lag, so using String instead
                    return@addIfEnable meta1.owner == meta2.owner
                }
                true
            }
            addIfEnable("map") { meta1, meta2 ->
                if ((meta1 is MapMeta) != (meta2 is MapMeta)) return@addIfEnable false
                if (meta1 is MapMeta && meta2 is MapMeta) {
                    if (meta1.hasMapView() != meta2.hasMapView()) return@addIfEnable false
                    if (meta1.hasMapView()) {
                        val mapView1 = requireNotNull(meta1.mapView)
                        val mapView2 = requireNotNull(meta2.mapView)
                        //Manual matching since there are not equals method for mapView
                        val matched = mapView1.centerX == mapView2.centerX &&
                                mapView1.centerZ == mapView2.centerZ &&
                                mapView1.id == mapView2.id &&
                                mapView1.scale == mapView2.scale &&
                                mapView1.isUnlimitedTracking == mapView2.isUnlimitedTracking &&
                                mapView1.isVirtual == mapView2.isVirtual &&
                                mapView1.world == mapView2.world &&
                                mapView1.isTrackingPosition == mapView2.isTrackingPosition &&
                                mapView1.renderers.containsAll(mapView2.renderers)
                        if (!matched) return@addIfEnable false
                    }
                    if (meta1.hasColor() != meta2.hasColor()) return@addIfEnable false
                    if (meta1.hasColor() && meta1.color != meta2.color) return@addIfEnable false
                    if (meta1.hasLocationName() != meta2.hasLocationName()) return@addIfEnable false
                    return@addIfEnable !meta1.hasLocationName() || meta1.locationName == meta2.locationName
                }
                true
            }
            addIfEnable("firework") { meta1, meta2 ->
                if ((meta1 is FireworkMeta) != (meta2 is FireworkMeta)) return@addIfEnable false
                if (meta1 is FireworkMeta && meta2 is FireworkMeta) {
                    if (meta1.hasEffects() != meta2.hasEffects()) return@addIfEnable false
                    if (meta1.effects != meta2.effects) return@addIfEnable false
                    return@addIfEnable meta1.power == meta2.power
                }
                true
            }
            addIfEnable("leatherArmor") { meta1, meta2 ->
                if ((meta1 is LeatherArmorMeta) != (meta2 is LeatherArmorMeta)) return@addIfEnable false
                if (meta1 is LeatherArmorMeta && meta2 is LeatherArmorMeta) {
                    return@addIfEnable meta1.color == meta2.color
                }
                true
            }
            addIfEnable("fishBucket") { meta1, meta2 ->
                if ((meta1 is TropicalFishBucketMeta) != (meta2 is TropicalFishBucketMeta)) return@addIfEnable false
                if (meta1 is TropicalFishBucketMeta && meta2 is TropicalFishBucketMeta) {
                    if (meta1.hasVariant() != meta2.hasVariant()) return@addIfEnable false
                    return@addIfEnable !meta1.hasVariant() ||
                            (meta1.pattern == meta2.pattern && meta1.bodyColor == meta2.bodyColor && meta1.patternColor == meta2.patternColor)
                }
                true
            }
            addIfEnable("shulkerBox") { meta1, meta2 ->
                //https://www.spigotmc.org/threads/getting-the-inventory-of-a-shulker-box-itemstack.212369
                if ((meta1 is BlockStateMeta) != (meta2 is BlockStateMeta)) return@addIfEnable false
                if (meta1 is BlockStateMeta && meta2 is BlockStateMeta) {
                    val state1 = meta1.blockState
                    val state2 = meta2.blockState
                    if ((state1 is ShulkerBox) != (state2 is ShulkerBox)) return@addIfEnable false
                    if (state1 is ShulkerBox && state2 is ShulkerBox) {
                        return@addIfEnable itemMatcher.matches(state1.inventory.contents, state2.inventory.contents)
                    }
                }
                true
            }
            addIfEnable("custommodeldata") { meta1, meta2 ->
                if (meta1.hasCustomModelData() != meta2.hasCustomModelData()) return@addIfEnable false
                !meta1.hasCustomModelData() || meta1.customModelData == meta2.customModelData
            }
            addIfEnable("suspiciousStew") { meta1, meta2 ->
                if ((meta1 is SuspiciousStewMeta) != (meta2 is SuspiciousStewMeta)) return@addIfEnable false
                if (meta1 is SuspiciousStewMeta && meta2 is SuspiciousStewMeta) {
                    if (meta1.hasCustomEffects() != meta2.hasCustomEffects()) return@addIfEnable false
                    if (meta1.hasCustomEffects()) return@addIfEnable meta1.customEffects == meta2.customEffects
                }
                true
            }
        }

        fun matches(requireStack: ItemStack, givenStack: ItemStack): Boolean {
            //Check if both have item meta
            if (requireStack.hasItemMeta() != givenStack.hasItemMeta()) {
                return false
            }
            if (!requireStack.hasItemMeta()) {
                return true // Passed check. no meta need to check.
            }
            val meta1 = requireStack.itemMeta ?: return true
            //If givenStack don't have meta, try to generate one
            val meta2 = givenStack.itemMeta ?: Bukkit.getItemFactory().getItemMeta(givenStack.type)
            ?: return true // Passed check. givenStack still have no meta need to check.
            return matcherList.all { it.match(meta1, meta2) }
        }
    }

    private fun interface Matcher {
        /**
         * Matches between ItemMeta
         *
         * @param meta1 ItemMeta 1
         * @param meta2 ItemMeta 2
         * @return is same
         */
        fun match(meta1: ItemMeta, meta2: ItemMeta): Boolean
    }

    private companion object {
        val BASE_POTION_TYPE_AVAILABLE = Util.isMethodAvailable("org.bukkit.inventory.meta.PotionMeta", "getBasePotionType")
    }
}
