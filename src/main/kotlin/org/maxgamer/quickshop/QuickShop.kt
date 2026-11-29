/*
 * This file is a part of project QuickShop, the name is QuickShop.kt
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

package org.maxgamer.quickshop

import com.lishid.openinv.IOpenInv
import de.leonhard.storage.LightningBuilder
import de.leonhard.storage.Yaml
import de.leonhard.storage.internal.settings.ConfigSettings
import de.leonhard.storage.internal.settings.ReloadSettings
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginDescriptionFile
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.java.JavaPluginLoader
import org.jetbrains.annotations.ApiStatus
import org.maxgamer.quickshop.api.QuickShopAPI
import org.maxgamer.quickshop.api.chat.QuickChat
import org.maxgamer.quickshop.api.command.CommandManager
import org.maxgamer.quickshop.api.compatibility.CompatibilityManager
import org.maxgamer.quickshop.api.database.DatabaseHelper
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyType
import org.maxgamer.quickshop.api.event.QSConfigurationReloadEvent
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationManager
import org.maxgamer.quickshop.api.localization.text.TextManager
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.DisplayType
import org.maxgamer.quickshop.api.shop.ItemMatcher
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopManager
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat
import org.maxgamer.quickshop.command.SimpleCommandManager
import org.maxgamer.quickshop.database.AbstractDatabaseCore
import org.maxgamer.quickshop.database.DatabaseManager
import org.maxgamer.quickshop.database.MySQLCore
import org.maxgamer.quickshop.database.SQLiteCore
import org.maxgamer.quickshop.database.SimpleDatabaseHelper
import org.maxgamer.quickshop.economy.EconomyDispatcher
import org.maxgamer.quickshop.economy.Economy_GemsEconomy
import org.maxgamer.quickshop.economy.Economy_TNE
import org.maxgamer.quickshop.economy.Economy_Vault
import org.maxgamer.quickshop.integration.SimpleIntegrationManager
import org.maxgamer.quickshop.integration.worldguard.WorldGuardIntegration
import org.maxgamer.quickshop.listener.BlockListener
import org.maxgamer.quickshop.listener.ChatListener
import org.maxgamer.quickshop.listener.ChunkListener
import org.maxgamer.quickshop.listener.ClearLaggListener
import org.maxgamer.quickshop.listener.DisplayProtectionListener
import org.maxgamer.quickshop.listener.EconomySetupListener
import org.maxgamer.quickshop.listener.InternalListener
import org.maxgamer.quickshop.listener.LockListener
import org.maxgamer.quickshop.listener.PlayerListener
import org.maxgamer.quickshop.listener.PluginListener
import org.maxgamer.quickshop.listener.ShopProtectionListener
import org.maxgamer.quickshop.listener.SignListener
import org.maxgamer.quickshop.listener.WorldListener
import org.maxgamer.quickshop.listener.worldedit.WorldEditAdapter
import org.maxgamer.quickshop.localization.text.SimpleTextManager
import org.maxgamer.quickshop.permission.PermissionManager
import org.maxgamer.quickshop.shop.ShopLoader
import org.maxgamer.quickshop.shop.ShopPurger
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.shop.VirtualDisplayItem
import org.maxgamer.quickshop.ui.ShopInventory
import org.maxgamer.quickshop.util.GameVersion
import org.maxgamer.quickshop.util.HttpUtil
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PermissionChecker
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Timer
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.compatibility.SimpleCompatibilityManager
import org.maxgamer.quickshop.util.config.ConfigCommentUpdater
import org.maxgamer.quickshop.util.config.ConfigProvider
import org.maxgamer.quickshop.util.config.ConfigurationFixer
import org.maxgamer.quickshop.util.envcheck.CheckResult
import org.maxgamer.quickshop.util.envcheck.EnvCheckEntry
import org.maxgamer.quickshop.util.envcheck.EnvironmentChecker
import org.maxgamer.quickshop.util.matcher.item.BukkitItemMatcherImpl
import org.maxgamer.quickshop.util.matcher.item.QuickShopItemMatcherImpl
import org.maxgamer.quickshop.util.reload.ReloadManager
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.watcher.CalendarWatcher
import org.maxgamer.quickshop.watcher.DisplayAutoDespawnWatcher
import org.maxgamer.quickshop.watcher.DisplayWatcher
import org.maxgamer.quickshop.watcher.LogWatcher
import org.maxgamer.quickshop.watcher.OngoingFeeWatcher
import org.maxgamer.quickshop.watcher.ShopContainerWatcher
import org.maxgamer.quickshop.watcher.SignUpdateWatcher
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Locale
import java.util.StringJoiner
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * QuickShop のメインクラス（plugin.yml の main）。
 *
 * getter はすべてプロパティ（JVM 名 getX/isX）で、QuickShopAPI の getter もプロパティで実装する。
 */
open class QuickShop : JavaPlugin, QuickShopAPI {

    private val compatibilityTool = SimpleCompatibilityManager(this)
    private val shopLimits = HashMap<String, Int>(15)
    private val configProvider = ConfigProvider(this, File(dataFolder, "config.yml"))

    /** 停止時にまとめてキャンセルする定期タスク */
    private val timerTaskList = CopyOnWriteArrayList<ScheduledTask>()

    internal val shopInventory = ShopInventory(this)

    /** PacketEvents による仮想表示の管理リスナーを登録したか */
    private var virtualDisplayLoaded = false
    private var onLoadCalled = false
    private var loggingLocation = 0

    @Volatile
    private var display = true

    @Volatile
    private var priceChangeRequiresFee = false

    @Volatile
    private var allowStack = false
    private var limit = false

    private lateinit var integrationManager: SimpleIntegrationManager
    private lateinit var databaseHelperImpl: SimpleDatabaseHelper
    private lateinit var commandManagerImpl: SimpleCommandManager
    private lateinit var itemMatcherImpl: ItemMatcher
    private lateinit var shopManagerImpl: SimpleShopManager
    private lateinit var textManagerImpl: SimpleTextManager

    val reloadManager = ReloadManager()
    val quickChat: QuickChat = BungeeQuickChat(this)

    /** null でなければ起動を中断しており、/qs でこのエラーを表示する */
    var bootError: BootError? = null

    /** キュー付きのデータベース管理 */
    lateinit var databaseManager: DatabaseManager
        private set

    /** 互換のために残している。manager#getDatabase#getTablePrefix を使うこと。 */
    @Deprecated("Use DatabaseManager's table prefix instead.")
    var dbPrefix = ""
        private set

    var displayItemCheckTicks = 0
        private set

    @Suppress("DEPRECATION")
    @Deprecated("Display checks are scheduled per shop region.")
    val displayWatcher: DisplayWatcher?
        get() = null

    /** 取引に使う経済プロバイダー */
    @Volatile
    var economy: AbstractEconomy? = null
        private set

    /** QuickShop 内部の経済処理を直列に実行するキュー（GlobalRegionScheduler 上） */
    val economyDispatcher = EconomyDispatcher(this)

    @Volatile
    var logWatcher: LogWatcher? = null
        private set

    /** OpenInv（未導入なら null） */
    var openInvPlugin: Plugin? = null
        private set

    /** PlaceholderAPI（未導入なら null） */
    var placeHolderAPI: Plugin? = null
        private set

    /** 操作権限の確認に使う */
    lateinit var permissionChecker: PermissionChecker
        private set

    /** サーバーごとの永続識別子 */
    lateinit var serverUniqueID: UUID
        private set

    lateinit var shopLoader: ShopLoader
        private set
    var displayAutoDespawnWatcher: DisplayAutoDespawnWatcher? = null
        private set
    var ongoingFeeWatcher: OngoingFeeWatcher? = null
        private set
    lateinit var signUpdateWatcher: SignUpdateWatcher
        private set
    lateinit var shopContainerWatcher: ShopContainerWatcher
        private set

    @Deprecated("Display despawning is always scheduled on the owning region.")
    val isEnabledAsyncDisplayDespawn: Boolean
        get() = false

    var blocksHubPlugin: Plugin? = null
        private set
    var lwcPlugin: Plugin? = null
        private set
    var shopCache: Cache? = null
        private set

    @Volatile
    var isIncludeOfflinePlayer = false
        private set
    lateinit var environmentChecker: EnvironmentChecker
        private set
    lateinit var buildInfo: BuildInfo
        private set

    @Volatile
    var currency: String? = null
        private set
    lateinit var calendarWatcher: CalendarWatcher
        private set
    var worldEditPlugin: Plugin? = null
        private set
    var worldEditAdapter: WorldEditAdapter? = null
        private set
    lateinit var shopPurger: ShopPurger
        private set

    /** 旧 API 互換の LightningStorage 版設定 */
    @Deprecated("Use getConfig() instead.")
    val configuration: Yaml by lazy {
        LightningBuilder
            .fromFile(File(dataFolder, "config.yml"))
            .addInputStreamFromResource("config.yml")
            .setReloadSettings(ReloadSettings.MANUALLY)
            .setConfigSettings(ConfigSettings.PRESERVE_COMMENTS)
            .createYaml()
    }

    /** MockBukkit 用 */
    constructor() : super()

    /** MockBukkit 用 */
    @Suppress("DEPRECATION")
    protected constructor(loader: JavaPluginLoader, description: PluginDescriptionFile, dataFolder: File, file: File) :
        super(loader, description, dataFolder, file)

    val integrationHelper: IntegrationManager
        get() = integrationManager

    /**
     * プレイヤーのショップ上限を返す。
     *
     * @param p 対象プレイヤー
     * @return ショップ上限
     */
    fun getShopLimit(p: Player): Int {
        var max = config.getInt("limits.default")
        for ((permission, amount) in shopLimits) {
            if (amount > max && getPermissionManager().hasPermission(p, permission)) {
                max = amount
            }
        }
        return max
    }

    /** 連携プラグインの検出 */
    private fun load3rdParty() {
        val pluginManager = Bukkit.getPluginManager()
        // OpenInv との互換のため（https://github.com/KaiKikuchi/QuickShop/issues/139）
        if (config.getBoolean("plugin.OpenInv")) {
            val openInv = pluginManager.getPlugin("OpenInv")
            openInvPlugin = openInv
            if (Util.isFolia()) {
                logger.info(if (openInv?.isEnabled == true) {
                    "On Folia, ender chest shops use the online owner's entity scheduler, and offline owners' inventories are " +
                        "loaded, changed and saved through OpenInv on the global region, one owner at a time."
                } else {
                    "On Folia, ender chest shops use the online owner's entity scheduler. Offline owners need OpenInv."
                })
            }
            if (openInv != null && openInv.isEnabled) {
                try {
                    // コンパイル時の OpenInv API（ContainerShop と同じ IOpenInv）で判定する。
                    // 古い OpenInv で IOpenInv が無ければ型の解決に失敗する
                    if (Util.verifyClassLoader(openInv) && openInv is IOpenInv) {
                        logger.info("Successfully loaded OpenInv support!")
                    } else {
                        logger.info("Failed to load OpenInv support, this version is unsupported!")
                    }
                } catch (_: LinkageError) {
                    logger.info("Failed to find IOpenInv interface, this version is unsupported!")
                }
            }
        }
        if (config.getBoolean("plugin.PlaceHolderAPI")) {
            val papi = pluginManager.getPlugin("PlaceholderAPI")
            placeHolderAPI = papi
            if (papi != null && papi.isEnabled) {
                if (Util.verifyClassLoader(papi) && Util.loadClassAndCheckName(papi, "me.clip.placeholderapi.PlaceholderAPIPlugin")) {
                    logger.info("Successfully loaded PlaceHolderAPI support!")
                } else {
                    logger.info("Failed to load PlaceHolderAPI support, this version is unsupported!")
                }
            }
        }
        if (config.getBoolean("plugin.BlockHub.enable")) {
            val blocksHub = pluginManager.getPlugin("BlocksHub")
            blocksHubPlugin = blocksHub
            if (blocksHub != null && Util.isFolia()) {
                // BlocksHub は Folia 非対応で、hasAccess は各保護プラグインの API をメインスレッド前提で呼び出す
                logger.warning("Disabled the BlocksHub support on Folia: BlocksHub does not support Folia, and its access checks call other protection plugins assuming the main thread.")
                blocksHubPlugin = null
            } else if (blocksHub != null && blocksHub.isEnabled) {
                if (Util.verifyClassLoader(blocksHub) && Util.loadClassAndCheckName(blocksHub, "org.primesoft.blockshub.BlocksHubBukkit")) {
                    logger.info("Successfully loaded BlockHub support!")
                } else {
                    logger.info("Failed to load BlockHub support, this version is unsupported!")
                }
            }
        }
        if (config.getBoolean("plugin.WorldEdit")) {
            val worldEdit = pluginManager.getPlugin("WorldEdit")
            worldEditPlugin = worldEdit
            if (worldEdit != null && worldEdit.isEnabled) {
                if (Util.verifyClassLoader(worldEdit) && Util.loadClassAndCheckName(worldEdit, "com.sk89q.worldedit.bukkit.WorldEditPlugin")) {
                    worldEditAdapter = WorldEditAdapter(this).also { it.register() }
                    logger.info("Successfully loaded WorldEdit support!")
                } else {
                    logger.info("Failed to load WorldEdit support, this version is unsupported!")
                }
            }
        }
        if (config.getBoolean("plugin.LWC")) {
            val lwc = pluginManager.getPlugin("LWC")
            lwcPlugin = lwc
            if (lwc != null && Util.isFolia()) {
                // LWC は Folia 非対応で、findProtection はキャッシュに無ければ同期 DB 問い合わせを行い、
                // そのキャッシュと DB 接続はメインスレッドからの逐次利用が前提
                logger.warning("Disabled the LWC support on Folia: LWC does not support Folia, and its protection lookups run synchronous database queries " +
                    "through caches that are only safe to use from the main thread.")
                lwcPlugin = null
            } else if (lwc != null && lwc.isEnabled) {
                if (Util.verifyClassLoader(lwc) &&
                    Util.loadClassAndCheckName(lwc, "com.griefcraft.lwc.LWCPlugin") &&
                    Util.isMethodAvailable("com.griefcraft.lwc.LWC", "findProtection", org.bukkit.Location::class.java)
                ) {
                    logger.info("Successfully loaded LWC support!")
                } else {
                    logger.warning("Unsupported LWC version, please make sure you are using the modern version of LWC!")
                    lwcPlugin = null
                }
            }
        }
        pluginManager.registerEvents(compatibilityTool, this)
        compatibilityTool.searchAndRegisterPlugins()
        if (!display) return
        when (AbstractDisplayItem.getNowUsing()) {
            // PacketEvents が無い場合は getNowUsing が REALITEM へ切り替えている
            DisplayType.VIRTUALITEM -> {
                VirtualDisplayItem.VirtualDisplayItemManager.load()
                virtualDisplayLoaded = true
            }

            DisplayType.REALITEM -> {
                logger.warning("You're using Real Display system and that may cause your server lagg, switch to Virtual Display system if you can! (Checkout display-type option in config.yml)")
                unregisterClearLagItemMerge()
            }

            else -> {}
        }
    }

    /** ClearLag の ItemMerge は実アイテム表示を壊すので登録を外す */
    private fun unregisterClearLagItemMerge() {
        val clearLag = Bukkit.getPluginManager().getPlugin("ClearLag") ?: return
        if (!Util.verifyClassLoader(clearLag)) return
        try {
            val handlers = ItemSpawnEvent.getHandlerList()
            for (registered in handlers.registeredListeners) {
                if (registered.plugin != clearLag ||
                    registered.listener.javaClass.name != "me.minebuilders.clearlag.listeners.ItemMergeListener"
                ) {
                    continue
                }
                handlers.unregister(registered.listener)
                logger.warning("+++++++++++++++++++++++++++++++++++++++++++")
                logger.severe("Detected incompatible module of ClearLag-ItemMerge module, it will broken the QuickShop display, we already unregister this module listener!")
                logger.severe("Please turn off it in the ClearLag config.yml or turn off the QuickShop display feature!")
                logger.severe("If you didn't do that, this message will keep spam in your console every times you server boot up!")
                logger.warning("+++++++++++++++++++++++++++++++++++++++++++")
            }
        } catch (_: Exception) {
        }
    }

    fun logEvent(eventObject: Any) {
        val watcher = logWatcher ?: return
        if (loggingLocation == 0) {
            watcher.log(JsonUtil.getGson().toJson(eventObject))
        } else {
            databaseHelperImpl.insertHistoryRecord(eventObject)
        }
    }

    /**
     * 経済プロバイダーを読み込む。
     *
     * @return 成功したら true。設定が不正、またはプロバイダーが使えない場合は false
     */
    fun loadEcon(): Boolean {
        try {
            var core: AbstractEconomy? = null
            when (EconomyType.fromID(config.getInt("economy-type"))) {
                EconomyType.UNKNOWN -> {
                    setupBootError(BootError(logger, "Can't load the Economy provider, invaild value in config.yml."), true)
                    return false
                }

                EconomyType.VAULT -> {
                    val vault = Economy_Vault(this)
                    core = vault
                    Util.debugLog("Now using the Vault economy system.")
                    if (config.getDouble("tax", 0.0) > 0) {
                        prepareVaultTaxAccount(vault)
                    }
                }

                EconomyType.GEMS_ECONOMY -> {
                    core = Economy_GemsEconomy(this)
                    Util.debugLog("Now using the GemsEconomy economy system.")
                }

                EconomyType.TNE -> {
                    core = Economy_TNE(this)
                    Util.debugLog("Now using the TNE economy system.")
                }

                else -> Util.debugLog("No any economy provider selected.")
            }
            economy = core
            if (core == null) {
                return false
            }
            if (!core.isValid) {
                setupBootError(BuiltInSolution.econError(), false)
                return false
            }
            economy = ServiceInjector.getEconomy(core)
            scheduleJournalRecovery()
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "Something going wrong when loading up economy system", e)
            logger.severe("QuickShop could not hook into a economy/Not found Vault or Reserve!")
            logger.severe("QuickShop CANNOT start!")
            setupBootError(BuiltInSolution.econError(), false)
            logger.severe("Plugin listeners was disabled, please fix the economy issue.")
            return false
        }
        return true
    }

    /**
     * 経済サービスの準備後、前回までの未完了の取引記録を区分し、安全に閉じられるもの・自動で戻せる入出金を処理する。
     * Vault のサービス登録を待つため少し遅らせる。同じ記録を何度処理しても二重に実行しない。
     */
    private fun scheduleJournalRecovery() {
        Bukkit.getGlobalRegionScheduler().runDelayed(this, {
            if (!isEnabled) return@runDelayed
            shopManagerImpl.tradeCoordinator.journal.startupRecovery().whenComplete { summary, failure ->
                if (failure != null) logger.log(Level.SEVERE, "Could not classify unresolved trade journal entries.", failure)
                else logger.info(summary)
            }
        }, 100)
    }

    /** 税金口座が Vault に無ければ作成を試みる */
    private fun prepareVaultTaxAccount(vault: Economy_Vault) {
        val taxAccount = config.getString("tax-account", "tax")
        if (taxAccount.isNullOrEmpty() || !vault.isValid) return
        val binding = vault.currentBinding()
        if (Util.isFolia() && binding?.asynchronous == null && binding?.foliaSync == null) return
        val tax = try {
            val id = if (Util.isUUID(taxAccount)) UUID.fromString(taxAccount)
                else PlayerFinder.findUUIDByName(taxAccount, true, true) ?: return
            PlayerFinder.findOfflinePlayerByUUID(id)
        } catch (failure: RuntimeException) {
            logger.log(Level.WARNING, "Could not resolve the configured Vault tax account.", failure)
            return
        }
        economyDispatcher.submit(vault, "prepare tax account") { vault.ensureAccount(tax, taxAccount) }
            .whenComplete { available, failure ->
                if (!isEnabled) return@whenComplete
                if (failure != null) logger.log(Level.WARNING, "Could not prepare the Vault tax account.", failure)
                else if (available != true) logger.warning("The economy provider could not create the configured tax account.")
            }
    }

    override fun getConfig(): FileConfiguration = configProvider.get()

    @ApiStatus.ScheduledForRemoval
    @Deprecated("Use saveConfiguration() instead.", ReplaceWith("saveConfiguration()"))
    override fun saveConfig() {
        saveConfiguration()
    }

    fun saveConfiguration() {
        configProvider.save()
    }

    /** QuickShop の設定を読み直す */
    @Deprecated("Use reloadConfiguration() instead.", ReplaceWith("reloadConfiguration()"))
    override fun reloadConfig() {
        reloadConfiguration()
    }

    fun reloadConfiguration() {
        configProvider.reload()
        applyReloadedConfiguration()
    }

    private fun applyReloadedConfiguration() {
        val cfg = config
        // よく参照する値を読み込む
        display = cfg.getBoolean("shop.display-items")
        priceChangeRequiresFee = cfg.getBoolean("shop.price-change-requires-fee")
        displayItemCheckTicks = cfg.getInt("shop.display-items-check-ticks")
        allowStack = cfg.getBoolean("shop.allow-stacks")
        isIncludeOfflinePlayer = cfg.getBoolean("include-offlineplayer-for-command")
        currency = cfg.getString("currency")?.takeUnless { it.isEmpty() }
        loggingLocation = cfg.getInt("logging.location")
        // 再読み込みのたびに作り直すので、古いログは書き出して閉じてから同じファイルを開き直す
        logWatcher?.close()
        logWatcher = if (cfg.getBoolean("logging.enable")) LogWatcher(this, File(dataFolder, "qs.log")) else null
        Bukkit.getPluginManager().callEvent(QSConfigurationReloadEvent(this))
    }

    private val activeReload = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<Unit>?>()

    /** 設定ファイルを非同期で解析し、設定とモジュールをグローバルリージョンで更新する。 */
    fun reloadConfigurationAsync(): java.util.concurrent.CompletableFuture<Unit> {
        val result = java.util.concurrent.CompletableFuture<Unit>()
        if (!isEnabled || !activeReload.compareAndSet(null, result)) {
            result.completeExceptionally(IllegalStateException("A configuration reload cannot be started"))
            return result
        }
        result.whenComplete { _, _ -> activeReload.compareAndSet(result, null) }
        try {
            Bukkit.getAsyncScheduler().runNow(this) {
                try {
                    val snapshot = configProvider.loadSnapshot(fallbackToDefault = false)
                    // 解析・検証は非同期で行い、不正な値があれば反映せず現在の設定を保つ
                    val problems = validateConfiguration(snapshot)
                    require(problems.isEmpty()) { "The new configuration was rejected: " + problems.joinToString("; ") }
                    Bukkit.getGlobalRegionScheduler().run(this) {
                        val previous = org.bukkit.configuration.file.YamlConfiguration()
                        try {
                            check(isEnabled) { "QuickShop was disabled during reload" }
                            previous.loadFromString(config.saveToString())
                            warnRestartRequired(previous, snapshot)
                            configProvider.install(snapshot)
                            applyReloadedConfiguration()
                            val failed = reloadManager.reload().filterValues { it.status == ReloadStatus.EXCEPTION }
                            check(failed.isEmpty()) { "Modules failed to reload: " + failed.keys.joinToString() }
                            result.complete(Unit)
                        } catch (failure: Exception) {
                            // 一部だけ新しい設定になった状態で取引を続けないよう、正常だった設定へ戻す
                            restoreConfiguration(previous, failure)
                            result.completeExceptionally(failure)
                        }
                    }
                } catch (failure: Exception) {
                    result.completeExceptionally(failure)
                }
            }
        } catch (failure: RuntimeException) {
            result.completeExceptionally(failure)
        }
        return result
    }

    /** 再読み込みする設定の明らかな不正値を挙げる（反映前に非同期で呼ぶ） */
    private fun validateConfiguration(snapshot: org.bukkit.configuration.file.YamlConfiguration): List<String> {
        val problems = ArrayList<String>()
        if (EconomyType.fromID(snapshot.getInt("economy-type")) == EconomyType.UNKNOWN) problems += "economy-type is unknown"
        fun amount(key: String, below: Double = Double.POSITIVE_INFINITY) {
            if (!snapshot.contains(key)) return
            val value = snapshot.getDouble(key)
            if (!value.isFinite() || value < 0 || value >= below) problems += "$key must be a finite number in [0, $below)"
        }
        amount("tax", 1.0)
        amount("shop.cost")
        amount("shop.ongoing-fee.cost-per-shop")
        amount("shop.fee-for-price-change")
        if (snapshot.contains("shop.ongoing-fee.ticks") && snapshot.getInt("shop.ongoing-fee.ticks") <= 0) {
            problems += "shop.ongoing-fee.ticks must be positive"
        }
        return problems
    }

    /** 再読み込みでは安全に切り替えられず、サーバーの再起動で反映される設定の変更を知らせる */
    private fun warnRestartRequired(previous: org.bukkit.configuration.ConfigurationSection,
                                    next: org.bukkit.configuration.ConfigurationSection) {
        val changed = RESTART_REQUIRED_KEYS.filter { key ->
            val before = previous.get(key)
            val after = next.get(key)
            val text = { value: Any? -> (value as? org.bukkit.configuration.ConfigurationSection)?.getValues(true)?.toString() ?: value?.toString() }
            text(before) != text(after)
        }
        if (changed.isNotEmpty()) {
            logger.warning("These settings changed but only take effect after a server restart: ${changed.joinToString()}")
        }
    }

    private fun restoreConfiguration(previous: org.bukkit.configuration.file.YamlConfiguration, failure: Exception) {
        logger.log(Level.SEVERE, "Configuration reload failed; restoring the previous configuration.", failure)
        if (previous.getKeys(false).isEmpty()) return
        try {
            configProvider.install(previous)
            applyReloadedConfiguration()
            reloadManager.reload()
        } catch (restoreFailure: Exception) {
            logger.log(Level.SEVERE, "Could not restore the previous configuration; restart the server.", restoreFailure)
        }
    }

    /** onEnable より前に呼ばれ、インスタンスを最初に用意する */
    final override fun onLoad() {
        pluginInstance = this
        Util.setPlugin(this)
        onLoadCalled = true
        logger.info("QuickShop ${getFork()} - Early boot step - Booting up")
        // ここから下は一度だけ実行する
        buildInfo = BuildInfo(getResource("BUILDINFO"))
        runtimeCheck(EnvCheckEntry.Stage.ON_LOAD)
        logger.info("Reading the configuration...")
        initConfiguration()
        bootError = null
        logger.info("Loading bundled shop translations.")
        textManagerImpl = SimpleTextManager(this).also { it.load() }
        logger.info("Loading up integration modules.")
        integrationManager = SimpleIntegrationManager(this)
        integrationManager.callIntegrationsLoad(IntegrateStage.onLoadBegin)
        // WorldGuard のフラグは onLoad 中に登録する必要がある
        if (config.getBoolean("integration.worldguard.enable") && Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            integrationManager.register(WorldGuardIntegration(this))
        }
        integrationManager.callIntegrationsLoad(IntegrateStage.onLoadAfter)
        logger.info("QuickShop ${getFork()} - Early boot step - Complete")
    }

    /**
     * 停止処理。Folia ではどのスレッドから呼ばれても安全に終わるよう、
     * 所有リージョンに依存する後片付けは各マネージャー側で所有確認してから行う。
     */
    final override fun onDisable() {
        val coordinator = if (::shopManagerImpl.isInitialized) shopManagerImpl.tradeCoordinator else null
        coordinator?.beginShutdown()
        activeReload.getAndSet(null)?.completeExceptionally(java.util.concurrent.CancellationException("QuickShop is shutting down"))
        logger.info("QuickShop is finishing remaining work, this may need a while...")
        shopInventory.close()
        val integrations = if (::integrationManager.isInitialized) integrationManager else null
        integrations?.callIntegrationsUnload(IntegrateStage.onUnloadBegin)

        // 後片付けやデータベースのフラッシュと並行して動かないよう、先に定期タスクを止める
        Util.debugLog("Unregistering tasks...")
        timerTaskList.forEach { it.cancel() }
        timerTaskList.clear()
        if (::calendarWatcher.isInitialized) {
            calendarWatcher.stop()
        }
        // 進行中の取引は新しい段階を動かさず、実行前の経済処理も実行しない（無効化後にタスクを動かさない）。
        // そのうえで取引を「中断」としてジャーナルに記録する。他のリージョンには触れない
        val cancelledEconomyCalls = economyDispatcher.stop()
        if (cancelledEconomyCalls > 0) {
            logger.warning("Cancelled $cancelledEconomyCalls economy calls that had not started before shutdown.")
        }
        coordinator?.abortActive(closeJournal = false)
        Bukkit.getGlobalRegionScheduler().cancelTasks(this)
        Bukkit.getAsyncScheduler().cancelTasks(this)

        Util.debugLog("Unregister hooks...")
        worldEditAdapter?.unregister()

        Util.debugLog("Calling integrations...")
        integrations?.callIntegrationsUnload(IntegrateStage.onUnloadAfter)
        integrations?.unregisterAll()
        compatibilityTool.unregisterAll()

        Util.debugLog("Cleaning up resources and unloading all shops...")
        // 表示アイテムを片付ける（仮想表示の破棄パケットもここで送られる）。
        // Folia では所有しているリージョンのショップだけをアンロードし、他リージョンへはアクセスしない。
        // 残った実アイテム表示は永続化していない（RealDisplayItem#safeGuard）ので、ワールドの保存には含まれない

        if (::shopManagerImpl.isInitialized) {
            shopManagerImpl.clear()
        }
        if (virtualDisplayLoaded) {
            virtualDisplayLoaded = false
            VirtualDisplayItem.VirtualDisplayItemManager.unload()
        }

        Util.debugLog("Cleaning up database queues...")
        try {
            if (::databaseManager.isInitialized) databaseManager.unInit()
        } finally {
            coordinator?.journal?.close()
        }
        logWatcher?.close()

        Util.debugLog("Cleanup listeners...")
        HandlerList.unregisterAll(this)
        Util.debugLog("Unregistering plugin services...")
        server.servicesManager.unregisterAll(this)
        Util.debugLog("Shutdown okhttp client...")
        HttpUtil.shutdown()
        Util.debugLog("All shutdown work is finished.")
    }

    fun reload() {
        reloadManager.reload()
    }

    private fun initConfiguration() {
        dataFolder.mkdirs()
        try {
            saveDefaultConfig()
        } catch (_: IllegalArgumentException) {
            logger.severe("Failed to save config.yml from jar, The binary file of QuickShop may corrupted. Please re-download from our website.")
        }
        reloadConfiguration()
        if (config.getInt("config-version", 0) == 0) {
            config.set("config-version", 1)
        }
        try {
            // server-uuid が無ければここで生成される
            updateConfig(config.getInt("config-version"))
        } catch (exception: IOException) {
            logger.log(Level.WARNING, "Failed to update configuration", exception)
        }
        serverUniqueID = config.getString("server-uuid")
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: UUID.randomUUID()
    }

    private fun runtimeCheck(stage: EnvCheckEntry.Stage) {
        val checker = EnvironmentChecker(this)
        environmentChecker = checker
        val report = checker.run(stage)
        val joiner = StringJoiner("\n")
        if (report.finalResult.ordinal > CheckResult.WARNING.ordinal) {
            for ((entry, result) in report.results) {
                if (result.result.ordinal > CheckResult.WARNING.ordinal) {
                    joiner.add("- [${result.result.display}/${entry.name}] ${result.resultMessage}")
                }
            }
        }
        // プラグインの無効化やサーバー停止が必要か判定する
        when (report.finalResult) {
            CheckResult.DISABLE_PLUGIN -> Bukkit.getPluginManager().disablePlugin(this)
            CheckResult.STOP_WORKING -> {
                setupBootError(BootError(logger, joiner.toString()), true)
                // タブ補完を無効化する
                getCommand("qs")?.let { command -> Util.mainThreadRun { command.tabCompleter = this@QuickShop } }
            }

            CheckResult.KILL_SERVER -> killServer(checker)
            else -> {}
        }
    }

    /** 改ざんや感染の兆候を検出したとき、報告書を残してサーバープロセスを止める */
    private fun killServer(checker: EnvironmentChecker) {
        logger.severe("[Security Risk Detected] QuickShop forcing crash the server for security, contact the developer for details.")
        val result = checker.reportMaker.bake()
        val uri = writeSecurityReportToFile(result)?.toURI()
        if (uri != null) {
            logger.warning("[Security Risk Detected] To get more details, please check: $uri")
            try {
                if (java.awt.Desktop.isDesktopSupported()) {
                    val desktop = java.awt.Desktop.getDesktop()
                    if (desktop.isSupported(java.awt.Desktop.Action.BROWSE)) {
                        desktop.browse(uri)
                        logger.warning("[Security Risk Detected] A browser already open for you. ")
                    }
                }
            } catch (_: Throwable) {
                // 開けなければコンソールへ直接出す
                logger.severe(result)
            }
        } else {
            // 書き込みに失敗したらコンソールへ直接出す
            logger.severe(result)
        }
        logger.handlers.forEach { it.flush() }
        Runtime.getRuntime().halt(-1)
    }

    private fun writeSecurityReportToFile(report: String): File? {
        val file = File(dataFolder, "${UUID.randomUUID()}.security.letter.txt")
        return try {
            java.nio.channels.FileChannel.open(file.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE).use { output ->
                val bytes = java.nio.ByteBuffer.wrap(report.toByteArray(StandardCharsets.UTF_8))
                while (bytes.hasRemaining()) output.write(bytes)
                output.force(true)
            }
            file.canonicalFile
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Failed to write security report!", e)
            null
        }
    }

    final override fun onEnable() {
        if (!onLoadCalled) {
            logger.severe("FATAL: onLoad not called and QuickShop trying patching them... Some Integrations will won't work or work incorrectly!")
            try {
                onLoad()
            } catch (_: Throwable) {
            }
        }
        shopInventory.initialize()
        economyDispatcher.start()
        val enableTimer = Timer(true)
        integrationManager.callIntegrationsLoad(IntegrateStage.onEnableBegin)

        logger.info("QuickShop ${getFork()}")

        // 実行環境を確認する
        logger.info("Starting plugin self-test, please wait...")
        runtimeCheck(EnvCheckEntry.Stage.ON_ENABLE)
        if (!isEnabled) {
            return
        }

        logger.info("Reading the configuration...")
        initConfiguration()

        logger.info("Developers: " + Util.list2String(pluginMeta.authors))
        logger.info("Original author: Netherfoam, Timtower, KaiNoMood")
        logger.info("Let's start loading the plugin")
        logger.info("Chat processor selected: Hardcoded BungeeChat Lib")

        // ユーティリティの初期化
        loadItemMatcher()
        Util.initialize()
        try {
            MsgUtil.loadI18nFile()
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Error when loading translation", e)
        }
        MsgUtil.loadItemi18n()
        MsgUtil.loadEnchi18n()
        MsgUtil.loadPotioni18n()

        // 連携プラグイン
        load3rdParty()

        // データベース
        if (!setupDatabase()) {
            logger.severe("QuickShop cannot start without a working database, disabling the plugin.")
            Bukkit.getPluginManager().disablePlugin(this)
            return
        }

        // ショップ管理より先に初期化する
        permissionManagerInstance = PermissionManager(this)
        if (display && config.getBoolean("shop.display-auto-despawn")) {
            val watcher = DisplayAutoDespawnWatcher(this)
            displayAutoDespawnWatcher = watcher
            // 走査は各プレイヤー・各ショップの所有スレッドへ振り分けられる
            timerTaskList.add(
                Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    this, { watcher.run() }, 20, config.getInt("shop.display-check-time").coerceAtLeast(1).toLong()
                )
            )
        }

        logger.info("Registering commands...")
        // BootError 表示のため先に用意する
        commandManagerImpl = SimpleCommandManager(this)
        val qsCommand = requireNotNull(getCommand("qs")) { "The qs command is missing from plugin.yml" }
        qsCommand.setExecutor(commandManagerImpl)
        qsCommand.tabCompleter = commandManagerImpl

        registerCustomCommands()

        shopManagerImpl = SimpleShopManager(this)
        // 前回の停止・クラッシュで終わらなかった取引の確認と、取引記録の開始
        shopManagerImpl.tradeCoordinator.open()

        permissionChecker = PermissionChecker(this)
        loadLimits()
        if (config.getInt("shop.finding.distance") > 100 && config.getBoolean("shop.finding.exclude-out-of-stock")) {
            logger.severe("Shop find distance is too high with chunk loading feature turned on! It may cause lag! Pick a number under 100!")
        }

        shopCache = if (config.getBoolean("use-caching")) Cache(this) else null

        signUpdateWatcher = SignUpdateWatcher(this)
        shopContainerWatcher = ShopContainerWatcher(this)
        // ショップの読み込み（DB の読み込み後、各ショップは所有リージョンで復元される）
        shopLoader = ShopLoader(this)
        shopLoader.loadShops()

        logger.info("Registering listeners...")
        registerListeners()

        logger.info("Cleaning MsgUtils...")
        MsgUtil.loadTransactionMessages()
        MsgUtil.clean()

        // 経済プラグインが登録する猶予として 1 tick 遅らせる（ServiceRegisterEvent も監視している）
        Util.debugLog("Loading economy system...")
        Bukkit.getGlobalRegionScheduler().runDelayed(this, {
            loadEcon()
            EconomySetupListener(this).register()
        }, 1)
        Util.debugLog("Registering watchers...")
        calendarWatcher = CalendarWatcher(this)
        if (logWatcher != null) {
            // 再読み込みで差し替わることがあるので毎回フィールドを読む
            timerTaskList.add(Bukkit.getAsyncScheduler().runAtFixedRate(this, { logWatcher?.run() }, 500, 500, TimeUnit.MILLISECONDS))
            logger.info("Log actions is enabled, actions will log in the qs.log file!")
        }
        if (config.getBoolean("shop.ongoing-fee.enable")) {
            val watcher = OngoingFeeWatcher(this)
            ongoingFeeWatcher = watcher
            // 課金処理は各ショップの所有リージョンへ振り分けられる
            timerTaskList.add(
                Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    this, { watcher.run() }, 1, config.getInt("shop.ongoing-fee.ticks").coerceAtLeast(1).toLong()
                )
            )
            logger.info("Ongoing fee feature is enabled.")
        }
        integrationManager.searchAndRegisterPlugins()
        integrationManager.callIntegrationsLoad(IntegrateStage.onEnableAfter)
        if (loaded) {
            server.pluginManager.callEvent(QSConfigurationReloadEvent(this))
        } else {
            loaded = true
        }
        calendarWatcher.start()
        shopPurger = ShopPurger(this)
        if (config.getBoolean("purge.at-server-startup")) {
            shopPurger.purge()
        }
        // オフラインプレイヤーが多い場合は名前と UUID の対応を非同期でキャッシュする
        val offlinePlayers = server.offlinePlayers
        if (offlinePlayers.size > 2000) {
            Bukkit.getAsyncScheduler().runNow(this) { PlayerFinder.doLargeOfflineCachingWork(this, offlinePlayers) }
        }
        Util.debugLog("Now using display-type: " + AbstractDisplayItem.getNowUsing().name)
        logger.info("QuickShop Loaded! " + enableTimer.stopAndGetTimePassed() + " ms.")
    }

    /** config.yml の limits セクションを読む */
    private fun loadLimits() {
        val limitCfg = YamlConfiguration.loadConfiguration(File(dataFolder, "config.yml")).getConfigurationSection("limits") ?: return
        limit = limitCfg.getBoolean("use", false)
        val ranks = limitCfg.getConfigurationSection("ranks") ?: return
        for (key in ranks.getKeys(true)) {
            shopLimits[key] = ranks.getInt(key)
        }
    }

    private fun registerListeners() {
        BlockListener(this, shopCache).register()
        // 対応範囲（1.20 以降）では常に SignChangeEvent の処理を使う
        SignListener(this, shopCache).register()
        PlayerListener(this).register()
        WorldListener(this).register()
        ChatListener(this).register()
        ChunkListener(this).register()
        ShopProtectionListener(this, shopCache).register()
        PluginListener(this).register()
        InternalListener(this).register()

        if (display && AbstractDisplayItem.getNowUsing() != DisplayType.VIRTUALITEM) {
            scheduleDisplayCheck()
            DisplayProtectionListener(this, shopCache).register()
            if (Bukkit.getPluginManager().getPlugin("ClearLag") != null) {
                ClearLaggListener(this).register()
            }
        }
        if (config.getBoolean("shop.lock")) {
            LockListener(this, shopCache).register()
        }
    }

    /** 実アイテム表示の定期確認。確認そのものは各ショップの所有リージョンで行う */
    private fun scheduleDisplayCheck() {
        val period = displayItemCheckTicks
        if (period <= 0) {
            if (period != 0) {
                logger.severe("Shop.display-items-check-ticks is invalid! Pick a number > 3000")
            } else {
                logger.severe("Shop.display-items-check-ticks is zero, display check is disabled")
            }
            return
        }
        if (config.getInt("shop.display-items-check-ticks") < 3000) {
            logger.severe("Shop.display-items-check-ticks is too low! It may cause HUGE lag! Pick a number > 3000")
        }
        logger.info("Registering DisplayCheck task....")
        // 所有リージョンが遅れていて前回の確認がまだ実行されていないショップには積み増さない。
        // 予約した tick を記録し、2 周期経っても実行されなければ（リージョンが消えた等）予約し直す
        val pendingChecks = ConcurrentHashMap<Shop, Long>()
        val periodNanos = TimeUnit.MILLISECONDS.toNanos(period * 50L)
        timerTaskList.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(this, {
            if (!isEnabled) return@runAtFixedRate
            val now = System.nanoTime()
            for (shop in shopManagerImpl.loadedShops) {
                // 走査中に削除・アンロードされることがある
                if (shop.isDeleted || !shop.isLoaded) {
                    continue
                }
                val location = shop.location
                if (!location.isWorldLoaded) {
                    continue
                }
                val scheduledAt = pendingChecks[shop]
                if (scheduledAt != null && now - scheduledAt < periodNanos * 2) {
                    continue
                }
                pendingChecks[shop] = now
                Bukkit.getRegionScheduler().run(this, location) {
                    pendingChecks.remove(shop)
                    if (isEnabled && shop.isLoaded && !shop.isDeleted) {
                        shop.checkDisplay()
                    }
                }
            }
            // アンロード・削除済みのショップの記録を残さない
            pendingChecks.keys.removeIf { it.isDeleted || !it.isLoaded }
        }, 1L, period.toLong()))
    }

    private fun loadItemMatcher() {
        val defaultMatcher: ItemMatcher = when (config.getInt("matcher.work-type")) {
            1 -> BukkitItemMatcherImpl(this)
            else -> QuickShopItemMatcherImpl(this)
        }
        itemMatcherImpl = ServiceInjector.getItemMatcher(defaultMatcher)
    }

    /**
     * データベースを用意する。
     *
     * @return 成功したら true
     */
    private fun setupDatabase(): Boolean {
        logger.info("Setting up database...")
        try {
            val dbCfg = requireNotNull(config.getConfigurationSection("database")) { "The database section is missing from config.yml" }
            val dbCore: AbstractDatabaseCore = if (dbCfg.getBoolean("mysql")) {
                // MySQL はデータベースを事前に作成しておく必要がある
                val prefix = dbCfg.getString("prefix").takeUnless { it == null || it == "none" } ?: ""
                // 後方互換のため
                dbPrefix = prefix
                val options = HashMap<String, String>()
                for (option in dbCfg.getStringList("mysql-connect-options")) {
                    val parts = option.split("=", limit = 2)
                    if (parts.size == 2) {
                        options[parts[0]] = parts[1]
                    }
                }
                MySQLCore(
                    this,
                    requireNotNull(dbCfg.getString("host")) { "MySQL host can't be null" },
                    requireNotNull(dbCfg.getString("user")) { "MySQL username can't be null" },
                    requireNotNull(dbCfg.getString("password")) { "MySQL password can't be null" },
                    requireNotNull(dbCfg.getString("database")) { "MySQL database name can't be null" },
                    requireNotNull(dbCfg.getString("port")) { "MySQL port can't be null" },
                    prefix,
                    dbCfg.getBoolean("usessl"),
                    options
                )
            } else {
                // SQLite はファイルを自動で作成する
                SQLiteCore(this, File(dataFolder, "shops.db"))
            }
            databaseManager = DatabaseManager(this, ServiceInjector.getDatabaseCore(dbCore))
            // スキーマを最新にする
            databaseHelperImpl = SimpleDatabaseHelper(this, databaseManager)
        } catch (e: DatabaseManager.ConnectionException) {
            logger.log(Level.SEVERE, "Error when connecting to the database", e)
            bootError = BuiltInSolution.databaseError()
            return false
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Error when setup database", e)
            bootError = BuiltInSolution.databaseError()
            return false
        }
        return true
    }

    /**
     * 旧バージョンの設定を順に移行する。各段階は「現在のバージョンが from のときだけ実行し、
     * from + 1 へ進める」もので、旧形式の設定ファイルを読み込めるよう段階は省略しない。
     */
    @Throws(IOException::class)
    private fun updateConfig(selectedVersion: Int) {
        val c = config
        var version = selectedVersion
        fun step(from: Int, migrate: () -> Unit) {
            if (version != from) return
            migrate()
            version = from + 1
            c.set("config-version", version)
        }

        val serverUUID = c.getString("server-uuid")
        if (serverUUID.isNullOrEmpty()) {
            c.set("server-uuid", UUID.randomUUID().toString())
        }
        // 削除済みの設定（REMOVED_KEYS）は移行段階でも書き込まない
        step(1) {}
        step(2) {
            c.set("protect.minecart", true)
            c.set("protect.entity", true)
            c.set("protect.redstone", true)
            c.set("protect.structuregrow", true)
            c.set("protect.explode", true)
            c.set("protect.hopper", true)
        }
        step(3) { c.set("shop.alternate-currency-symbol", '$') }
        step(4) {}
        step(5) {}
        step(6) { c.set("shop.sneak-to-control", false) }
        step(7) { c.set("database.prefix", "none") }
        step(8) {
            c.set("limits.old-algorithm", false)
            c.set("plugin.ProtocolLib", false)
            c.set("shop.ignore-unlimited", false)
        }
        step(9) { c.set("shop.enable-enderchest", true) }
        step(10) { c.set("shop.pay-player-from-unlimited-shop-owner", null) }
        step(11) {
            c.set("shop.enable-enderchest", null)
            c.set("plugin.OpenInv", true)
            c.set("shop-blocks", c.getStringList("shop-blocks").apply { add("ENDER_CHEST") })
        }
        step(12) {
            c.set("plugin.ProtocolLib", null)
            c.set("plugin.BKCommonLib", null)
            c.set("database.use-varchar", null)
            c.set("database.reconnect", null)
            c.set("display-items-check-ticks", 1200)
            c.set("shop.bypass-owner-check", null)
        }
        step(13) {}
        step(14) {
            c.set("plugin.AreaShop", null)
            c.set("shop.special-region-only", null)
        }
        step(15) {
            c.set("ongoingfee", null)
            c.set("shop.display-item-show-name", false)
            c.set("shop.auto-fetch-shop-messages", true)
        }
        step(16) {}
        step(17) {
            c.set("ignore-cancel-chat-event", false)
            c.set("float", null)
        }
        step(18) { c.set("shop.disable-vault-format", false) }
        step(19) { c.set("shop.allow-shop-without-space-for-sign", true) }
        step(20) { c.set("shop.maximum-price", -1) }
        step(21) { c.set("shop.sign-material", "OAK_WALL_SIGN") }
        step(22) { c.set("include-offlineplayer-list", "false") }
        step(23) {
            c.set("lockette.enable", null)
            c.set("lockette.item", null)
            c.set("lockette.lore", null)
            c.set("lockette.displayname", null)
            c.set("float", null)
            c.set("shop.blacklist-world", arrayListOf("disabled_world_name"))
        }
        step(24) {}
        step(25) {
            val language = c.getString("language")
            if (language.isNullOrEmpty() || language == "default") {
                c.set("language", "en")
            }
        }
        step(26) { c.set("database.usessl", false) }
        step(27) {
            c.set("queue.enable", true)
            c.set("queue.shops-per-tick", 20)
        }
        step(28) { c.set("database.queue", true) }
        step(29) {
            c.set("plugin.Multiverse-Core", null)
            c.set("shop.protection-checking", true)
        }
        step(30) {}
        step(31) { c.set("shop.display-type", 0) }
        step(32) {
            c.set("effect.sound.ontabcomplete", true)
            c.set("effect.sound.oncommand", true)
            c.set("effect.sound.ononclick", true)
        }
        step(33) {
            c.set("matcher.item.damage", true)
            c.set("matcher.item.displayname", true)
            c.set("matcher.item.lores", true)
            c.set("matcher.item.enchs", true)
            c.set("matcher.item.potions", true)
            c.set("matcher.item.attributes", true)
            c.set("matcher.item.itemflags", true)
            c.set("matcher.item.custommodeldata", true)
        }
        step(34) {
            if (c.getInt("shop.display-items-check-ticks") == 1200) {
                c.set("shop.display-items-check-ticks", 6000)
            }
        }
        step(35) { c.set("queue", null) }
        step(36) { c.set("economy-type", 0) }
        step(37) { c.set("shop.ignore-cancel-chat-event", true) }
        step(38) {
            c.set("protect.inventorymove", true)
            c.set("protect.spread", true)
            c.set("protect.fromto", true)
            c.set("protect.minecart", null)
            c.set("protect.hopper", null)
        }
        step(39) { c.set("update-sign-when-inventory-moving", true) }
        step(40) { c.set("allow-economy-loan", false) }
        step(41) { c.set("send-display-item-protection-alert", true) }
        step(42) {}
        step(43) {}
        step(44) { c.set("matcher.item.repaircost", false) }
        step(45) { c.set("shop.display-item-use-name", true) }
        step(46) {}
        step(47) {}
        step(48) {
            c.set("permission-type", null)
            c.set("shop.use-protection-checking-filter", null)
            c.set("shop.protection-checking-filter", null)
        }
        if (version == 49 || version == 50) {
            c.set("shop.enchance-display-protect", false)
            c.set("shop.enchance-shop-protect", false)
            c.set("protect", null)
            version = 51
            c.set("config-version", version)
        }
        if (version < 60) {
            version = 60
            c.set("config-version", version)
        }
        step(60) {
            c.set("shop.strict-matches-check", null)
            c.set("shop.display-auto-despawn", true)
            c.set("shop.display-despawn-range", 10)
            c.set("shop.display-check-time", 10)
        }
        step(61) {
            c.set("shop.word-for-sell-all-items", "all")
            c.set("plugin.PlaceHolderAPI", true)
        }
        step(62) {
            c.set("shop.display-auto-despawn", false)
            c.set("shop.word-for-trade-all-items", c.getString("shop.word-for-sell-all-items"))
        }
        step(63) {
            c.set("shop.ongoing-fee.enable", false)
            c.set("shop.ongoing-fee.ticks", 42000)
            c.set("shop.ongoing-fee.cost-per-shop", 2)
            c.set("shop.ongoing-fee.ignore-unlimited", true)
        }
        step(64) { c.set("shop.allow-free-shop", false) }
        step(65) { c.set("shop.minimum-price", 0.01) }
        step(66) {
            c.set("use-decimal-format", false)
            c.set("decimal-format", "#,###.##")
            c.set("shop.show-owner-uuid-in-controlpanel-if-op", false)
        }
        step(67) {
            c.set("disable-debuglogger", false)
            c.set("matcher.use-bukkit-matcher", null)
        }
        step(68) { c.set("shop.blacklist-lores", arrayListOf("SoulBound")) }
        step(69) { c.set("shop.display-item-use-name", false) }
        step(70) {
            c.set("cachingpool.enable", false)
            c.set("cachingpool.maxsize", 100000000)
        }
        step(71) {
            if (c.getString("language") == "en") {
                c.set("language", "en-US")
            }
        }
        step(72) {
            c.set("use-decimal-format", c.getBoolean("use-deciaml-format"))
            c.set("use-deciaml-format", null)
            c.set("shop.force-load-downgrade-items.enable", false)
            c.set("shop.force-load-downgrade-items.method", 0)
        }
        step(73) {
            c.set("mixedeconomy.deposit", "eco give {0} {1}")
            c.set("mixedeconomy.withdraw", "eco take {0} {1}")
        }
        step(74) {
            var langUtilsLanguage = c.getString("langutils-language", "en_us")
            c.set("langutils-language", null)
            if (langUtilsLanguage == "en_us") {
                langUtilsLanguage = "default"
            }
            c.set("game-language", langUtilsLanguage)
            c.set("maximum-digits-in-price", -1)
        }
        step(75) {
            c.set("langutils-language", null)
            if (c.get("game-language") == null) {
                c.set("game-language", "default")
            }
        }
        step(76) {
            c.set("send-shop-protection-alert", false)
            c.set("send-display-item-protection-alert", false)
            c.set("shop.use-fast-shop-search-algorithm", false)
        }
        step(77) {
            c.set("integration.towny.enable", false)
            c.set("integration.towny.create", arrayOf("SHOPTYPE", "MODIFY"))
            c.set("integration.towny.trade", arrayOf<String>())
            c.set("integration.worldguard.enable", false)
            c.set("integration.worldguard.create", arrayOf("FLAG", "CHEST_ACCESS"))
            c.set("integration.worldguard.trade", arrayOf<String>())
            c.set("integration.plotsquared.enable", false)
            c.set("integration.residence.enable", false)
            c.set("integration.residence.create", arrayOf("FLAG", "interact", "use"))
            c.set("integration.residence.trade", arrayOf<String>())

            c.set("integration.factions.enable", false)
            c.set("integration.factions.create.flag", arrayOf<String>())
            c.set("integration.factions.trade.flag", arrayOf<String>())
            c.set("integration.factions.create.require.open", false)
            c.set("integration.factions.create.require.normal", true)
            c.set("integration.factions.create.require.wilderness", false)
            c.set("integration.factions.create.require.peaceful", true)
            c.set("integration.factions.create.require.permanent", false)
            c.set("integration.factions.create.require.safezone", false)
            c.set("integration.factions.create.require.own", false)
            c.set("integration.factions.create.require.warzone", false)
            c.set("integration.factions.trade.require.open", false)
            c.set("integration.factions.trade.require.normal", true)
            c.set("integration.factions.trade.require.wilderness", false)
            c.set("integration.factions.trade.require.peaceful", false)
            c.set("integration.factions.trade.require.permanent", false)
            c.set("integration.factions.trade.require.safezone", false)
            c.set("integration.factions.trade.require.own", false)
            c.set("integration.factions.trade.require.warzone", false)
            c.set("anonymous-metrics", null)
            c.set("shop.ongoing-fee.async", true)
        }
        step(78) { c.set("shop.display-type-specifics", null) }
        step(79) { c.set("matcher.item.books", true) }
        step(80) { c.set("shop.use-fast-shop-search-algorithm", true) }
        step(81) {}
        step(82) { c.set("matcher.item.banner", true) }
        step(83) {
            c.set("matcher.item.banner", true)
            c.set("protect.explode", true)
        }
        step(84) { c.set("disable-debuglogger", null) }
        step(85) {}
        step(86) { c.set("shop.use-fast-shop-search-algorithm", true) }
        step(87) {
            c.set("plugin.BlockHub.enable", true)
            c.set("plugin.BlockHub.only", false)
            if (Bukkit.getPluginManager().isPluginEnabled("packetevents")) {
                c.set("shop.display-type", 2)
            }
        }
        step(88) { c.set("respect-item-flag", true) }
        step(89) { c.set("use-caching", true) }
        step(90) { c.set("protect.hopper", true) }
        step(91) { c.set("database.queue-commit-interval", 2) }
        step(92) {
            c.set("send-display-item-protection-alert", false)
            c.set("send-shop-protection-alert", false)
            c.set("disable-creative-mode-trading", false)
            c.set("disable-super-tool", false)
            c.set("allow-owner-break-shop-sign", false)
            c.set("matcher.item.skull", true)
            c.set("matcher.item.firework", true)
            c.set("matcher.item.map", true)
            c.set("matcher.item.leatherArmor", true)
            c.set("matcher.item.fishBucket", true)
            c.set("matcher.item.suspiciousStew", true)
            c.set("matcher.item.shulkerBox", true)
        }
        step(93) {
            c.set("disable-creative-mode-trading", null)
            c.set("disable-super-tool", null)
            c.set("allow-owner-break-shop-sign", null)
            c.set("shop.disable-creative-mode-trading", true)
            c.set("shop.disable-super-tool", true)
            c.set("shop.allow-owner-break-shop-sign", false)
        }
        step(94) {
            if (c.get("price-restriction") != null) {
                c.set("shop.price-restriction", c.getStringList("price-restriction"))
                c.set("price-restriction", null)
            } else {
                c.set("shop.price-restriction", ArrayList<String>(0))
            }
            c.set("enable-log4j", null)
        }
        step(95) {
            c.set("shop.allow-stacks", false)
            c.set("shop.display-allow-stacks", false)
            c.set("custom-item-stacksize", ArrayList<String>(0))
        }
        step(96) { c.set("shop.deny-non-shop-items-to-shop-container", false) }
        step(97) { c.set("shop.disable-quick-create", false) }
        step(98) {}
        step(99) { c.set("shop.currency-symbol-on-right", false) }
        step(100) { c.set("integration.towny.ignore-disabled-worlds", false) }
        step(101) {
            c.set("matcher.work-type", 1)
            c.set("work-type", null)
            c.set("plugin.LWC", true)
        }
        step(102) { c.set("protect.entity", true) }
        step(103) {
            c.set("integration.worldguard.whitelist-mode", false)
            c.set("integration.factions.whitelist-mode", true)
            c.set("integration.plotsquared.whitelist-mode", true)
            c.set("integration.residence.whitelist-mode", true)
        }
        step(104) { c.set("cachingpool", null) }
        step(105) {
            c.set("shop.interact.sneak-to-create", c.getBoolean("shop.sneak-to-create"))
            c.set("shop.sneak-to-create", null)
            c.set("shop.interact.sneak-to-trade", c.getBoolean("shop.sneak-to-trade"))
            c.set("shop.sneak-to-trade", null)
            c.set("shop.interact.sneak-to-control", c.getBoolean("shop.sneak-to-control"))
            c.set("shop.sneak-to-control", null)
        }
        step(106) { c.set("shop.use-enchantment-for-enchanted-book", false) }
        step(107) {
            c.set("integration.lands.enable", false)
            c.set("integration.lands.whitelist-mode", false)
            c.set("integration.lands.ignore-disabled-worlds", true)
        }
        step(108) {}
        step(109) { c.set("shop.protection-checking-blacklist", listOf("disabled_world")) }
        step(110) { c.set("integration.worldguard.any-owner", true) }
        step(111) {
            c.set("logging.enable", c.getBoolean("log-actions"))
            c.set("logging.log-actions", c.getBoolean("log-actions"))
            c.set("logging.log-balance", true)
            c.set("logging.file-size", 10)
            c.set("debug.disable-debuglogger", false)
            c.set("trying-fix-banlance-insuffient", false)
            c.set("log-actions", null)
        }
        step(112) { c.set("integration.lands.delete-on-lose-permission", false) }
        step(113) { c.set("config-damaged", false) }
        step(114) {
            c.set("shop.interact.interact-mode", if (c.getBoolean("shop.interact.switch-mode")) 0 else 1)
            c.set("shop.interact.switch-mode", null)
        }
        step(115) {
            c.set("integration.griefprevention.enable", false)
            c.set("integration.griefprevention.whitelist-mode", false)
            c.set("integration.griefprevention.create", emptyList<String>())
            c.set("integration.griefprevention.trade", emptyList<String>())
        }
        step(116) {
            c.set("shop.sending-stock-message-to-staffs", false)
            c.set("integration.towny.delete-shop-on-resident-leave", false)
        }
        step(117) {
            c.set("shop.finding.distance", c.getInt("shop.find-distance"))
            c.set("shop.finding.limit", 10)
            c.set("shop.find-distance", null)
        }
        step(118) { c.set("shop.finding.oldLogic", false) }
        step(119) {
            c.set("debug.adventure", false)
            c.set("shop.finding.all", false)
        }
        step(120) { c.set("shop.finding.exclude-out-of-stock", false) }
        step(121) {
            c.set("shop.protection-checking-handler", 0)
            c.set("shop.protection-checking-listener-blacklist", listOf("ignored_listener"))
        }
        step(122) {
            c.set("currency", "")
            c.set("shop.alternate-currency-symbol-list", listOf("CNY;¥", "USD;$"))
        }
        step(123) {
            c.set("integration.fabledskyblock.enable", false)
            c.set("integration.fabledskyblock.whitelist-mode", false)
        }
        step(124) { c.set("plugin.BKCommonLib", true) }
        step(125) {
            c.set("integration.superiorskyblock.enable", false)
            c.set("integration.superiorskyblock.owner-create-only", false)
            c.set("integration.superiorskyblock.delete-shop-on-member-leave", true)
            c.set("shop.interact.swap-click-behavior", false)
        }
        step(126) { c.set("debug.delete-corrupt-shops", false) }
        step(127) {
            c.set("integration.plotsquared.delete-when-user-untrusted", true)
            c.set("integration.towny.delete-shop-on-plot-clear", true)
        }
        step(128) {
            c.set("shop.force-use-item-original-name", false)
            c.set("integration.griefprevention.delete-on-untrusted", false)
        }
        step(129) { c.set("shop.use-global-virtual-item-queue", false) }
        step(130) { c.set("plugin.WorldEdit", true) }
        step(131) {
            c.set("custom-commands", listOf("shop", "chestshop", "cshop"))
            c.set("unlimited-shop-owner-change", false)
            c.set("unlimited-shop-owner-change-account", "quickshop")
        }
        step(132) {
            c.set("shop.sign-glowing", false)
            c.set("shop.sign-dye-color", "null")
            c.set("unlimited-shop-owner-change-account", "quickshop")
        }
        step(133) {
            c.set("integration.griefprevention.delete-on-unclaim", false)
            c.set("integration.griefprevention.delete-on-claim-expired", false)
        }
        step(134) { c.set("integration.griefprevention.delete-on-claim-resized", false) }
        step(135) { c.set("integration.advancedregionmarket.enable", true) }
        step(136) { c.set("shop.use-global-virtual-item-queue", null) }
        step(137) {
            c.set("integration.griefprevention.create", null)
            c.set("integration.griefprevention.create", "INVENTORY")

            c.set("integration.griefprevention.trade", null)
            c.set("integration.griefprevention.trade", emptyList<String>())

            val oldValueUntrusted = c.getBoolean("integration.griefprevention.delete-on-untrusted", false)
            c.set("integration.griefprevention.delete-on-untrusted", null)
            c.set("integration.griefprevention.delete-on-claim-trust-changed", oldValueUntrusted)

            val oldValueUnclaim = c.getBoolean("integration.griefprevention.delete-on-unclaim", false)
            c.set("integration.griefprevention.delete-on-unclaim", null)
            c.set("integration.griefprevention.delete-on-claim-unclaimed", oldValueUnclaim)

            c.set("integration.griefprevention.delete-on-subclaim-created", false)
        }
        step(138) { c.set("integration.towny.whitelist-mode", true) }
        step(139) {
            c.set("integration.iridiumskyblock.enable", false)
            c.set("integration.iridiumskyblock.owner-create-only", false)
        }
        step(140) { c.set("integration.towny.delete-shop-on-plot-destroy", true) }
        step(141) {
            c.set("disabled-languages", listOf("disable_here"))
            c.set("mojangapi-mirror", 0)
            c.set("purge.enabled", false)
            c.set("purge.days", 60)
            c.set("purge.banned", true)
            c.set("purge.skip-op", true)
            c.set("purge.return-create-fee", true)
            c.set("shop.use-fast-shop-search-algorithm", null)
        }
        step(142) {
            c.set("disabled-languages", null)
            c.set("enabled-languages", listOf("*"))
        }
        step(143) {}
        // 更新時は有効にする（新規導入時は既定の設定で無効）
        step(144) { c.set("legacy-updater.shop-sign", true) }
        step(145) { c.set("logger.location", 0) }
        step(146) { c.set("language", null) }
        step(147) { c.set("plugin.BKCommonLib", null) }
        step(148) { c.set("integration.worldguard.respect-global-region", false) }
        step(149) {
            // 欠けていた sign-dye-color を補う
            if (!c.isSet("shop.sign-dye-color")) {
                c.set("shop.sign-dye-color", "")
            }
        }
        step(150) {
            c.set("purge.at-server-startup", true)
            c.set("purge.backup", true)
        }
        step(151) { c.set("shop.protection-checking-handler", null) }
        step(152) { c.set("shop.shop.use-effect-for-potion-item", false) }
        step(153) {
            c.set("shop.use-effect-for-potion-item", c.getBoolean("shop.shop.use-effect-for-potion-item", false))
            c.set("shop.shop.use-effect-for-potion-item", null)
        }
        step(154) { c.set("integration.fabledskyblock.create", listOf("MEMBER", "OWNER", "OPERATOR")) }
        step(155) { c.set("shop.cost-goto-tax-account", false) }
        step(156) { c.set("integration.worldguard.whitelist-worlds", listOf("*")) }
        step(157) { c.set("shop.refund-from-tax-account-as-much-as-possible", false) }
        step(158) {
            c.set("integration.lands.delete-on-land-deleted", false)
            c.set("integration.lands.delete-on-land-expired", false)
        }
        step(159) {
            c.set("integration.superiorskyblock.whitelist-mode", true)
            c.set("integration.superiorskyblock.create-privilege-needs-list", ArrayList<String>())
            c.set("integration.superiorskyblock.trade-privilege-needs-list", ArrayList<String>())
        }
        step(160) { c.set("shop.create-needs-select-type", false) }
        step(161) { c.set("database.mysql-connect-options", arrayListOf("autoReconnect=true", "useUnicode=true", "characterEncoding=utf8")) }
        step(162) { c.set("include-offlineplayer-for-command", false) }
        step(163) {
            c.set("matcher.match-shop-item-id", c.getBoolean("plugin.NBTAPI"))
            c.set("plugin.NBTAPI", null)
        }
        // 壊れていた maximum-digits-in-price を移す
        if (c.isSet("maximum-digits-in-price")) {
            val maximumDigitsInPrice = c.getInt("maximum-digits-in-price", -1)
            val maximumDigitsInPriceNew = c.getInt("shop.maximum-digits-in-price", -1)
            if (maximumDigitsInPrice != -1 && maximumDigitsInPriceNew == -1) {
                c.set("shop.maximum-digits-in-price", maximumDigitsInPrice)
            }
            c.set("maximum-digits-in-price", null)
        }
        if (c.isSet("shop.shop")) {
            c.set("shop.shop", null)
        }
        // どこからも読まれなくなった設定を取り除く
        for (key in REMOVED_KEYS) {
            if (c.isSet(key)) {
                c.set(key, null)
            }
        }
        InputStreamReader(requireNotNull(getResource("config.yml")).buffered(), StandardCharsets.UTF_8).use { builtInConfigReader ->
            if (ConfigurationFixer(this, File(dataFolder, "config.yml"), config, YamlConfiguration.loadConfiguration(builtInConfigReader)).fix()) {
                reloadConfiguration()
            }
        }

        // コメントはいったん消し、同梱の config.yml から付け直す
        val section = config
        for (key in section.getKeys(true)) {
            section.setComments(key, emptyList())
            section.setInlineComments(key, emptyList())
        }

        saveConfiguration()
        reloadConfiguration()

        requireNotNull(getResource("config.yml")).use { inputStream ->
            ConfigCommentUpdater(this, inputStream, File(dataFolder, "config.yml")).updateComment()
        }

        // 古い例示用設定ファイルを消す
        Files.deleteIfExists(File(dataFolder, "example.config.yml").toPath())
        Files.deleteIfExists(File(dataFolder, "example-configuration.txt").toPath())
        Files.deleteIfExists(File(dataFolder, "example-configuration.yml").toPath())

        try {
            val messages = File(dataFolder, "messages.json")
            val outdated = File(dataFolder, "messages.json.outdated")
            if (messages.exists()) {
                Files.move(messages.toPath(), outdated.toPath())
            }
            if (outdated.exists()) {
                Files.write(
                    File(dataFolder, "about-messages.json.outdated.txt").toPath(),
                    listOf("Please read v4 migrate guide there, after migration you can delete messages.json.outdated and this file: https://github.com/PotatoCraft-Studio/QuickShop-Reremake/wiki/Migrate:-v4-to-v5")
                )
            }
        } catch (_: Exception) {
        }
    }

    /**
     * プラグインを停止状態にする。
     *
     * @param bootError           原因
     * @param unregisterListeners リスナーをすべて解除するか
     */
    fun setupBootError(bootError: BootError?, unregisterListeners: Boolean) {
        this.bootError = bootError
        if (unregisterListeners) {
            HandlerList.unregisterAll(this)
        }
        Bukkit.getGlobalRegionScheduler().cancelTasks(this)
        Bukkit.getAsyncScheduler().cancelTasks(this)
    }

    fun registerCustomCommands() {
        val quickShopCommand = getCommand("qs")
        if (quickShopCommand == null) {
            logger.warning("Failed to get QuickShop PluginCommand instance.")
            return
        }
        val commands = Bukkit.getCommandMap().knownCommands
        for (name in config.getStringList("custom-commands")) {
            val alias = name.trim().lowercase(Locale.ROOT)
            if (alias.isEmpty() || alias.any { it.isWhitespace() }) {
                logger.warning("Ignoring invalid QuickShop command alias: $name")
                continue
            }
            val existing = commands.putIfAbsent(alias, quickShopCommand)
            if (existing != null && existing !== quickShopCommand) {
                logger.warning("QuickShop command alias is already in use: $alias")
            }
        }
        // コマンド一覧の再送は各プレイヤーの所有スレッドで行う
        for (player in Bukkit.getOnlinePlayers()) {
            player.scheduler.run(this, { player.updateCommands() }, null)
        }
        Util.debugLog("Command alias successfully registered.")
    }

    fun text(): TextManager = textManagerImpl

    override val compatibilityManager: CompatibilityManager
        get() = compatibilityTool

    override val shopManager: ShopManager
        get() = shopManagerImpl

    override val isAllowStack: Boolean
        get() = allowStack

    override val isDisplayEnabled: Boolean
        get() = display

    override val isLimit: Boolean
        get() = limit

    override val limits: MutableMap<String, Int>
        get() = shopLimits

    override val databaseHelper: DatabaseHelper
        get() = databaseHelperImpl

    override val textManager: TextManager
        get() = textManagerImpl

    override val itemMatcher: ItemMatcher
        get() = itemMatcherImpl

    override val isPriceChangeRequiresFee: Boolean
        get() = priceChangeRequiresFee

    override val commandManager: CommandManager
        get() = commandManagerImpl

    override val gameVersion: GameVersion by lazy { GameVersion.get(Bukkit.getMinecraftVersion()) }

    companion object {
        /**
         * どこからも読まれなくなった設定キー。
         * 上流専用機能（テレメトリ・自動アップデーター・エラー報告）と、選択肢が一つしか残っていないチャット方式・未実装のサーバー種別、
         * 読み込む処理が無いまま設定ファイルにだけ残っていた項目。
         */
        private val REMOVED_KEYS = listOf(
            "disabled-metrics", "anonymous-metrics", "updater", "auto-report-errors", "chat-type", "server-platform",
            "force-bukkit-chat-handler", "shop.remove-protection-trigger", "shop.max-shops-checks-in-once",
            "database.auto-fix-encoding-issue-in-database", "lockette.enable", "plugin.Multiverse-Core", "debug.shop-deletion"
        )

        /** 再読み込みでは切り替えられず、再起動で反映される設定（接続・経済・連携の登録・定期タスクの登録） */
        private val RESTART_REQUIRED_KEYS = listOf(
            "database", "economy-type", "plugin", "integration", "shop.ongoing-fee.enable", "shop.ongoing-fee.ticks",
            "shop.display-items-check-ticks", "shop.display-auto-despawn"
        )

        /** 現在有効な QuickShop のインスタンス */
        private var pluginInstance: QuickShop? = null

        /** 権限の確認に使うマネージャー */
        private lateinit var permissionManagerInstance: PermissionManager
        private var loaded = false

        /**
         * 現在有効な QuickShop のインスタンス。
         * 必要な場合以外はコンストラクタなどで受け取ったインスタンスを使うこと。
         */
        @JvmStatic
        fun getInstance(): QuickShop = checkNotNull(pluginInstance) { "QuickShop has not been loaded yet." }

        /**
         * QuickShop のバージョン。
         *
         * @return プラグインのバージョン
         */
        @JvmStatic
        fun getVersion(): String = getInstance().pluginMeta.version

        /**
         * 権限マネージャー。
         *
         * @return 権限マネージャー
         */
        @JvmStatic
        fun getPermissionManager(): PermissionManager = permissionManagerInstance

        /**
         * フォーク名。
         *
         * @return フォーク名
         */
        @JvmStatic
        fun getFork(): String = "Reremake"
    }
}
