/*
 * This file is a part of project QuickShop, the name is ConfigProvider.kt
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

package org.maxgamer.quickshop.util.config

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.holder.QuickShopInstanceHolder
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.logging.Level

class ConfigProvider(plugin: QuickShop, private val configFile: File) : QuickShopInstanceHolder(plugin) {
    private val logger = plugin.logger
    @Volatile
    private var config: YamlConfiguration? = null

    fun get(): FileConfiguration = config ?: run {
        reload()
        requireNotNull(config)
    }

    fun save() {
        try {
            get().save(configFile)
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Failed to save configuration " + configFile.name, e)
        }
    }

    /**
     * Reloads QuickShops config
     *
     * @param defaults is using default configuration
     */
    @JvmOverloads
    fun reload(defaults: Boolean = false) {
        install(loadSnapshot(defaults))
    }

    internal fun install(snapshot: YamlConfiguration) {
        config = snapshot
    }

    /**
     * 設定ファイルを読む。[fallbackToDefault] が false（稼働中の再読み込み）の場合、解析に失敗したら例外を投げ、
     * 既定の設定へは切り替えない（正常に動いていた設定を保つため）。
     */
    internal fun loadSnapshot(defaults: Boolean = false, fallbackToDefault: Boolean = true): YamlConfiguration {
        if (!configFile.exists()) {
            plugin.saveDefaultConfig()
        }
        val configuration = YamlConfiguration()
        try {
            plugin.getResource(configFile.name).use { defaultConfigStream ->
                configuration.load(configFile)
                if (defaultConfigStream != null) {
                    InputStreamReader(defaultConfigStream, StandardCharsets.UTF_8).use { reader ->
                        configuration.setDefaults(YamlConfiguration.loadConfiguration(reader))
                    }
                }
            }
        } catch (exception: Exception) {
            if (exception !is IOException && exception !is InvalidConfigurationException) {
                throw exception
            }
            if (defaults) {
                throw IllegalStateException("Failed to load default configuration " + configFile.name, exception)
            }
            if (!fallbackToDefault) {
                throw IllegalStateException("Cannot parse " + configFile.name + "; keeping the current configuration", exception)
            }
            logger.log(Level.SEVERE, "Cannot reading the configuration " + configFile.name + ", doing backup configuration and use default", exception)
            try {
                Files.copy(
                    configFile.toPath(),
                    plugin.dataFolder.toPath().resolve(configFile.name + "-broken-" + UUID.randomUUID() + ".yml"),
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (fatalException: IOException) {
                throw IllegalStateException("Failed to backup configuration " + configFile.name, fatalException)
            }
            plugin.saveResource(configFile.name, true)
            return loadSnapshot(true)
        }
        return configuration
    }
}
