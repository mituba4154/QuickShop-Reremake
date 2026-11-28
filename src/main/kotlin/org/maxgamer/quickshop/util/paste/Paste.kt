/*
 * This file is a part of project QuickShop, the name is Paste.kt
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

package org.maxgamer.quickshop.util.paste

import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyCore
import org.maxgamer.quickshop.api.economy.EconomyType
import org.maxgamer.quickshop.economy.Economy_Vault
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.lang.management.ManagementFactory
import java.sql.SQLException

/**
 * ローカル保存用の診断レポートを生成する。
 *
 * 設定ファイル・システムプロパティ・ショップの中身は載せない（DB パスワード等の機密を含み得るため）。
 * Folia ではスレッドの制約があるので生成を2段階に分ける:
 * 1. [captureServerState] — サーバー全体の状態を読むのでグローバルリージョン（Paper ではメインスレッド）で呼ぶ
 * 2. [countShopsInDatabase] と [genNewPaste] — DB 全件を走査するので非同期スレッドで呼ぶ
 */
class Paste(private val plugin: QuickShop) {

    /** グローバルリージョンで収集したサーバー状態 */
    class ServerState internal constructor(internal val report: String, internal val shopsInMemory: Int)

    fun captureServerState(): ServerState {
        val report = StringBuilder()
        report.append("###############################\n")
        report.append("QuickShop-").append(QuickShop.getFork()).append(" Paste Result\n")
        report.append("###############################\n")
        report.append("\n")
        val pluginManager = plugin.server.pluginManager
        if (pluginManager.getPlugin("ConsoleSpamFix") != null) {
            report.append("Warning: ConsoleSpamFix installed! Please disable it before reporting any errors!").append("\n")
        }
        report.append("\n")
        report.append(SEPARATOR)
        report.append("QuickShop:\n")
        val buildInfo = plugin.buildInfo
        report.append("\tVersion: ").append(QuickShop.getVersion()).append("\n")
        report.append("\tFork: ").append(QuickShop.getFork()).append("\n")
        report.append("\tBuild Number: ").append(buildInfo.buildId).append("\n")
        report.append("\tBuild Branch: ").append(buildInfo.gitBranch).append("\n")
        report.append("\tBuild Commit: ").append(buildInfo.gitCommit).append("\n")
        report.append("\tBuild URL: ").append(buildInfo.buildUrl).append("\n")
        report.append("\tBuild Tag: ").append(buildInfo.buildTag).append("\n")
        report.append("\tChat System: ").append("Hardcoded Adventure").append("\n")
        report.append("\tOpenInv Hook: ").append(if (plugin.openInvPlugin == null) "Disabled" else "Enabled").append("\n")
        report.append("\tEconomy System: ").append(economySystem()).append("\n")
        report.append(SEPARATOR)
        report.append("System:\n")
        report.append("\tOS: ").append(System.getProperty("os.name")).append("\n")
        report.append("\tArch: ").append(System.getProperty("os.arch")).append("\n")
        report.append("\tVersion: ").append(System.getProperty("os.version")).append("\n")
        report.append("\tCores: ").append(Runtime.getRuntime().availableProcessors()).append("\n")
        report.append(SEPARATOR)
        val server = plugin.server
        report.append("Server:\n")
        report.append("\tName: ").append(server.name).append("\n")
        report.append("\tServer Name: ").append(server.name).append("\n")
        report.append("\tBuild: ").append(server.version).append("\n")
        @Suppress("DEPRECATION")
        report.append("\tData Version: ").append(server.unsafe.dataVersion).append("\n")
        val environmentChecker = plugin.environmentChecker
        if (environmentChecker.isForgeBasedServer) {
            report.append("\tModded Server: Forge (No support offer on this platform)\n")
        }
        if (environmentChecker.isFabricBasedServer) {
            report.append("\tModded Server: Fabric (No support offer on this platform)\n")
        }
        report.append("\tJava: ").append(System.getProperty("java.version")).append("\n")
        report.append("\tVM Name: ").append(ManagementFactory.getRuntimeMXBean().vmName).append("\n")
        val onlinePlayers = server.onlinePlayers
        report.append("\tPlayers: ").append(onlinePlayers.size).append("/").append(server.maxPlayers).append("\n")
        report.append("\tOnlineMode: ").append(server.onlineMode).append("\n")
        report.append("\tBukkitVersion: ").append(server.version).append("\n")
        val modules = plugin.integrationHelper.integrations.map { it.name }
        report.append("\tLoaded Integrations: ").append(Util.list2String(modules)).append("\n")
        report.append(SEPARATOR)
        report.append("Replaceable Modules Status:\n")
        val itemMatcher = plugin.itemMatcher
        report.append("\tItemMatcher: ").append(itemMatcher.name).append("@").append(itemMatcher.plugin.name).append("\n")
        val economy: EconomyCore? = plugin.economy
        if (economy == null) {
            report.append("\tEconomyCore: ").append("Not loaded").append("@").append("Unknown").append("\n")
        } else {
            report.append("\tEconomyCore: ").append(economy.name).append("@").append(economy.plugin.name).append("\n")
        }
        val database = plugin.databaseManager.database
        report.append("\tDatabaseCore: ").append(database.name).append("@").append(database.plugin.name).append("\n")
        val gameLanguage = MsgUtil.gameLanguage
        report.append("\tGameLanguage Processor: ")
            .append(gameLanguage?.name ?: "Not loaded").append("@").append(gameLanguage?.plugin?.name ?: "Unknown").append("\n")
        report.append(SEPARATOR)
        report.append("Active shops on the server:\n")
        report.append("\tTotal: ").append(plugin.shopManager.loadedShops.size).append("\n")
        report.append(SEPARATOR)
        val worlds = server.worlds
        // World#getPlayers はリージョン所有スレッド外から読めないため、オンラインプレイヤー一覧から集計する
        val playersInWorld = onlinePlayers.groupingBy { it.world.name }.eachCount()
        report.append("Worlds:\n")
        report.append("\tTotal: ").append(worlds.size).append("\n")
        for (world in worlds) {
            report.append("\t*********************************\n")
            report.append("\t\tName: ").append(world.name).append("\n")
            report.append("\t\tEnvironment: ").append(world.environment.name).append("\n")
            report.append("\t\tPlayer In World: ").append(playersInWorld[world.name] ?: 0).append("\n")
            report.append("\t\tShops In World: ").append(Util.getShopsInWorld(world.name)).append("\n")
        }
        report.append("\t*********************************\n") // Add a line after last world
        report.append(SEPARATOR)
        val plugins = pluginManager.plugins
        report.append("Plugins:\n")
        report.append("\tTotal: ").append(plugins.size).append("\n")
        for (other in plugins) {
            @Suppress("DEPRECATION")
            val description = other.description
            report.append("\t").append(other.name)
                .append(" @ ").append(if (other.isEnabled) "Enabled" else "Disabled")
                .append(" # ").append(description.version)
                .append(" # ").append(description.apiVersion)
            if (plugin.name in description.depend || plugin.name in description.softDepend) {
                report.append(" # [Addon/Compatible Module]")
            }
            report.append(" # ")
            val pluginClass = other.javaClass
            val className = pluginClass.name
            val packageName = pluginClass.getPackage()?.name ?: "[Default Package]"
            if (className.startsWith(packageName)) {
                report.append(className)
            } else {
                report.append(packageName).append(".").append(className)
            }
            report.append("\n")
        }
        report.append(SEPARATOR)
        report.append("Performance:\n")
        report.append("\tCache:\n")
        val shopCache = plugin.shopCache
        report.append("\t\tCache      Enabled: ").append(shopCache != null).append("\n")
        if (shopCache != null) {
            val stats = shopCache.stats
            report.append("\t\t--------------------------").append("\n")
            report.append("\t\tAvg  Load  Penalty: ").append(stats.averageLoadPenalty()).append("\n")
            report.append("\t\tHit           Rate: ").append(stats.hitRate()).append("\n")
            report.append("\t\tMiss          Rate: ").append(stats.missRate()).append("\n")
            report.append("\t\t--------------------------").append("\n")
            report.append("\t\tHit          Count: ").append(stats.hitCount()).append("\n")
            report.append("\t\tMiss         Count: ").append(stats.missCount()).append("\n")
            report.append("\t\tLoad         Count: ").append(stats.loadCount()).append("\n")
            report.append("\t\tLoad Success Count: ").append(stats.loadSuccessCount()).append("\n")
            report.append("\t\t--------------------------").append("\n")
            report.append("\t\tEviction     Count: ").append(stats.evictionCount()).append("\n")
            report.append("\t\t--------------------------").append("\n")
            report.append("\t\tRequest      Count: ").append(stats.requestCount()).append("\n")
            report.append("\t\tTotal Loading Time: ").append(stats.totalLoadTime()).append("\n")
        }
        return ServerState(report.toString(), plugin.shopManager.allShops.size)
    }

    /** DB 上のショップ件数を数える。DB 全件を走査するので非同期スレッドで呼ぶ。 */
    @Throws(SQLException::class)
    fun countShopsInDatabase(): Int {
        var total = 0
        plugin.databaseHelper.selectAllShops().use { result ->
            val resultSet = result.resultSet
            while (resultSet.next()) {
                total++
            }
        }
        return total
    }

    /** 収集済みの値からレポート本文を組み立てる（スレッドを問わない）。 */
    fun genNewPaste(state: ServerState, shopsInDatabase: Int): String = buildString {
        append(state.report)
        append(SEPARATOR)
        append("Shops in DB(RealTime): ").append(shopsInDatabase).append("\n")
        append(SEPARATOR)
        append("Shops in Mem:\n")
        append("Total: ").append(state.shopsInMemory).append("\n")
        append(SEPARATOR)
    }

    private fun economySystem(): String = try {
        when (AbstractEconomy.getNowUsing()) {
            EconomyType.VAULT -> "Vault%" + (plugin.economy as Economy_Vault).providerName
            else -> "Unknown%Unknown error"
        }
    } catch (_: Exception) {
        "Unknown%Unknown error"
    }

    private companion object {
        const val SEPARATOR = "================================================\n"
    }
}
