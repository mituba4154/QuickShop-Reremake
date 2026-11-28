/*
 * This file is a part of project QuickShop, the name is Util.kt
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

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.collect.EvictingQueue
import de.themoep.minedown.MineDown
import de.themoep.minedown.MineDownParser
import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.api.chat.TranslatableComponent
import net.md_5.bungee.chat.ComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.DyeColor
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.OfflinePlayer
import org.bukkit.Tag
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.EnderChest
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Directional
import org.bukkit.block.data.type.Chest
import org.bukkit.command.CommandSender
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.potion.PotionEffectType
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat
import org.maxgamer.quickshop.database.MySQLCore
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.lang.management.ManagementFactory
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.sql.SQLException
import java.text.DecimalFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.AbstractMap.SimpleEntry
import java.util.EnumMap
import java.util.EnumSet
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock
import java.util.logging.Level
import java.util.regex.Pattern
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sqrt

object Util {
    private val BLACKLIST: EnumSet<Material> = EnumSet.noneOf(Material::class.java)
    private val RESTRICTED_PRICES = EnumMap<Material, Map.Entry<Double, Double>>(Material::class.java)
    private val CUSTOM_STACKSIZE = EnumMap<Material, Int>(Material::class.java)
    private val SHOPABLES: EnumSet<Material> = EnumSet.noneOf(Material::class.java)
    private val VERTICAL_FACING: List<BlockFace> = listOf(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)

    @Suppress("UnstableApiUsage")
    private val DEBUG_LOGS: EvictingQueue<String> = EvictingQueue.create(500)
    private val LOCK = ReentrantReadWriteLock()
    private val MINEDOWN: ThreadLocal<MineDown> = ThreadLocal.withInitial { MineDown("") }
    private val regexPatternCache: Cache<String, Pattern> = CacheBuilder.newBuilder().expireAfterAccess(5, TimeUnit.MINUTES).build()

    /** PotionMeta#getBasePotionType は 1.20.2 以降にしか無い */
    private val hasBasePotionType: Boolean by lazy { isMethodAvailable(PotionMeta::class.java, "getBasePotionType") }

    private var bypassedCustomStackSize = -1

    @Volatile
    private var devMode: Boolean? = null

    private lateinit var quickShop: QuickShop

    private var debugLoggerDisabled = false

    private var signDyeColor: DyeColor? = null

    @JvmStatic
    fun setPlugin(plugin: QuickShop) {
        quickShop = plugin
    }

    @JvmStatic
    fun isDisableDebugLogger(): Boolean = debugLoggerDisabled

    @JvmStatic
    fun getDyeColor(): DyeColor? = signDyeColor

    /**
     * Convert strArray to String. E.g "Foo, Bar"
     *
     * @param strArray Target array
     * @return str
     */
    @JvmStatic
    fun array2String(strArray: Array<String>): String = strArray.joinToString(", ")

    /**
     * Convert boolean to string status
     *
     * @param bool Boolean
     * @return Enabled or Disabled
     */
    @JvmStatic
    fun boolean2Status(bool: Boolean): String = if (bool) "Enabled" else "Disabled"

    /**
     * Backup shops.db
     *
     * @return The result for backup
     */
    @JvmStatic
    fun backupDatabase(): Boolean {
        if (quickShop.databaseManager.database is MySQLCore) {
            return true // Backup and logs by MySQL
        }
        val dataFolder = quickShop.dataFolder
        val sqlFile = File(dataFolder, "shops.db")
        if (!sqlFile.exists()) {
            quickShop.logger.warning("Failed to backup! (File not found)")
            return false
        }
        val backupFile = File(dataFolder, "/shops_backup_" + UUID.randomUUID() + ".db")
        return try {
            Files.copy(sqlFile.toPath(), backupFile.toPath())
            true
        } catch (e: Exception) {
            quickShop.logger.log(Level.WARNING, "Failed to backup the database", e)
            false
        }
    }

    /**
     * Returns true if the given block could be used to make a shop out of.
     *
     * @param b The block to check, Possibly a chest, dispenser, etc.
     * @return True if it can be made into a shop, otherwise false.
     */
    @JvmStatic
    fun canBeShop(b: Block): Boolean {
        if (isBlacklistWorld(b.world)) {
            return false
        }
        // Specified types by configuration
        if (!isShoppables(b.type)) {
            return false
        }
        val state = b.getState(false)
        if (state is EnderChest) { // BlockState for Mod supporting
            return quickShop.openInvPlugin != null
        }
        return state is InventoryHolder
    }

    /**
     * Check a material is possible become a shop
     *
     * @param material Mat
     * @return Can or not
     */
    @JvmStatic
    fun isShoppables(material: Material): Boolean = material in SHOPABLES

    @JvmStatic
    fun isBlacklistWorld(world: World): Boolean {
        val currentWorldName = world.name.lowercase()
        for (rawWorldName in quickShop.config.getStringList("shop.blacklist-world")) {
            val worldName = rawWorldName.lowercase()
            if (!worldName.startsWith("$")) {
                if (currentWorldName == worldName) {
                    return true
                }
            } else if (worldName.length >= 2) {
                val pattern = regexPatternCache.get(worldName) { Pattern.compile(worldName.substring(1)) }
                if (pattern.matcher(currentWorldName).matches()) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Counts the number of items in the given inventory where Util.matches(inventory item, item) is
     * true.
     *
     * @param inv  The inventory to search
     * @param item The ItemStack to search for
     * @return The number of items that match in this inventory.
     */
    @Deprecated("Deprecated for different order will result different result")
    @JvmStatic
    fun countItems(inv: Inventory?, item: ItemStack): Int {
        if (inv == null) {
            return 0
        }
        val matcher = quickShop.itemMatcher
        val items = inv.storageContents.sumOf { stack ->
            if (stack == null || stack.type == Material.AIR || !matcher.matches(item, stack)) 0 else stack.amount
        }
        return items / item.amount
    }

    /**
     * Counts the number of shop items in the given inventory where Util.matches(inventory item, item) is
     * true.
     *
     * @param inv  The inventory to search
     * @param shop The Shop for matching
     * @return The number of shop items that match in this inventory.
     */
    @JvmStatic
    fun countItems(inv: Inventory?, shop: Shop): Int {
        if (inv == null) {
            return 0
        }
        val items = inv.storageContents.sumOf { stack ->
            if (stack == null || stack.type == Material.AIR || !shop.matches(stack)) 0 else stack.amount
        }
        return items / shop.item.amount
    }

    /**
     * Returns the number of shop items that can be given to the inventory safely.
     *
     * @param inv  The inventory to count
     * @param shop The shop containing item prototype. Material, durabiltiy and enchants must match for 'stackability'
     * to occur.
     * @return The number of shop items that can be given to the inventory safely.
     */
    @JvmStatic
    fun countSpace(inv: Inventory?, shop: Shop): Int {
        if (inv == null) {
            return 0
        }
        val item = shop.item
        return countSpace(inv, item) { shop.matches(it) }
    }

    /**
     * Returns the number of items that can be given to the inventory safely.
     *
     * @param inv  The inventory to count
     * @param item The item prototype. Material, durabiltiy and enchants must match for 'stackability'
     * to occur.
     * @return The number of items that can be given to the inventory safely.
     */
    @Deprecated("Deprecated for different order will result different result")
    @JvmStatic
    fun countSpace(inv: Inventory?, item: ItemStack): Int {
        if (inv == null) {
            return 0
        }
        val matcher = quickShop.itemMatcher
        return countSpace(inv, item) { matcher.matches(item, it) }
    }

    private inline fun countSpace(inv: Inventory, item: ItemStack, matches: (ItemStack) -> Boolean): Int {
        val maxStackSize = getItemMaxStackSize(item.type)
        val space = inv.storageContents.sumOf { stack ->
            when {
                stack == null || stack.type == Material.AIR -> maxStackSize
                matches(stack) -> if (stack.amount >= maxStackSize) 0 else maxStackSize - stack.amount
                else -> 0
            }
        }
        return space / item.amount
    }

    /**
     * Returns a material max stacksize
     *
     * @param material Material
     * @return Game StackSize or Custom
     */
    @JvmStatic
    fun getItemMaxStackSize(material: Material): Int =
        CUSTOM_STACKSIZE[material] ?: if (bypassedCustomStackSize == -1) material.maxStackSize else bypassedCustomStackSize

    /**
     * Covert YAML string to ItemStack.
     *
     * @param config serialized ItemStack
     * @return ItemStack iStack
     * @throws InvalidConfigurationException when failed deserialize config
     */
    @JvmStatic
    @Throws(InvalidConfigurationException::class)
    fun deserialize(config: String): ItemStack? {
        try {
            // 外部由来の YAML なので SafeConstructor で読み、任意クラスの生成を許さない
            val yaml = Yaml(SafeConstructor(LoaderOptions()))
            val root = yaml.load<Any?>(config) as? Map<*, *>
            val item = root?.get("item") as? Map<*, *> ?: throw InvalidConfigurationException("Missing item mapping")
            val itemDataVersion = item["v"]?.toString()?.toInt() ?: 0
            @Suppress("DEPRECATION")
            val currentDataVersion = Bukkit.getUnsafe().dataVersion
            var source = config
            if (itemDataVersion > currentDataVersion) {
                if (!quickShop.config.getBoolean("shop.force-load-downgrade-items.enable")) {
                    throw InvalidConfigurationException("Item was saved by a newer Minecraft version")
                }
                val mode = quickShop.config.getInt("shop.force-load-downgrade-items.method")
                val downgradedItem = LinkedHashMap<Any?, Any?>(item)
                downgradedItem["v"] = if (mode == 0) currentDataVersion - 1 else currentDataVersion
                val downgradedRoot = LinkedHashMap<Any?, Any?>(root)
                downgradedRoot["item"] = downgradedItem
                source = yaml.dump(downgradedRoot)
            }
            val yamlConfiguration = YamlConfiguration()
            yamlConfiguration.loadFromString(source)
            return yamlConfiguration.getItemStack("item")
        } catch (e: InvalidConfigurationException) {
            throw e
        } catch (e: Exception) {
            throw InvalidConfigurationException("Exception in deserialize item", e)
        }
    }

    @JvmStatic
    fun getDebugLogs(): List<String> = LOCK.read { ArrayList(DEBUG_LOGS) }

    /**
     * Print debug log when plugin running on dev mode.
     *
     * @param logs logs
     */
    @JvmStatic
    fun debugLog(vararg logs: String) {
        if (debugLoggerDisabled) {
            return
        }
        if (!isDevMode()) {
            LOCK.write {
                for (log in logs) {
                    DEBUG_LOGS.add("[DEBUG] $log")
                }
            }
            return
        }
        // [0]=getStackTrace, [1]=debugLog, [2]=呼び出し元
        val caller = Thread.currentThread().stackTrace[2]
        val prefix = "[DEBUG] [" + caller.className + "] [" + caller.methodName + "] (" + caller.lineNumber + ") "
        LOCK.write {
            for (log in logs) {
                DEBUG_LOGS.add(prefix + log)
            }
        }
        val logger = QuickShop.getInstance().logger
        for (log in logs) {
            logger.info(prefix + log)
        }
    }

    /**
     * return the right side for given blockFace
     *
     * @param blockFace given blockFace
     * @return the right side for given blockFace, UP and DOWN will return itself
     */
    @JvmStatic
    fun getRightSide(blockFace: BlockFace): BlockFace = when (blockFace) {
        BlockFace.EAST -> BlockFace.SOUTH
        BlockFace.NORTH -> BlockFace.EAST
        BlockFace.SOUTH -> BlockFace.WEST
        BlockFace.WEST -> BlockFace.NORTH
        else -> blockFace
    }

    /**
     * Get vertical BlockFace list
     *
     * @return vertical BlockFace list (unmodifiable)
     */
    @JvmStatic
    fun getVerticalFacing(): List<BlockFace> = VERTICAL_FACING

    /**
     * Fetches the block which the given sign is attached to
     *
     * @param b The block which is attached
     * @return The block the sign is attached to
     */
    @JvmStatic
    fun getAttached(b: Block): Block? {
        val blockData = b.blockData as? Directional ?: return null
        return b.getRelative(blockData.facing.oppositeFace)
    }

    /**
     * Return the Class name.
     *
     * @param c The class to get name
     * @return The class prefix
     */
    @JvmStatic
    fun getClassPrefix(c: Class<*>): String {
        val callClassName = Thread.currentThread().stackTrace[2].className
        return "[" + callClassName + "-" + c.simpleName + "] "
    }

    @JvmStatic
    fun useEnchantmentForEnchantedBook(): Boolean = quickShop.config.getBoolean("shop.use-enchantment-for-enchanted-book")

    @JvmStatic
    fun getTranslateComponentForItem(stack: ItemStack): Array<BaseComponent> =
        arrayOf(TranslatableComponent(stack.translationKey))

    @JvmStatic
    fun getTranslateComponentForMaterial(material: Material): Array<BaseComponent> =
        arrayOf(TranslatableComponent(material.translationKey))

    @JvmStatic
    fun getItemCustomName(itemStack: ItemStack): String? {
        if (useEnchantmentForEnchantedBook() && itemStack.type == Material.ENCHANTED_BOOK) {
            val meta = itemStack.itemMeta
            if (meta is EnchantmentStorageMeta && meta.hasStoredEnchants()) {
                return getFirstEnchantmentName(meta)
            }
        }
        if (quickShop.config.getBoolean("shop.use-effect-for-potion-item") && itemStack.type.name.endsWith("POTION")) {
            val potionMeta = itemStack.itemMeta
            if (potionMeta is PotionMeta) {
                val potionEffectType = getBaseEffectType(potionMeta)
                if (potionEffectType != null) {
                    //Because the bukkit API limit, we can't get the actual effect level
                    return MsgUtil.getPotioni18n(potionEffectType)
                } else if (potionMeta.hasCustomEffects()) {
                    val potionEffect = potionMeta.customEffects.firstOrNull()
                    if (potionEffect != null) {
                        // https://hub.spigotmc.org/jira/browse/SPIGOT-1697
                        // Internal api notes: amplifier starts from zero, so plus one to get the correct result
                        val level = potionEffect.amplifier + 1
                        return MsgUtil.getPotioni18n(potionEffect.type) + " " + (if (level <= 10) RomanNumber.toRoman(level) else level.toString())
                    }
                }
            }
        }
        if (itemStack.hasItemMeta() && !quickShop.config.getBoolean("shop.force-use-item-original-name")) {
            val meta = itemStack.itemMeta
            @Suppress("DEPRECATION")
            if (meta != null && meta.hasDisplayName()) {
                val displayName = meta.displayName
                if (displayName.isEmpty()) {
                    return null
                }
                //Some item name using escape character, causing rgb color could not decode correctly
                //So fix it there
                return displayName.replace("&&x", "&x").replace("§§x", "§x")
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun getBaseEffectType(meta: PotionMeta): PotionEffectType? = try {
        if (hasBasePotionType) meta.basePotionType?.effectType else meta.basePotionData?.type?.effectType
    } catch (_: RuntimeException) {
        null
    }

    @JvmStatic
    fun getItemStackName(itemStack: ItemStack): String =
        getItemCustomName(itemStack) ?: MsgUtil.getItemi18n(itemStack.type.name)

    /**
     * Check all enchantments on a book and return true if they contain the
     * nameToMatch
     *
     * @param itemStack   The enchanted book itemstack
     * @param nameToMatch The name of the enchant to check the book for
     * @return The names of enchants contained on the enchanted book
     */
    @JvmStatic
    fun isBookEnchantmentsMatched(itemStack: ItemStack, nameToMatch: String): Boolean {
        if (itemStack.type != Material.ENCHANTED_BOOK) {
            return false
        }
        val meta = itemStack.itemMeta as? EnchantmentStorageMeta ?: return false
        if (!meta.hasStoredEnchants()) {
            return false
        }
        val name = nameToMatch.uppercase(Locale.ROOT)
        return meta.storedEnchants.keys.any { enchantment ->
            enchantment.key.key.uppercase(Locale.ROOT).contains(name)
                || MsgUtil.getEnchi18n(enchantment).uppercase(Locale.ROOT).contains(name)
        }
    }

    @JvmStatic
    fun getFirstEnchantmentName(meta: EnchantmentStorageMeta): String {
        require(meta.hasStoredEnchants()) { "Item does not have an enchantment!" }
        val (enchantment, level) = meta.storedEnchants.entries.first()
        val name = MsgUtil.getEnchi18n(enchantment)
        return if (level == 1 && enchantment.maxLevel == 1) name else name + " " + RomanNumber.toRoman(level)
    }

    /**
     * Get ItemStack's local name, return null if failed to get.
     *
     * @param itemStack Target ItemStack
     * @return LocalName or NULL
     */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun getLocalizedName(itemStack: ItemStack): String? {
        val itemMeta = itemStack.itemMeta ?: return null
        return if (itemMeta.hasLocalizedName()) itemMeta.localizedName else null
    }

    /**
     * Return an entry with min and max prices, but null if there isn't a price restriction
     *
     * @param material mat
     * @return min, max
     */
    @JvmStatic
    fun getPriceRestriction(material: Material): Map.Entry<Double, Double>? = RESTRICTED_PRICES[material]

    @JvmStatic
    fun isDoubleChest(blockData: BlockData?): Boolean =
        blockData is Chest && blockData.type != Chest.Type.SINGLE

    /**
     * Get how many shop in the target world.
     *
     * @param worldName Target world.
     * @return The shops.
     */
    @JvmStatic
    fun getShopsInWorld(worldName: String): Int {
        var count = 0
        val iterator = quickShop.shopManager.shopIterator
        while (iterator.hasNext()) {
            if (iterator.next().location.world?.name == worldName) {
                count++
            }
        }
        return count
    }

    /**
     * Gets the percentage (Without trailing %) damage on a tool.
     *
     * @param item The ItemStack of tools to check
     * @return The percentage 'health' the tool has. (Opposite of total damage)
     */
    @JvmStatic
    fun getToolPercentage(item: ItemStack): String {
        val meta = item.itemMeta
        if (meta !is Damageable) {
            debugLog(item.type.name + " not Damageable.")
            return "Error: NaN"
        }
        val damage = meta.damage.toDouble()
        val max = item.type.maxDurability.toDouble()
        return DecimalFormat("0").format((1 - damage / max) * 100.0)
    }

    /**
     * Initialize the Util tools.
     */
    @JvmStatic
    fun initialize() {
        val plugin = QuickShop.getInstance()
        quickShop = plugin
        try {
            plugin.reloadManager.register(Util::class.java.getDeclaredMethod("initialize"))
        } catch (e: NoSuchMethodException) {
            plugin.logger.log(Level.WARNING, "Failed to register the Util reload hook", e)
        }
        BLACKLIST.clear()
        SHOPABLES.clear()
        RESTRICTED_PRICES.clear()
        CUSTOM_STACKSIZE.clear()
        val config = plugin.config
        devMode = config.getBoolean("dev-mode")

        for (s in config.getStringList("shop-blocks")) {
            val mat = Material.matchMaterial(s.uppercase(Locale.ROOT)) ?: Material.matchMaterial(s)
            if (mat == null) {
                plugin.logger.warning("Invalid shop-block: $s")
                continue
            }
            if (!config.getBoolean("shop.enchance-shop-protect") && mat.name.contains("SHULKER")) {
                config.set("shop.enchance-shop-protect", true)
                plugin.logger.log(Level.SEVERE, "enchance-shop-protect settings was forced enabled to prevent the piston bug, see: https://github.com/PotatoCraft-Studio/QuickShop-Reremake/issues/248")
            }
            SHOPABLES.add(mat)
        }
        for (s in config.getStringList("blacklist")) {
            val mat = Material.getMaterial(s.uppercase(Locale.ROOT)) ?: Material.matchMaterial(s)
            if (mat == null) {
                plugin.logger.warning("$s is not a valid material.  Check your spelling or ID")
                continue
            }
            BLACKLIST.add(mat)
        }
        for (s in config.getStringList("shop.price-restriction")) {
            val sp = s.split(";")
            if (sp.size != 3) {
                continue
            }
            val mat = Material.matchMaterial(sp[0])
            if (mat == null) {
                plugin.logger.warning("Material " + sp[0] + " in config.yml can't match with a valid Materials, check your config.yml!")
                continue
            }
            val min = sp[1].toDoubleOrNull()
            val max = sp[2].toDoubleOrNull()
            if (min == null || max == null) {
                plugin.logger.warning("Invalid price restricted material: $s")
                continue
            }
            RESTRICTED_PRICES[mat] = SimpleEntry(min, max)
        }
        for (material in config.getStringList("custom-item-stacksize")) {
            val data = material.split(":")
            if (data.size != 2) {
                continue
            }
            val size = data[1].toIntOrNull()
            if (size == null) {
                plugin.logger.warning("$material has an invalid stack size in custom-item-stacksize section.")
                continue
            }
            if ("*".equals(data[0], ignoreCase = true)) {
                bypassedCustomStackSize = size
            }
            val mat = Material.matchMaterial(data[0])
            if (mat == null || mat == Material.AIR) {
                plugin.logger.warning("$material not a valid material type in custom-item-stacksize section.")
                continue
            }
            CUSTOM_STACKSIZE[mat] = size
        }
        debugLoggerDisabled = config.getBoolean("debug.disable-debuglogger", false)
        signDyeColor = config.getString("shop.sign-dye-color")?.let { name ->
            DyeColor.entries.firstOrNull { it.name == name }
        }
        InteractUtil.init(config.getConfigurationSection("shop.interact"))
    }

    /**
     * Read the InputStream to the byte array.
     *
     * @param filePath Target file
     * @return Byte array
     */
    @JvmStatic
    fun inputStream2ByteArray(filePath: String): ByteArray? = try {
        FileInputStream(filePath).use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    /**
     * Read the InputStream to the byte array.
     *
     * @param inputStream Target stream
     * @return Byte array
     */
    @JvmStatic
    fun inputStream2ByteArray(inputStream: InputStream): ByteArray? = try {
        // 例外時もストリームを閉じる
        inputStream.use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    /**
     * Call this to check items in inventory and remove it.
     *
     * @param inv inv
     */
    @JvmStatic
    fun inventoryCheck(inv: Inventory?) {
        if (inv == null) {
            return
        }
        if (inv.holder == null) {
            debugLog("Skipped plugin gui inventory check.")
            return
        }
        try {
            for (i in 0 until inv.size) {
                val itemStack = inv.getItem(i) ?: continue
                if (!AbstractDisplayItem.checkIsGuardItemStack(itemStack)) {
                    continue
                }
                // Found Item and remove it.
                val location = inv.location ?: return // Virtual GUI
                inv.setItem(i, ItemStack(Material.AIR))
                debugLog("Found shop display item in an inventory, Removing...")
                MsgUtil.sendGlobalAlert("[InventoryCheck] Found displayItem in inventory at " + location + ", Item is " + itemStack.type.name)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * @param stack The ItemStack to check if it is blacklisted
     * @return true if the ItemStack is black listed. False if not.
     */
    @JvmStatic
    fun isBlacklisted(stack: ItemStack): Boolean {
        if (stack.type in BLACKLIST) {
            return true
        }
        if (!stack.hasItemMeta()) {
            return false
        }
        val meta = stack.itemMeta ?: return false
        @Suppress("DEPRECATION")
        if (!meta.hasLore()) {
            return false
        }
        @Suppress("DEPRECATION")
        val lores = meta.lore ?: return false
        val blacklistLores = quickShop.config.getStringList("shop.blacklist-lores")
        return lores.any { lore -> blacklistLores.any { lore.contains(it) } }
    }

    /**
     * Get this class available or not
     *
     * @param qualifiedName class qualifiedName
     * @return boolean Available
     */
    @JvmStatic
    fun isClassAvailable(qualifiedName: String): Boolean = try {
        Class.forName(qualifiedName)
        true
    } catch (_: ClassNotFoundException) {
        false
    }

    /**
     * Get this method available or not
     *
     * @param className class qualifiedName
     * @param method    the name of method
     * @param args      the arg of method
     * @return boolean Available
     */
    @JvmStatic
    fun isMethodAvailable(className: String, method: String, vararg args: Class<*>?): Boolean = try {
        isMethodAvailable(Class.forName(className), method, *args)
    } catch (_: Exception) {
        false
    }

    /**
     * Check if there are class conflicting
     *
     * @param obj the class obj
     */
    @JvmStatic
    fun verifyClassLoader(obj: Any): Boolean {
        val name = obj.javaClass.name
        return try {
            val inThereClassLoader = obj.javaClass.classLoader.loadClass(name).classLoader
            val fromHereLoader = quickShop.javaClass.classLoader.loadClass(name).classLoader
            if (inThereClassLoader != fromHereLoader) {
                quickShop.logger.log(Level.SEVERE, "Found class conflict for $name! Load from different classloader: \nClassLoader1:$inThereClassLoader \nClassLoader2:$fromHereLoader\nThis will cause ClassCastError, to avoid this error, the loading of this 3rd plugin support will be skipped!")
                quickShop.logger.log(Level.SEVERE, "It usually caused by plugin developer not relocating or shading the plugin jar depended WRONGLY, To fix it, please contact the plugin author of this loader: \n$fromHereLoader")
                false
            } else {
                true
            }
        } catch (_: ClassNotFoundException) {
            //It means no more conflicts here
            true
        }
    }

    /**
     * Let classloader load this class and check name (For solving class conflict issue)
     *
     * @param obj  the class obj
     * @param name the full name for check
     * @return if this name matched
     */
    @JvmStatic
    fun loadClassAndCheckName(obj: Any, name: String?): Boolean = obj.javaClass.name == name

    /**
     * Get this method available or not
     *
     * @param clazz  the class
     * @param method the name of method
     * @param args   the arg of method
     * @return boolean Available
     */
    @JvmStatic
    fun isMethodAvailable(clazz: Class<*>, method: String, vararg args: Class<*>?): Boolean = try {
        try {
            clazz.getDeclaredMethod(method, *args)
        } catch (_: NoSuchMethodException) {
            clazz.getMethod(method, *args)
        }
        true
    } catch (_: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    @JvmStatic
    fun isDisplayAllowBlock(mat: Material): Boolean = mat.isTransparent || isWallSign(mat)

    /**
     * Check a material is or not a WALL_SIGN
     *
     * @param material mat
     * @return is or not a wall_sign
     */
    @JvmStatic
    fun isWallSign(material: Material?): Boolean = material != null && Tag.WALL_SIGNS.isTagged(material)

    /**
     * Returns true if the given location is loaded or not.
     *
     * @param loc The location
     * @return true if the given location is loaded or not.
     */
    @JvmStatic
    fun isLoaded(loc: Location): Boolean {
        if (!loc.isWorldLoaded) {
            return false
        }
        // Calculate the chunks coordinates. These are 1,2,3 for each chunk, NOT
        // location rounded to the nearest 16.
        val x = floor(loc.blockX / 16.0).toInt()
        val z = floor(loc.blockZ / 16.0).toInt()
        return loc.world.isChunkLoaded(x, z)
    }

    /**
     * Checks whether someone else's shop is within reach of a hopper being placed by a player.
     *
     * @param b The block being placed.
     * @param p The player performing the action.
     * @return true if a nearby shop was found, false otherwise.
     */
    @JvmStatic
    fun isOtherShopWithinHopperReach(b: Block, p: Player): Boolean {
        val attached = getAttached(b) ?: return false
        val shopManager = quickShop.shopManager
        val shop = shopManager.getShopIncludeAttached(attached.location)
            ?: shopManager.getShopIncludeAttached(attached.location.clone().add(0.0, 1.0, 0.0))
        return shop != null && !shop.moderator.isModerator(p.uniqueId)
    }

    /**
     * Returns the chest attached to the given chest. The given block must be a chest.
     *
     * @param block The chest block
     * @return the block which is also a chest and connected to b.
     */
    @JvmStatic
    fun getSecondHalf(block: Block): Block? {
        val chest = block.blockData as? Chest ?: return null
        if (!isDoubleChest(chest)) {
            return null
        }
        val towardsLeft = getRightSide(chest.facing)
        val actualBlockFace = if (chest.type == Chest.Type.LEFT) towardsLeft else towardsLeft.oppositeFace
        return block.getRelative(actualBlockFace)
    }

    /**
     * @param mat The material to check
     * @return Returns true if the item is a tool (Has durability) or false if it doesn't.
     */
    @JvmStatic
    fun isTool(mat: Material): Boolean = mat.maxDurability.toInt() != 0

    /**
     * Check a string is or not a UUID string
     *
     * @param string Target string
     * @return is UUID
     */
    @JvmStatic
    fun isUUID(string: String): Boolean {
        if (string.length != 36 && string.length != 32) {
            return false
        }
        return string.split("-").size == 5
    }

    /**
     * Convert strList to String. E.g "Foo, Bar"
     *
     * @param strList Target list
     * @return str
     */
    @JvmStatic
    fun list2String(strList: List<String>): String = strList.joinToString(", ")

    /**
     * Returns loc with modified pitch/yaw angles so it faces lookat
     *
     * @param loc    The location a players head is
     * @param lookat The location they should be looking
     * @return The location the player should be facing to have their crosshairs on the location
     * lookAt Kudos to bergerkiller for most of this function
     */
    @JvmStatic
    fun lookAt(loc: Location, lookat: Location): Location {
        // Clone the loc to prevent applied changes to the input loc
        val result = loc.clone()
        // Values of change in distance (make it relative)
        val dx = lookat.x - result.x
        val dy = lookat.y - result.y
        val dz = lookat.z - result.z
        // Set yaw
        if (dx != 0.0) {
            // Set yaw start value based on dx
            result.yaw = if (dx < 0) (1.5 * Math.PI).toFloat() else (0.5 * Math.PI).toFloat()
            result.yaw = result.yaw - atan(dz / dx).toFloat()
        } else if (dz < 0) {
            result.yaw = Math.PI.toFloat()
        }
        // Get the distance from dx/dz
        val dxz = sqrt(dx * dx + dz * dz)
        val pitch = (-atan(dy / dxz)).toFloat()
        // Set values, convert to degrees
        // Minecraft yaw (vertical) angles are inverted (negative)
        result.yaw = -result.yaw * 180f / Math.PI.toFloat() + 360
        // But pitch angles are normal
        result.pitch = pitch * 180f / Math.PI.toFloat()
        return result
    }

    /**
     * Parse colors for the YamlConfiguration.
     *
     * @param config yaml config
     */
    @Deprecated("Use parseColours(ConfigurationSection)")
    @JvmStatic
    fun parseColours(config: YamlConfiguration) {
        parseColours(config as ConfigurationSection)
    }

    /**
     * Parse colors for the YamlConfiguration.
     *
     * @param config yaml config
     */
    @JvmStatic
    fun parseColours(config: ConfigurationSection) {
        for (key in config.getKeys(true)) {
            val filtered = config.getString(key) ?: continue
            if (filtered.startsWith("MemorySection")) {
                continue
            }
            config.set(key, parseColours(filtered))
        }
    }

    /**
     * Parse colors for the Text.
     *
     * @param text the text
     * @return parsed text
     */
    @JvmStatic
    fun parseColours(text: String?): String {
        if (text.isNullOrEmpty()) {
            return ""
        }
        val parser = MINEDOWN.get().parser()
        parser.reset()
        //A hack for saving reset character
        val source = text.replace("&r", "&l&r").replace("§r", "§l§r")
        return BungeeQuickChat.toLegacyText(
            parser.enable(MineDownParser.Option.LEGACY_COLORS)
                .enable(MineDownParser.Option.APPEND_COLORS_TO_EMPTY_STRING)
                .backwardsCompatibility(true)
                .parse(source)
                .create()
        )
    }

    /**
     * Parse colors for the List.
     *
     * @param list the list
     * @return parsed list
     */
    @JvmStatic
    fun parseColours(list: List<String?>): List<String> = list.mapTo(ArrayList()) { parseColours(it) }

    /**
     * Converts a name like IRON_INGOT into Iron Ingot to improve readability
     *
     * @param ugly The string such as IRON_INGOT
     * @return A nicer version, such as Iron Ingot
     */
    @JvmStatic
    fun prettifyText(ugly: String): String {
        val nameParts = ugly.split("_")
        if (nameParts.size == 1) {
            return firstUppercase(ugly)
        }
        return nameParts.joinToString(" ") { part ->
            if (part.isEmpty()) "" else part[0].uppercaseChar() + part.substring(1).lowercase()
        }
    }

    /**
     * First uppercase for every words the first char for a text.
     *
     * @param string text
     * @return Processed text.
     */
    @JvmStatic
    fun firstUppercase(string: String): String =
        if (string.length > 1) string[0].uppercaseChar() + string.substring(1).lowercase() else string.uppercase()

    /**
     * Read the file to the String
     *
     * @param fileName Target file.
     * @return Target file's content.
     */
    @JvmStatic
    fun readToString(fileName: String): String = readToString(File(fileName))

    /**
     * Read the file to the String
     *
     * @param file Target file.
     * @return Target file's content, or an empty string when it could not be read.
     */
    @JvmStatic
    fun readToString(file: File): String = try {
        String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
    } catch (e: IOException) {
        quickShop.logger.log(Level.WARNING, "Failed to read file: $file", e)
        ""
    } catch (e: OutOfMemoryError) {
        quickShop.logger.log(Level.WARNING, "Failed to read file: $file", e)
        ""
    }

    /**
     * Covert ItemStack to YAML string.
     *
     * @param iStack target ItemStack
     * @return String serialized itemStack
     */
    @JvmStatic
    fun serialize(iStack: ItemStack): String {
        val cfg = YamlConfiguration()
        cfg.set("item", iStack)
        return cfg.saveToString()
    }

    /**
     * Return the Class name.
     *
     * @return The class prefix
     */
    @JvmStatic
    fun getClassPrefix(): String {
        val caller = Thread.currentThread().stackTrace[2]
        val className = try {
            Class.forName(caller.className).simpleName
        } catch (_: ClassNotFoundException) {
            caller.className
        }
        return "[" + className + "-" + caller.methodName + "] "
    }

    /**
     * Get the sign material using by plugin. With compatibly process.
     *
     * @return The material now using.
     */
    @JvmStatic
    fun getSignMaterial(): Material =
        Material.matchMaterial(quickShop.config.getString("shop.sign-material", "OAK_WALL_SIGN") ?: "OAK_WALL_SIGN")
            ?: Material.OAK_WALL_SIGN

    /**
     * Convert component to json
     *
     * @param components Chat Component
     * @return Json
     */
    @JvmStatic
    fun componentsToJson(components: Array<BaseComponent>): String = ComponentSerializer.toString(*components)

    @JvmStatic
    fun makeExportBackup(backupName: String?) {
        quickShop.server.asyncScheduler.runNow(quickShop) {
            val fileName = if (backupName.isNullOrBlank()) "export.txt" else backupName
            try {
                writeExportBackup(fileName)
                quickShop.logger.info("Shop backup saved to $fileName")
            } catch (exception: Exception) {
                quickShop.logger.log(Level.WARNING, "Shop backup failed", exception)
            }
        }
    }

    @JvmStatic
    @Throws(IOException::class, SQLException::class)
    fun writeExportBackup(fileName: String) {
        // データフォルダ直下の単純なファイル名だけを受け付ける（パス区切り・.. による外部書き込みを防ぐ）
        val dataFolder = quickShop.dataFolder.toPath().toAbsolutePath().normalize()
        val name = try {
            Path.of(fileName).fileName
        } catch (e: RuntimeException) {
            throw IOException("Invalid backup file name: $fileName", e)
        }
        if (fileName.isBlank() || name == null || name.toString() != fileName || fileName == "." || fileName == "..") {
            throw IOException("Invalid backup file name: $fileName")
        }
        val file = dataFolder.resolve(name).normalize()
        if (dataFolder != file.parent) {
            throw IOException("Invalid backup file name: $fileName")
        }
        val shops = quickShop.shopLoader.readOriginShopsInDatabase()
        if (Files.exists(file)) {
            Files.move(file, file.resolveSibling(file.fileName.toString() + "." + UUID.randomUUID()))
        }
        Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
            for (shop in shops) {
                output.write(shop.toString())
                output.newLine()
            }
        }
    }

    /**
     * Check QuickShop is running on dev edition or not.
     *
     * @return DevEdition status
     */
    @JvmStatic
    fun isDevEdition(): Boolean = !"release".equals(QuickShop.getInstance().buildInfo.gitBranch, ignoreCase = true)

    /**
     * Getting startup flags
     *
     * @return Java startup flags without some JVM args
     */
    @JvmStatic
    fun getStartupFlags(): List<String> = ManagementFactory.getRuntimeMXBean().inputArguments

    /**
     * Get the plugin is under dev-mode(debug mode)
     *
     * @return under dev-mode
     */
    @JvmStatic
    fun isDevMode(): Boolean {
        devMode?.let { return it }
        if (!::quickShop.isInitialized) {
            return false
        }
        return quickShop.config.getBoolean("dev-mode").also { devMode = it }
    }

    /**
     * Get a material is a dye
     *
     * @param material The material
     * @return yes or not
     */
    @JvmStatic
    fun isDyes(material: Material): Boolean = material.name.uppercase(Locale.ROOT).endsWith("_DYE")

    /**
     * Call a event and check it is cancelled.
     *
     * @param event The event implement the Cancellable interface.
     * @return The event is cancelled.
     */
    @JvmStatic
    fun fireCancellableEvent(event: Cancellable): Boolean {
        require(event is Event) { "Cancellable must is event implement" }
        Bukkit.getPluginManager().callEvent(event)
        return event.isCancelled
    }

    /**
     * Get QuickShop caching folder
     *
     * @return The caching folder
     */
    @JvmStatic
    fun getCacheFolder(): File {
        val qs: QuickShop? = QuickShop.getInstance()
        val cache = if (qs != null) File(qs.dataFolder, "cache") else File("cache")
        if (!cache.exists()) {
            cache.mkdirs()
        }
        return cache
    }

    /**
     * Return the player names based on the configuration
     *
     * @return the player names
     */
    @JvmStatic
    fun getPlayerList(): MutableList<String> {
        val tabList = quickShop.server.onlinePlayers.mapTo(ArrayList()) { it.name }
        if (quickShop.config.getBoolean("include-offlineplayer-list")) {
            val names = PlayerFinder.getCachedOfflinePlayerNames()
            if (names.isNotEmpty()) {
                tabList.addAll(names)
            } else {
                quickShop.server.offlinePlayers.mapNotNullTo(tabList) { it.name }
            }
        }
        return tabList
    }

    /**
     * Merge args array to a String object with space
     *
     * @param args Args
     * @return String object
     */
    @JvmStatic
    fun mergeArgs(args: Array<String>): String = args.joinToString(" ")

    /**
     * Folia（リージョン化されたサーバー）上で動いているか。
     * Folia だけが持つ `io.papermc.paper.threadedregions.RegionizedServer` の有無で判定する（Folia 公式の判定方法）。
     */
    private val FOLIA: Boolean by lazy {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer")
            true
        } catch (_: ClassNotFoundException) {
            false
        }
    }

    /**
     * Folia 上で動いているかを返す。Folia 判定はすべてここを使う。
     */
    @JvmStatic
    fun isFolia(): Boolean = FOLIA

    /**
     * Ensure this method is calling from specific thread.
     * Folia では「ティックスレッド（リージョン・グローバル）上か」を判定する。
     *
     * @param async on async thread or main server thread.
     */
    @JvmStatic
    fun ensureThread(async: Boolean) {
        val isTickThread = Bukkit.isPrimaryThread()
        if (async && isTickThread) {
            throw IllegalStateException("#[Illegal Access] This method require runs on async thread.")
        }
        if (!async && !isTickThread) {
            throw IllegalStateException("#[Illegal Access] This method require runs on server main thread.")
        }
    }

    @JvmStatic
    fun canManageShop(player: Player, shop: Shop, permission: String): Boolean =
        shop.moderator.isModerator(player.uniqueId) || QuickShop.getPermissionManager().hasPermission(player, permission)

    /**
     * ティックスレッド上ならその場で、そうでなければグローバルリージョン（Paper ではメインスレッド）で実行する。
     * ワールド上の特定の位置に結びつく処理には [mainThreadRun] (Location, Runnable) を使うこと。
     */
    @JvmStatic
    fun mainThreadRun(runnable: Runnable) {
        if (Bukkit.isPrimaryThread()) {
            runnable.run()
        } else {
            val plugin = QuickShop.getInstance()
            // 無効化後は予約できず、予約済みでも実行しない
            if (!plugin.isEnabled) return
            Bukkit.getGlobalRegionScheduler().execute(plugin) { if (plugin.isEnabled) runnable.run() }
        }
    }

    /**
     * [location] を所有するスレッド上ならその場で、そうでなければそのリージョン（Paper ではメインスレッド）で実行する。
     */
    @JvmStatic
    fun mainThreadRun(location: Location, runnable: Runnable) {
        if (Bukkit.isOwnedByCurrentRegion(location)) {
            runnable.run()
        } else {
            val plugin = QuickShop.getInstance()
            // 無効化後は予約できず、予約済みでも実行しない
            if (!plugin.isEnabled) return
            Bukkit.getRegionScheduler().execute(plugin, location) { if (plugin.isEnabled) runnable.run() }
        }
    }

    // http://www.java2s.com/Tutorials/Java/Data_Type_How_to/Date_Convert/Convert_long_type_timestamp_to_LocalDate_and_LocalDateTime.htm
    @JvmStatic
    fun getDateTimeFromTimestamp(timestamp: Long): LocalDateTime? =
        if (timestamp == 0L) null else LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneId.systemDefault())

    @JvmStatic
    fun getDateFromTimestamp(timestamp: Long): LocalDate? = getDateTimeFromTimestamp(timestamp)?.toLocalDate()

    @JvmStatic
    fun getNilUniqueId(): UUID = UUID(0, 0)

    @JvmStatic
    fun getSenderUniqueId(sender: CommandSender?): UUID =
        if (sender is OfflinePlayer) sender.uniqueId else getNilUniqueId()

    // https://stackoverflow.com/questions/45321050/java-string-matching-with-wildcards
    @JvmStatic
    fun createRegexFromGlob(glob: String): String {
        val out = StringBuilder("^")
        for (c in glob) {
            when (c) {
                '*' -> out.append(".*")
                '?' -> out.append('.')
                '.' -> out.append("\\.")
                '\\' -> out.append("\\\\")
                else -> out.append(c)
            }
        }
        out.append('$')
        return out.toString()
    }

    /**
     * Get location that converted to block position (.0)
     *
     * @param loc location
     * @return blocked location
     */
    @JvmStatic
    fun getBlockLocation(loc: Location): Location {
        val result = loc.clone()
        result.x = result.blockX.toDouble()
        result.y = result.blockY.toDouble()
        result.z = result.blockZ.toDouble()
        return result
    }
}
