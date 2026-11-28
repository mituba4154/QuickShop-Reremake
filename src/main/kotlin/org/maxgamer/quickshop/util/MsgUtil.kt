/*
 * This file is a part of project QuickShop, the name is MsgUtil.kt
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

import org.apache.commons.lang3.StringUtils
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.potion.PotionEffectType
import org.jetbrains.annotations.ApiStatus
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.ServiceInjector
import org.maxgamer.quickshop.api.event.ShopControlPanelOpenEvent
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.chat.QuickComponentImpl
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat
import org.maxgamer.quickshop.localization.game.game.GameLanguage
import org.maxgamer.quickshop.localization.game.game.MojangGameLanguageImpl
import org.maxgamer.quickshop.shop.ShopTransactionMessageContainer
import org.maxgamer.quickshop.ui.NegiShopInventory
import org.maxgamer.quickshop.util.logging.container.PluginGlobalAlertLog
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.sql.SQLException
import java.text.DecimalFormat
import java.util.LinkedList
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

object MsgUtil {
    private val OUTGOING_MESSAGES = ConcurrentHashMap<UUID, MutableList<ShopTransactionMessageContainer>>()

    @JvmField
    var gameLanguage: GameLanguage? = null

    private var cachedDecimalFormat: DecimalFormat? = null

    // クラス初期化時にプラグインが未設定でも壊れないよう、毎回現在のインスタンスを参照する
    private val plugin: QuickShop
        get() = QuickShop.getInstance()

    private lateinit var enchi18nConfig: YamlConfiguration
    private lateinit var itemi18nConfig: YamlConfiguration
    private lateinit var potioni18nConfig: YamlConfiguration

    /** game-language の設定値と、それから求めた言語コード */
    @Volatile
    private var cachedGameLanguageCode: Pair<String, String>? = null

    /** loadEnchi18n の後でのみ使える */
    @JvmStatic
    fun getEnchi18n(): YamlConfiguration = enchi18nConfig

    /** loadItemi18n の後でのみ使える */
    @JvmStatic
    fun getItemi18n(): YamlConfiguration = itemi18nConfig

    /** loadPotioni18n の後でのみ使える */
    @JvmStatic
    fun getPotioni18n(): YamlConfiguration = potioni18nConfig

    /**
     * Deletes any messages that are older than a week in the database, to save on space.
     */
    @JvmStatic
    fun clean() {
        plugin.logger.info("Cleaning purchase messages from the database that are over a week old...")
        // 604800,000 msec = 1 week.
        plugin.databaseHelper.cleanMessage(System.currentTimeMillis() - 604800000)
    }

    /**
     * Empties the queue of messages a player has and sends them to the player.
     *
     * @param p The player to message
     * @return True if success, False if the player is offline or null
     */
    @JvmStatic
    fun flush(p: OfflinePlayer): Boolean {
        val player = p.player ?: return false
        val uuid = player.uniqueId
        // 取り出しと追加（send）が競合しないよう、キュー全体を原子的に取り外してから送る
        val messages = OUTGOING_MESSAGES.remove(uuid) ?: return false
        for (msg in messages) {
            Util.debugLog("Accepted the msg for player " + player.name + " : " + msg)
            val text = msg.getMessage(player.locale)
            val hoverItemStr = msg.hoverItemStr
            if (hoverItemStr == null) {
                // 以前はアイテム無しのメッセージが送られずに破棄されていた
                sendDirectMessage(player, text)
                continue
            }
            try {
                val data = Util.deserialize(hoverItemStr)
                if (data == null) {
                    sendDirectMessage(player, text)
                } else {
                    plugin.quickChat.sendItemHologramChat(player, text, data)
                }
            } catch (_: InvalidConfigurationException) {
                sendDirectMessage(player, text)
            }
        }
        plugin.databaseHelper.cleanMessageForPlayer(uuid)
        return true
    }

    /**
     * Get item's i18n name, If you want get item name, use Util.getItemStackName
     *
     * @param itemBukkitName ItemBukkitName(e.g. Material.STONE.name())
     * @return String Item's i18n name.
     */
    @ApiStatus.ScheduledForRemoval
    @Deprecated("Use Util.getItemStackName")
    @JvmStatic
    fun getItemi18n(itemBukkitName: String): String {
        if (itemBukkitName.isEmpty()) {
            return "Item is empty"
        }
        val itemNameI18n = itemi18nConfig.getString("itemi18n.$itemBukkitName")
        if (!itemNameI18n.isNullOrEmpty()) {
            return itemNameI18n
        }
        val material = Material.matchMaterial(itemBukkitName) ?: return "Material not exist"
        return Util.prettifyText(material.name)
    }

    /**
     * Replace args in raw to args
     *
     * @param raw  text
     * @param args args
     * @return filled text
     */
    @JvmStatic
    fun fillArgs(raw: String?, vararg args: String?): String {
        if (raw.isNullOrEmpty()) {
            return ""
        }
        var result: String = raw
        for ((index, arg) in args.withIndex()) {
            result = StringUtils.replace(result, "{$index}", arg ?: "")
        }
        return result
    }

    @JvmStatic
    fun getDefaultGameLanguageCode(): String {
        val languageCode = plugin.config.getString("game-language", "default") ?: "default"
        cachedGameLanguageCode?.let { (key, value) ->
            if (key == languageCode) {
                return value
            }
        }
        val result = getGameLanguageCode(languageCode)
        cachedGameLanguageCode = languageCode to result
        return result
    }

    @ApiStatus.Experimental
    @JvmStatic
    fun getGameLanguageCode(languageCode: String): String {
        if (!"default".equals(languageCode, ignoreCase = true)) {
            return languageCode.replace("-", "_").lowercase(Locale.ROOT)
        }
        val locale = Locale.getDefault()
        val language = locale.language
        val country = locale.country
        val isLanguageEmpty = language.isNullOrEmpty()
        val isCountryEmpty = country.isNullOrEmpty()
        val code = when {
            isLanguageEmpty && isCountryEmpty -> "en_us"
            isLanguageEmpty -> country + '_' + country
            isCountryEmpty -> (language + '_' + language).let { if (it == "en_en") "en_us" else it }
            else -> language + '_' + country
        }
        return code.replace("-", "_").lowercase(Locale.ROOT)
    }

    @ApiStatus.ScheduledForRemoval
    @Deprecated("Internal loader")
    @JvmStatic
    fun loadGameLanguage(languageCode: String) {
        val injected = ServiceInjector.getGameLanguage()
        gameLanguage = injected ?: MojangGameLanguageImpl(plugin, languageCode).also { it.load() }
    }

    @JvmStatic
    fun getTranslateText(stack: ItemStack): String {
        @Suppress("DEPRECATION")
        val hasDisplayName = stack.hasItemMeta() && stack.itemMeta?.hasDisplayName() == true
        return if (plugin.config.getBoolean("force-use-item-original-name") || !hasDisplayName) {
            convertItemStackToTranslateText(stack.type)
        } else {
            Util.getItemStackName(stack)
        }
    }

    @JvmStatic
    fun convertItemStackToTranslateText(mat: Material): String =
        TextSplitter.bakeComponent(BungeeQuickChat.BungeeComponentBuilder().append(Util.getTranslateComponentForMaterial(mat)).create())

    @ApiStatus.ScheduledForRemoval
    @Deprecated("Internal loader")
    @JvmStatic
    fun loadI18nFile() {
        plugin.logger.info("Loading plugin translations files...")
        //Load game language i18n
        @Suppress("DEPRECATION")
        loadGameLanguage(plugin.config.getString("game-language", "default") ?: "default")
    }

    /** データフォルダの翻訳ファイルを読み、同梱のファイルを既定値にする（無ければ同梱のものを書き出す）。 */
    private fun loadTranslationFile(fileName: String): Pair<File, YamlConfiguration> {
        val file = File(plugin.dataFolder, fileName)
        val defaults = InputStreamReader(requireNotNull(plugin.getResource(fileName)) { "Missing bundled $fileName" }, StandardCharsets.UTF_8)
            .use { YamlConfiguration.loadConfiguration(it) }
        if (!file.exists()) {
            plugin.logger.info("Creating $fileName")
            plugin.saveResource(fileName, true)
        }
        val yaml = YamlConfiguration.loadConfiguration(file)
        yaml.options().copyDefaults(false)
        yaml.setDefaults(defaults)
        // Store it
        Util.parseColours(yaml as org.bukkit.configuration.ConfigurationSection)
        return file to yaml
    }

    private fun requireGameLanguage(): GameLanguage =
        gameLanguage ?: throw IllegalStateException("Game language has not been loaded yet")

    @ApiStatus.ScheduledForRemoval
    @Deprecated("Internal loader")
    @JvmStatic
    fun loadEnchi18n() {
        plugin.logger.info("Loading enchantments translations...")
        val (file, yaml) = loadTranslationFile("enchi18n.yml")
        enchi18nConfig = yaml
        @Suppress("DEPRECATION")
        for (ench in Enchantment.values()) {
            val existing = yaml.getString("enchi18n." + ench.key.key.trim())
            if (!existing.isNullOrEmpty()) {
                continue
            }
            val enchName = requireGameLanguage().getEnchantment(ench)
            yaml.set("enchi18n." + ench.key.key, enchName)
            plugin.logger.info("Found new ench [$enchName] , adding it to the config...")
        }
        try {
            yaml.save(file)
        } catch (e: IOException) {
            plugin.logger.log(Level.WARNING, "Could not load/save transaction enchname from enchi18n.yml. Skipping...", e)
        }
    }

    /**
     * Load Itemi18n fron file
     */
    @ApiStatus.ScheduledForRemoval
    @Deprecated("Internal loader")
    @JvmStatic
    fun loadItemi18n() {
        plugin.logger.info("Loading items translations...")
        val (file, yaml) = loadTranslationFile("itemi18n.yml")
        itemi18nConfig = yaml
        for (material in Material.entries) {
            val existing = yaml.getString("itemi18n." + material.name)
            if (!existing.isNullOrEmpty()) {
                continue
            }
            val itemName = requireGameLanguage().getItem(material)
            yaml.set("itemi18n." + material.name, itemName)
            plugin.logger.info("Found new items/blocks [$itemName] , adding it to the config...")
        }
        try {
            yaml.save(file)
        } catch (e: IOException) {
            plugin.logger.log(Level.WARNING, "Could not load/save transaction itemname from itemi18n.yml. Skipping...", e)
        }
    }

    @ApiStatus.ScheduledForRemoval
    @Deprecated("Internal loader")
    @JvmStatic
    fun loadPotioni18n() {
        plugin.logger.info("Loading potions translations...")
        val (file, yaml) = loadTranslationFile("potioni18n.yml")
        potioni18nConfig = yaml
        @Suppress("DEPRECATION")
        for (potion in PotionEffectType.values()) {
            val existing = yaml.getString("potioni18n." + potion.name)
            if (!existing.isNullOrEmpty()) {
                continue
            }
            val potionName = requireGameLanguage().getPotion(potion)
            plugin.logger.info("Found new potion [$potionName] , adding it to the config...")
            yaml.set("potioni18n." + potion.name, potionName)
        }
        try {
            yaml.save(file)
        } catch (e: IOException) {
            plugin.logger.log(Level.WARNING, "Could not load/save transaction potionname from potioni18n.yml. Skipping...", e)
        }
    }

    /**
     * loads all player purchase messages from the database.
     */
    @JvmStatic
    fun loadTransactionMessages() {
        OUTGOING_MESSAGES.clear() // Delete old messages
        try {
            plugin.databaseHelper.selectAllMessages().use { warpRS ->
                warpRS.resultSet.use { rs ->
                    while (rs.next()) {
                        val owner = rs.getString("owner") ?: continue
                        val ownerUUID = if (Util.isUUID(owner)) {
                            UUID.fromString(owner)
                        } else {
                            PlayerFinder.findUUIDByName(owner, true, true)
                        } ?: continue
                        val message = ShopTransactionMessageContainer.fromJson(rs.getString("message"))
                        queue(ownerUUID, message)
                    }
                }
            }
        } catch (e: SQLException) {
            plugin.logger.log(Level.WARNING, "Could not load transaction messages from database. Skipping.", e)
        }
    }

    private fun queue(uuid: UUID, message: ShopTransactionMessageContainer) {
        OUTGOING_MESSAGES.compute(uuid) { _, existing -> (existing ?: LinkedList()).also { it.add(message) } }
    }

    /**
     * @param uuid                   The uuid of the player to message
     * @param shopTransactionMessage The message to send them Sends the given player a message if they're online.
     * Else, if they're not online, queues it for them in the database.
     * @param isUnlimited            The shop is or unlimited
     *
     * Deprecated for always use for bukkit deserialize method (costing ~145ms)
     */
    @Deprecated("Use send(Shop, UUID, ShopTransactionMessageContainer)")
    @JvmStatic
    fun send(uuid: UUID, shopTransactionMessage: ShopTransactionMessageContainer, isUnlimited: Boolean) {
        if (isUnlimited && plugin.config.getBoolean("shop.ignore-unlimited-shop-messages")) {
            return // Ignore unlimited shops messages.
        }
        Util.debugLog(shopTransactionMessage.getMessage(null))
        deliver(uuid, shopTransactionMessage)
    }

    /**
     * @param shop                            The shop purchased
     * @param uuid                            The uuid of the player to message
     * @param shopTransactionMessageContainer The message to send, if the given player are online it will be send immediately,
     * Else, if they're not online, queues them in the database.
     */
    @JvmStatic
    fun send(shop: Shop, uuid: UUID, shopTransactionMessageContainer: ShopTransactionMessageContainer) {
        if (shop.isUnlimited && plugin.config.getBoolean("shop.ignore-unlimited-shop-messages")) {
            return // Ignore unlimited shops messages.
        }
        deliver(uuid, shopTransactionMessageContainer)
    }

    /** オンラインならすぐ送り、オフラインならキューと DB に保存する。 */
    private fun deliver(uuid: UUID, container: ShopTransactionMessageContainer) {
        val offlinePlayer = PlayerFinder.findOfflinePlayerByUUID(uuid)
        if (!offlinePlayer.isOnline) {
            queue(uuid, container)
            plugin.databaseHelper.saveOfflineTransactionMessage(uuid, container.toJson(), System.currentTimeMillis())
            return
        }
        val player = offlinePlayer.player ?: return
        val message = container.getMessage(player.locale)
        val hoverItemStr = container.hoverItemStr
        if (hoverItemStr == null) {
            // Normal msg
            sendDirectMessage(player, message)
            return
        }
        try {
            plugin.quickChat.sendItemHologramChat(player, message, requireNotNull(Util.deserialize(hoverItemStr)))
        } catch (_: Exception) {
            Util.debugLog("Unknown error, send by plain text.")
            // Normal msg
            sendDirectMessage(player, message)
        }
    }

    /**
     * Send controlPanel infomation to sender
     *
     * @param sender Target sender
     * @param shop   Target shop
     */
    @JvmStatic
    fun sendControlPanelInfo(sender: CommandSender, shop: Shop) {
        val permissions = QuickShop.getPermissionManager()
        // モデレーター（所有者・スタッフ）でも quickshop.other.control 保持者でもなければ表示しない
        if (sender !is Player
            || !permissions.hasPermission(sender, "quickshop.use")
            || !Util.canManageShop(sender, shop, "quickshop.other.control")
        ) {
            return
        }
        if (Util.fireCancellableEvent(ShopControlPanelOpenEvent(shop, sender))) {
            Util.debugLog("ControlPanel blocked by 3rd-party")
            return
        }
        plugin.shopManager.bakeShopRuntimeRandomUniqueIdCache(shop)
        val isOwner = shop.owner == sender.uniqueId
        val runtimeId = shop.runtimeRandomUniqueId.toString()
        val text = plugin.text()
        val options = ArrayList<ControlPanelOption>()
        // Owner
        if (!permissions.hasPermission(sender, "quickshop.setowner")) {
            options.add(ControlPanelOption(text.of(sender, "menu.owner", shop.ownerName()).forLocale(), null, null, false))
        } else {
            val showUuid = plugin.config.getBoolean("shop.show-owner-uuid-in-controlpanel-if-op") && shop.isUnlimited
            options.add(
                ControlPanelOption(
                    text.of(sender, "controlpanel.setowner", shop.ownerName() + if (showUuid) " (" + shop.owner + ")" else "").forLocale(),
                    text.of(sender, "controlpanel.setowner-hover").forLocale(),
                    "/qs setowner ", true
                )
            )
        }
        // Staff
        if ((permissions.hasPermission(sender, "quickshop.staff") && isOwner) || permissions.hasPermission(sender, "quickshop.other.staff")) {
            options.add(
                ControlPanelOption(
                    text.of(sender, "controlpanel.staff", shop.staffs.size).forLocale(),
                    text.of(sender, "command.description.staff").forLocale(),
                    "/qs staff ", true
                )
            )
        }
        // Unlimited
        if (permissions.hasPermission(sender, "quickshop.unlimited")) {
            options.add(
                ControlPanelOption(
                    text.of(sender, "controlpanel.unlimited", bool2String(shop.isUnlimited)).forLocale(),
                    text.of(sender, "controlpanel.unlimited-hover").forLocale(),
                    fillArgs("/qs silentunlimited {0}", runtimeId), false
                )
            )
        }
        // Always Counting
        if (permissions.hasPermission(sender, "quickshop.alwayscounting")) {
            options.add(
                ControlPanelOption(
                    text.of(sender, "controlpanel.alwayscounting", bool2String(shop.isAlwaysCountingContainer)).forLocale(),
                    text.of(sender, "controlpanel.alwayscounting-hover").forLocale(),
                    fillArgs("/qs silentalwayscounting {0}", runtimeId), false
                )
            )
        }
        // Buying/Selling Mode
        if (permissions.hasPermission(sender, "quickshop.create.buy") && permissions.hasPermission(sender, "quickshop.create.sell")) {
            if (shop.isSelling) {
                options.add(
                    ControlPanelOption(
                        text.of(sender, "controlpanel.mode-selling").forLocale(),
                        text.of(sender, "controlpanel.mode-selling-hover").forLocale(),
                        fillArgs("/qs silentbuy {0}", runtimeId), false
                    )
                )
            } else if (shop.isBuying) {
                options.add(
                    ControlPanelOption(
                        text.of(sender, "controlpanel.mode-buying").forLocale(),
                        text.of(sender, "controlpanel.mode-buying-hover").forLocale(),
                        fillArgs("/qs silentsell {0}", runtimeId), false
                    )
                )
            }
        }
        // Set Price
        if (permissions.hasPermission(sender, "quickshop.other.price") || isOwner) {
            val price = if (plugin.config.getBoolean("use-decimal-format")) decimalFormat(shop.price) else shop.price.toString()
            options.add(
                ControlPanelOption(
                    fillArgs(text.of(sender, "controlpanel.price").forLocale(), price),
                    text.of(sender, "controlpanel.price-hover").forLocale(),
                    "/qs price ", true
                )
            )
        }
        //Set amount per bulk
        if (QuickShop.getInstance().isAllowStack) {
            if (permissions.hasPermission(sender, "quickshop.other.amount")
                || (isOwner && permissions.hasPermission(sender, "quickshop.create.changeamount"))
            ) {
                options.add(
                    ControlPanelOption(
                        text.of(sender, "controlpanel.stack", shop.item.amount.toString()).forLocale(),
                        text.of(sender, "controlpanel.stack-hover").forLocale(),
                        "/qs size ", true
                    )
                )
            }
        }
        if (!shop.isUnlimited) {
            // Refill
            if (permissions.hasPermission(sender, "quickshop.refill")) {
                options.add(
                    ControlPanelOption(
                        text.of(sender, "controlpanel.refill", shop.price.toString()).forLocale(),
                        text.of(sender, "controlpanel.refill-hover").forLocale(),
                        "/qs refill ", true
                    )
                )
            }
            // Empty
            if (permissions.hasPermission(sender, "quickshop.empty")) {
                options.add(
                    ControlPanelOption(
                        text.of(sender, "controlpanel.empty", shop.price.toString()).forLocale(),
                        text.of(sender, "controlpanel.empty-hover").forLocale(),
                        fillArgs("/qs silentempty {0}", runtimeId), false
                    )
                )
            }
        }
        // Remove
        if (permissions.hasPermission(sender, "quickshop.other.destroy") || isOwner) {
            options.add(
                ControlPanelOption(
                    text.of(sender, "controlpanel.remove", shop.price.toString()).forLocale(),
                    text.of(sender, "controlpanel.remove-hover").forLocale(),
                    fillArgs("/qs silentremove {0}", runtimeId), false
                )
            )
        }
        val title = text.of(sender, "controlpanel.infomation").forLocale()
        NegiShopInventory.openControls(plugin, sender, shop, title, options)
    }

    @JvmRecord
    data class ControlPanelOption(val label: String, val tooltip: String?, val command: String?, val requiresInput: Boolean)

    /**
     * Translate boolean value to String, the symbon is changeable by language file.
     *
     * @param bool The boolean value
     * @return The result of translate.
     */
    @JvmStatic
    fun bool2String(bool: Boolean): String =
        QuickShop.getInstance().text().of(if (bool) "booleanformat.success" else "booleanformat.failed").forLocale()

    @JvmStatic
    fun decimalFormat(value: Double): String {
        val format = cachedDecimalFormat ?: try {
            //lazy initialize
            val pattern = plugin.config.getString("decimal-format")
            if (pattern == null) DecimalFormat() else DecimalFormat(pattern)
        } catch (e: Exception) {
            QuickShop.getInstance().logger.log(Level.WARNING, "Error when processing decimal format, using system default: " + e.message)
            DecimalFormat()
        }.also { cachedDecimalFormat = it }
        return format.format(value)
    }

    /**
     * Send globalAlert to ops, console, log file.
     *
     * @param content The content to send.
     */
    @JvmStatic
    fun sendGlobalAlert(content: String?) {
        if (content == null) {
            Util.debugLog("Ignoring a global alert with null content")
            return
        }
        sendMessageToOps(content)
        plugin.logger.warning(content)
        plugin.logEvent(PluginGlobalAlertLog(content))
    }

    /**
     * Send a message for all online Ops.
     *
     * @param message The message you want send
     */
    @JvmStatic
    fun sendMessageToOps(message: String) {
        val permissions = QuickShop.getPermissionManager()
        for (player in Bukkit.getOnlinePlayers()) {
            if (permissions.hasPermission(player, "quickshop.alerts")) {
                sendDirectMessage(player, message)
            }
        }
    }

    /**
     * Get Enchantment's i18n name.
     *
     * @param key The Enchantment.
     * @return Enchantment's i18n name.
     */
    @ApiStatus.ScheduledForRemoval
    @Deprecated("Use the game language")
    @JvmStatic
    fun getEnchi18n(key: Enchantment): String {
        val enchString = key.key.key
        if (enchString.isEmpty()) {
            return "Enchantment key is empty"
        }
        val enchI18n = enchi18nConfig.getString("enchi18n.$enchString")
        return if (!enchI18n.isNullOrEmpty()) enchI18n else Util.prettifyText(enchString)
    }

    @JvmStatic
    fun printEnchantment(p: Player, shop: Shop, chatSheetPrinter: ChatSheetPrinter) {
        val item = shop.item
        val meta = if (item.hasItemMeta()) item.itemMeta else null
        if (meta != null && meta.hasItemFlag(ItemFlag.HIDE_ENCHANTS) && plugin.config.getBoolean("respect-item-flag")) {
            return
        }
        val enchantments = if (meta != null && meta.hasEnchants()) meta.enchants else emptyMap()
        if (enchantments.isNotEmpty()) {
            chatSheetPrinter.printCenterLine(plugin.text().of(p, "menu.enchants").forLocale())
            printEnchantment(chatSheetPrinter, enchantments)
        }
        val storage = item.itemMeta as? EnchantmentStorageMeta ?: return
        val stored = storage.storedEnchants
        if (stored.isNotEmpty()) {
            chatSheetPrinter.printCenterLine(plugin.text().of(p, "menu.stored-enchants").forLocale())
            printEnchantment(chatSheetPrinter, stored)
        }
    }

    private fun printEnchantment(chatSheetPrinter: ChatSheetPrinter, enchantments: Map<Enchantment, Int?>) {
        for ((enchantment, level) in enchantments) {
            chatSheetPrinter.printLine(ChatColor.YELLOW.toString() + getEnchi18n(enchantment) + " " + RomanNumber.toRoman(level ?: 1))
        }
    }

    /**
     * Get potion effect's i18n name.
     *
     * @param potion potionType
     * @return Potion's i18n name.
     */
    @ApiStatus.ScheduledForRemoval
    @Deprecated("Use the game language")
    @JvmStatic
    fun getPotioni18n(potion: PotionEffectType): String {
        @Suppress("DEPRECATION")
        val potionString = potion.name.trim()
        if (potionString.isEmpty()) {
            return "Potion name is empty."
        }
        val potionI18n = potioni18nConfig.getString("potioni18n.$potionString")
        return if (!potionI18n.isNullOrEmpty()) potionI18n else Util.prettifyText(potionString)
    }

    @JvmStatic
    fun debugStackTrace(traces: Array<StackTraceElement>) {
        if (Util.isDisableDebugLogger()) {
            return
        }
        for (element in traces) {
            Util.debugLog("[TRACE]  [" + element.className + "] [" + element.methodName + "] (" + element.fileName + ":" + element.lineNumber + ") ")
        }
    }

    @JvmStatic
    fun sendDirectMessage(sender: UUID, vararg messages: String?) {
        sendDirectMessage(Bukkit.getPlayer(sender), *messages)
    }

    @JvmStatic
    fun sendDirectMessage(sender: CommandSender?, vararg messages: String?) {
        if (sender == null) {
            Util.debugLog("INFO: Sending message to null sender.")
            return
        }
        for (msg in messages) {
            if (msg.isNullOrEmpty()) {
                continue
            }
            try {
                val spilledString = TextSplitter.deBakeItem(msg)
                if (spilledString == null) {
                    plugin.quickChat.send(sender, msg)
                } else {
                    val builder = BungeeQuickChat.BungeeComponentBuilder()
                    builder.appendLegacyAndItem(spilledString.left, spilledString.components, spilledString.right)
                    plugin.quickChat.send(sender, QuickComponentImpl(builder.create()))
                }
            } catch (_: Throwable) {
                Util.debugLog("Failed to send formatted text.")
                sender.sendMessage(msg)
            }
        }
    }

    @JvmStatic
    fun isJson(str: String?): Boolean = try {
        JsonUtil.readObject(str!!)
        true
    } catch (_: Exception) {
        false
    }
}
