/*
 * This file is a part of project QuickShop, the name is PermissionChecker.kt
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

import com.griefcraft.lwc.LWCPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.AbstractQSEvent
import org.maxgamer.quickshop.api.event.ProtectionCheckStatus
import org.maxgamer.quickshop.api.event.ShopProtectionCheckEvent
import org.maxgamer.quickshop.api.eventmanager.QuickEventManager
import org.maxgamer.quickshop.eventmanager.BukkitEventManager
import org.maxgamer.quickshop.eventmanager.QSEventManager
import org.maxgamer.quickshop.util.holder.Result as CheckResult
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable

/**
 * A helper to resolve issue around other plugins with BlockBreakEvent
 *
 * @author Ghost_chu and sandtechnology
 */
class PermissionChecker(private val plugin: QuickShop) : Reloadable {
    private var usePermissionChecker = false

    private lateinit var eventManager: QuickEventManager

    init {
        plugin.reloadManager.register(this)
        init()
    }

    private fun init() {
        usePermissionChecker = plugin.config.getBoolean("shop.protection-checking")
        val listenerBlacklist = plugin.config.getStringList("shop.protection-checking-blacklist")
        listenerBlacklist.removeIf { it.equals("ignored_listener", ignoreCase = true) } // Remove default demo rule
        eventManager = if (listenerBlacklist.isEmpty()) {
            BukkitEventManager()
        } else {
            plugin.logger.info("Loaded " + listenerBlacklist.size + " rules for listener blacklist.")
            QSEventManager(plugin)
        }
        plugin.logger.info("EventManager selected: " + eventManager.javaClass.simpleName)
    }

    internal fun unavailableFoliaProtection(): String? {
        if (!Util.isFolia()) return null
        val plugins = plugin.server.pluginManager
        if (plugin.config.getBoolean("plugin.LWC") && plugins.isPluginEnabled("LWC")) return "LWC"
        if (plugin.config.getBoolean("plugin.BlockHub.enable") && plugins.isPluginEnabled("BlocksHub")) return "BlocksHub"
        return null
    }

    /** プレイヤーを所有しないスレッドでは、Player を渡す保護 API や疑似イベントを実行しない。 */
    internal fun canBuildWithoutPlayer(location: Location): CheckResult {
        unavailableFoliaProtection()?.let { return CheckResult(it) }
        if (location.world.name in plugin.config.getStringList("shop.protection-checking-blacklist")) return CheckResult.SUCCESS
        if (plugin.lwcPlugin != null) return CheckResult("LWC")
        if (plugin.blocksHubPlugin != null) return CheckResult("BlocksHub")
        if (!usePermissionChecker) return CheckResult.SUCCESS
        val listeners = BlockBreakEvent.getHandlerList().registeredListeners +
            AbstractQSEvent.getHandlerList().registeredListeners
        val listener = listeners.firstOrNull { it.plugin !== plugin && it.plugin.isEnabled }
        return if (listener == null) CheckResult.SUCCESS else CheckResult(listener.plugin.name)
    }

    /**
     * Check player can build in target location
     *
     * @param player   Target player
     * @param location Target location
     * @return Result represent if you can build there
     */
    fun canBuild(player: Player, location: Location): CheckResult = canBuild(player, location.block)

    /**
     * Check player can build in target block
     *
     * @param player Target player
     * @param block  Target block
     * @return Result represent if you can build there
     */
    fun canBuild(player: Player, block: Block): CheckResult {
        unavailableFoliaProtection()?.let { return CheckResult(it) }
        if (block.world.name in plugin.config.getStringList("shop.protection-checking-blacklist")) {
            Util.debugLog("Skipping protection checking in world " + block.world.name + " causing it in blacklist.")
            return CheckResult.SUCCESS
        }

        val lwcPlugin = plugin.lwcPlugin
        if (lwcPlugin != null) {
            // 判定できない（例外・API の解決失敗）場合は保護されていない扱いにせず拒否する
            val denied = try {
                val protection = (lwcPlugin as LWCPlugin).lwc?.findProtection(block.location)
                protection != null && !protection.isOwner(player)
            } catch (failure: RuntimeException) {
                plugin.logger.log(java.util.logging.Level.WARNING, "The LWC protection check failed; denying access.", failure)
                true
            } catch (failure: LinkageError) {
                plugin.logger.log(java.util.logging.Level.WARNING, "The LWC protection API is unavailable; denying access.", failure)
                true
            }
            if (denied) {
                Util.debugLog("LWC reporting player no permission to access this block.")
                return CheckResult("LWC")
            }
        }

        val blocksHubPlugin = plugin.blocksHubPlugin
        if (blocksHubPlugin != null) {
            val bhCanBuild = blocksHubAccess(blocksHubPlugin, player.uniqueId, block.world,
                block.x.toDouble(), block.y.toDouble(), block.z.toDouble())
            if (plugin.config.getBoolean("plugin.BlockHub.only")) {
                Util.debugLog("BlocksHub only mode response: $bhCanBuild")
                return if (bhCanBuild) CheckResult.SUCCESS else CheckResult("BlocksHub")
            }
            if (!bhCanBuild) {
                Util.debugLog("BlocksHub reporting player no permission to access this region.")
                return CheckResult("BlocksHub")
            }
        }
        if (!usePermissionChecker) {
            return CheckResult.SUCCESS
        }
        val isCanBuild = CheckResult()
        val beMainHand = FakeBlockBreakEvent(block, player, isCanBuild)
        // Call for event for protection check start
        eventManager.callEvent(ShopProtectionCheckEvent(block.location, player, ProtectionCheckStatus.BEGIN, beMainHand))
        beMainHand.isDropItems = false
        beMainHand.expToDrop = 0

        //register a listener to cancel test event
        val listener = object : Listener {
            @EventHandler(priority = EventPriority.HIGHEST)
            fun onTestEvent(event: BlockBreakEvent) {
                if (event != beMainHand) {
                    return
                }
                // Call for event for protection check end
                eventManager.callEvent(ShopProtectionCheckEvent(block.location, player, ProtectionCheckStatus.END, beMainHand))
                if (!event.isCancelled) {
                    //Ensure this test will no be logged by some plugin
                    beMainHand.isCancelled = true
                    isCanBuild.setResult(true)
                }
                HandlerList.unregisterAll(this)
            }
        }
        Bukkit.getPluginManager().registerEvents(listener, plugin)
        val compatibilityManager = plugin.compatibilityManager
        compatibilityManager.toggleProtectionListeners(false, player)
        try {
            eventManager.callEvent(beMainHand)
        } finally {
            // 例外で検査用イベントが届かなかった場合もリスナーを残さず、保護リスナーを元に戻す
            compatibilityManager.toggleProtectionListeners(true, player)
            HandlerList.unregisterAll(listener)
        }
        return isCanBuild
    }

    open class FakeBlockBreakEvent(theBlock: Block, player: Player, private val isCanBuild: CheckResult) : BlockBreakEvent(theBlock, player) {
        override fun setCancelled(cancel: Boolean) {
            //tracking cancel plugin
            if (cancel && !isCancelled) {
                Util.debugLog("An plugin blocked the protection checking event! See this stacktrace:")
                val stackTrace = Thread.currentThread().stackTrace
                for (element in stackTrace) {
                    Util.debugLog(element.className + "." + element.methodName + "(" + element.lineNumber + ")")
                }
                isCanBuild.message = stackTrace[2].className
                val listeners = BlockBreakEvent.getHandlerList().registeredListeners
                outer@ for (element in stackTrace) {
                    for (listener in listeners) {
                        if (listener.listener.javaClass.name == element.className) {
                            isCanBuild.setResult(false)
                            isCanBuild.message = listener.plugin.name
                            isCanBuild.listener = listener.listener.javaClass.name
                            break@outer
                        }
                    }
                }
            }
            super.setCancelled(cancel)
        }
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

    /**
     * BlocksHub の公開 API `IBlocksHubApiProvider#getApi().hasAccess(UUID, String, double, double, double)` を呼ぶ。
     * BlocksHub は再配布条件の確認できる Maven 成果物が無いため、コンパイル時依存を持たず実行時に解決する。
     */
    private fun blocksHubAccess(provider: Any, player: java.util.UUID, world: org.bukkit.World, x: Double, y: Double, z: Double): Boolean =
        try {
            val loader = provider.javaClass.classLoader
            val providerType = Class.forName("org.primesoft.blockshub.IBlocksHubApiProvider", false, loader)
            val apiType = Class.forName("org.primesoft.blockshub.IBlocksHubApi", false, loader)
            val api = providerType.getMethod("getApi").invoke(provider)
                ?: throw IllegalStateException("BlocksHub did not provide its API")
            val playerType = java.util.UUID::class.java
            val coordinateType = Double::class.javaPrimitiveType
            try {
                val hasAccess = apiType.getMethod("hasAccess", playerType, String::class.java,
                    coordinateType, coordinateType, coordinateType)
                hasAccess.invoke(api, player, world.name, x, y, z) as Boolean
            } catch (_: NoSuchMethodException) {
                val hasAccess = apiType.getMethod("hasAccess", playerType, playerType,
                    coordinateType, coordinateType, coordinateType)
                hasAccess.invoke(api, player, world.uid, x, y, z) as Boolean
            }
        } catch (failure: ReflectiveOperationException) {
            // 判定できない場合は保護を迂回させない
            plugin.logger.log(java.util.logging.Level.WARNING, "Could not query BlocksHub; denying access.", failure)
            false
        } catch (failure: RuntimeException) {
            plugin.logger.log(java.util.logging.Level.WARNING, "Could not query BlocksHub; denying access.", failure)
            false
        } catch (failure: LinkageError) {
            plugin.logger.log(java.util.logging.Level.WARNING, "Incompatible BlocksHub API; denying access.", failure)
            false
        }
}
