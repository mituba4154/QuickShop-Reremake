/*
 * This file is a part of project QuickShop, the name is MojangGameLanguageImpl.kt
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

import com.google.gson.JsonObject
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffectType
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.mojangapi.MojangAPI
import org.maxgamer.quickshop.util.mojangapi.MojangApiBmclApiMirror
import org.maxgamer.quickshop.util.mojangapi.MojangApiMcbbsApiMirror
import org.maxgamer.quickshop.util.mojangapi.MojangApiMirror
import org.maxgamer.quickshop.util.mojangapi.MojangApiOfficialMirror
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.Optional
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Level

/**
 * MojangGameLanguageImpl - A simple GameLanguage impl
 *
 * @author Ghost_chu and sandtechnology
 */
class MojangGameLanguageImpl(plugin: QuickShop, languageCode: String) : BukkitGameLanguageImpl(plugin) {
    private val languageCode: String = MsgUtil.getGameLanguageCode(languageCode)
    private val lang = AtomicReference<JsonObject?>(null)
    private val mirror: MojangApiMirror = when (plugin.config.getInt("mojangapi-mirror", 0)) {
        1 -> {
            plugin.logger.info("Game assets server selected: BMCLAPI")
            plugin.logger.info("===Mirror description===")
            plugin.logger.info("BMCLAPI is a non-profit mirror service made by @bangbang93 to speed up download in China mainland region.")
            plugin.logger.info("Donate BMCLAPI or get details about BMCLAPI, check here: https://bmclapidoc.bangbang93.com")
            plugin.logger.info("You should only use this mirror if your server in China mainland or have connection trouble with Mojang server, otherwise use Mojang Official server")
            plugin.logger.warning("You're selected unofficial game assets server, use at your own risk.")
            MojangApiBmclApiMirror()
        }

        2 -> {
            plugin.logger.info("Game assets server selected: BMCLAPI")
            plugin.logger.info("===Mirror description===")
            plugin.logger.info("MCBBSAPI is a special server of OpenBMCLAPI made by @bangbang93 but managed by MCBBS, same with BMCLAPI, MCBBSAPI is target speed up download in China mainland region.")
            plugin.logger.info("Donate BMCLAPI or get details about BMCLAPI (includes MCBBSAPI), check here: https://bmclapidoc.bangbang93.com")
            plugin.logger.info("You should only use this mirror if your server in China mainland or have connection trouble with Mojang server, otherwise use Mojang Official server")
            plugin.logger.warning("You're selected unofficial game assets server, use at your own risk.")
            MojangApiMcbbsApiMirror()
        }

        else -> {
            // 0 と未知の値は公式サーバーを使う（旧実装は未知の値でミラー未設定のまま読み込みに失敗していた）
            plugin.logger.info("Game assets server selected: Mojang API")
            MojangApiOfficialMirror()
        }
    }

    fun load() {
        if (isTaskRunning.get()) {
            plugin.logger.info("There are already have a i18n task downloading in background, please reset itemi18n.yml, potioni18n.yml and enchi18n.yml after download completed.")
            return
        }
        val futureTask = FutureTask(GameLanguageLoadTask(plugin, languageCode, mirror))
        try {
            Thread(futureTask, "QuickShop I18n file update task").start()
            lang.set(futureTask.get(20, TimeUnit.SECONDS).orElse(null))
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            plugin.logger.log(Level.WARNING, "Failed to wait game language thread loading", exception)
        } catch (e: ExecutionException) {
            plugin.logger.log(Level.WARNING, "Failed to get game language file!", e)
        } catch (_: TimeoutException) {
            Util.debugLog("No longer waiting file downloading because it now timed out, now downloading in background.")
            plugin.logger.info("No longer waiting file downloading because it now timed out, now downloading in background, please reset itemi18n.yml, potioni18n.yml and enchi18n.yml after download completed.")
        }
    }

    override val name: String
        get() = "Mojang API"

    override fun getItem(itemStack: ItemStack): String = getItem(itemStack.type)

    override fun getItem(material: Material): String {
        val lang = lang.get() ?: return super.getItem(material)
        val name = material.name.lowercase(Locale.ROOT)
        var isSmithingTemplate = false
        var hasDesc = false
        val element = when {
            name.endsWith("_banner_pattern") || name.startsWith("music_disc") -> {
                hasDesc = true
                lang.get("item.minecraft.$name")
            }

            name.endsWith("_armor_trim_smithing_template") -> {
                isSmithingTemplate = true
                lang.get("trim_pattern.minecraft." + name.removeSuffix("_armor_trim_smithing_template"))
            }

            name.endsWith("_upgrade_smithing_template") -> {
                isSmithingTemplate = true
                lang.get("upgrade.minecraft." + name.removeSuffix("_smithing_template"))
            }

            else -> lang.get("item.minecraft.$name")
        } ?: return getBlock(material)
        if (isSmithingTemplate) {
            lang.get("item.minecraft.smithing_template")?.let { return it.asString + ":" + element.asString }
        }
        if (hasDesc) {
            lang.get("item.minecraft.$name.desc")?.let { return element.asString + ":" + it.asString }
        }
        return element.asString
    }

    /**
     * Get block only translations, if not found, it WON'T call getItem()
     *
     * @param material The material
     * @return The translations for material
     */
    fun getBlock(material: Material): String =
        lang.get()?.get("block.minecraft." + material.name.lowercase(Locale.ROOT))?.asString ?: super.getItem(material)

    override fun getPotion(potionEffectType: PotionEffectType): String =
        lang.get()?.get("effect.minecraft." + potionEffectType.key.key.lowercase(Locale.ROOT))?.asString
            ?: super.getPotion(potionEffectType)

    override fun getEnchantment(enchantment: Enchantment): String =
        lang.get()?.get("enchantment.minecraft." + enchantment.key.key.lowercase(Locale.ROOT))?.asString
            ?: super.getEnchantment(enchantment)

    override fun getEntity(entityType: EntityType): String =
        lang.get()?.get("entity.minecraft." + entityType.name.lowercase(Locale.ROOT))?.asString
            ?: super.getEntity(entityType)

    internal class GameLanguageLoadTask(
        private val plugin: QuickShop,
        private val languageCode: String,
        private val mirror: MojangApiMirror
    ) : Callable<Optional<JsonObject>> {
        /** Does assets is latest? */
        var isLatest = false
            private set

        /** Did we tried update assets? */
        var isUpdated = false
            private set

        override fun call(): Optional<JsonObject> {
            isTaskRunning.set(true)
            try {
                return Optional.ofNullable(loadOrUpdate())
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Something going wrong when loading game translation assets", e)
            } finally {
                isTaskRunning.set(false)
            }
            return Optional.empty()
        }

        private fun loadOrUpdate(): JsonObject? {
            val cacheFile = Util.getCacheFolder().resolve("mojanglang.cache") // Load cache file
            if (!cacheFile.exists()) {
                cacheFile.createNewFile()
            }
            val yamlConfiguration = YamlConfiguration()
            yamlConfiguration.load(cacheFile)
            /* The cache data, if it all matches, we doesn't need connect to internet to download files again. */
            val cacheVersion = yamlConfiguration.getString("ver", "ERROR")
            val cacheSha1 = yamlConfiguration.getString("sha1", "ERROR")
            val cacheCode = yamlConfiguration.getString("lang")
            /* If language name is default, use computer language */
            if ("en_us".equals(languageCode, ignoreCase = true)) {
                isLatest = true
                return null //Ignore english language
            }
            if (languageCode == cacheCode && cacheSha1 != null && MojangAPI.ResourcesAPI.isAssetHash(cacheSha1)) {
                val cachedFile = cacheFileOf(cacheSha1)
                //Check if file broken
                if (Files.exists(cachedFile) && sha1Hex(Files.readAllBytes(cachedFile)) == cacheSha1) {
                    Util.debugLog("MojangAPI in-game translation digest check passed.")
                    if (cacheVersion == Bukkit.getMinecraftVersion()) {
                        isLatest = true
                        try {
                            return Files.newBufferedReader(cachedFile, StandardCharsets.UTF_8).use { JsonUtil.readObject(it) } //We doesn't need to update it
                        } catch (_: Exception) {
                            //Keep it empty so continue to update files
                        }
                    }
                }
            }

            //UPDATE
            isUpdated = true
            plugin.logger.info("Loading required files from Mojang API, Please allow up to 20 secs.")

            //Download new things from Mojang launcher meta site
            val mojangAPI = MojangAPI(mirror)
            val assetsAPI = mojangAPI.getAssetsAPI(Bukkit.getMinecraftVersion())
            if (!assetsAPI.isAvailable) { //This version no meta can be found, bug?
                Util.debugLog("AssetsAPI returns not available, This may caused by Mojang servers down or connection issue.")
                plugin.logger.warning("Failed to update game assets from MojangAPI server, This may caused by Mojang servers down, connection issue or invalid language code.")
                return null
            }
            //Download AssetsIndex
            val assetsFileData = assetsAPI.gameAssetsFile.orElse(null)
            if (assetsFileData == null) {
                Util.debugLog("AssetsAPI returns nothing about required game asset file, This may caused by Mojang servers down or connection issue.")
                plugin.logger.warning("Failed to update game assets from MojangAPI server, This may caused by Mojang servers down, connection issue or invalid language code.")
                return null
            }
            Util.debugLog(
                MsgUtil.fillArgs(
                    "Assets file loaded! id:[{0}], sha1:[{1}], Content Length:[{2}]",
                    assetsFileData.id, assetsFileData.sha1, assetsFileData.content.length.toString()
                )
            )

            val indexSha1Hex = sha1Hex(assetsFileData.content.toByteArray(StandardCharsets.UTF_8))
            if (assetsFileData.sha1 != indexSha1Hex) {
                Util.debugLog(MsgUtil.fillArgs("File hashing equals failed! excepted:[{0}], file:[{1}]", assetsFileData.sha1, indexSha1Hex))
                plugin.logger.warning("Failed to update game assets from MojangAPI server because the file seems invalid, please try again later.")
                return null
            }
            writeCache(indexSha1Hex, assetsFileData.content.toByteArray(StandardCharsets.UTF_8))

            //Download language json
            val objects = JsonUtil.readObject(assetsFileData.content).get("objects")
            if (objects == null || !objects.isJsonObject) {
                plugin.logger.warning("Failed to update game assets from MojangAPI server because the json structure about objects seems invalid, please try again later.")
                return null
            }
            val langElement = objects.asJsonObject.get("minecraft/lang/$languageCode.json")
            if (langElement == null) {
                plugin.logger.warning("Failed to update game assets from MojangAPI server because the language code $languageCode not supported by Minecraft.")
                return null
            }
            val langHashElement = if (langElement.isJsonObject) langElement.asJsonObject.get("hash") else null
            val langHash = if (langHashElement != null && langHashElement.isJsonPrimitive) langHashElement.asString else null
            // リモート JSON 由来の hash はファイル名と URL に使うため、SHA-1 の16進40文字以外は拒否する
            if (langHash == null || !MojangAPI.ResourcesAPI.isAssetHash(langHash)) {
                plugin.logger.warning("Discarding game language assets with an invalid asset hash.")
                return null
            }
            val langContent = mojangAPI.resourcesAPI.get(langHash).orElse(null)
            if (langContent == null) {
                plugin.logger.warning("Failed to update game assets from MojangAPI server because network connection issue.")
                return null
            }
            val languageJson = langContent.toByteArray(StandardCharsets.UTF_8)
            if (langHash != sha1Hex(languageJson)) {
                plugin.logger.warning("Discarding game language assets with a mismatched SHA-1 digest.")
                return null
            }
            writeCache(langHash, languageJson)

            //Save the caches
            yamlConfiguration.set("ver", Bukkit.getMinecraftVersion())
            yamlConfiguration.set("sha1", langHash)
            yamlConfiguration.set("lang", languageCode)
            yamlConfiguration.save(cacheFile)
            isLatest = true
            Util.debugLog("Successfully update game assets.")
            plugin.logger.info("Success! The game assets now up-to-date :)")
            plugin.logger.info("Now you can execute [/qs reset lang] command to regenerate files with localized.")
            return JsonUtil.readObject(langContent)
        }

        private fun writeCache(hash: String, content: ByteArray) {
            try {
                Files.write(cacheFileOf(hash), content)
            } catch (ioException: IOException) {
                plugin.logger.log(Level.WARNING, "Failed save file to local drive, game language system caches will stop work, we will try download again in next reboot. skipping...", ioException)
            }
        }

        /**
         * キャッシュフォルダ直下のファイルパスを返す。SHA-1 以外の名前やフォルダ外を指す名前は拒否する。
         */
        private fun cacheFileOf(name: String): Path {
            val folder = Util.getCacheFolder().toPath().toAbsolutePath().normalize()
            val file = folder.resolve(name).normalize()
            if (!MojangAPI.ResourcesAPI.isAssetHash(name) || folder != file.parent) {
                throw IOException("Refusing to access a cache file outside the cache folder: $name")
            }
            return file
        }
    }

    private companion object {
        val isTaskRunning = AtomicBoolean(false)

        /** SHA-1 の16進表現（Mojang のアセットハッシュと比較する） */
        fun sha1Hex(data: ByteArray): String =
            java.security.MessageDigest.getInstance("SHA-1").digest(data).joinToString("") { "%02x".format(it) }
    }
}
