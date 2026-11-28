/*
 * This file is a part of project QuickShop, the name is SimpleTextManager.kt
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

package org.maxgamer.quickshop.localization.text

import com.dumptruckman.bukkit.configuration.json.JsonConfiguration
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.localization.text.TextManager
import org.maxgamer.quickshop.api.localization.text.postprocessor.PostProcessor
import org.maxgamer.quickshop.localization.text.postprocessing.impl.ColorProcessor
import org.maxgamer.quickshop.localization.text.postprocessing.impl.FillerProcessor
import org.maxgamer.quickshop.localization.text.postprocessing.impl.PlaceHolderApiProcessor
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.io.File
import java.io.IOException
import java.net.URISyntaxException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile
import java.util.logging.Level
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

class SimpleTextManager(private val plugin: QuickShop) : TextManager, Reloadable {
    // 再読み込み中も各スレッドの Text から参照されるため、書き換えに強いリストにする
    @JvmField
    val postProcessors: MutableList<PostProcessor> = CopyOnWriteArrayList()

    // <File <Locale, Section>>
    private val languageFilesManager = LanguageFilesManager()
    private val languages: MutableList<String> = CopyOnWriteArrayList()

    // キーはクライアントが送るロケール文字列なので件数に上限を設ける
    private val languagesCache: Cache<String, String> =
        CacheBuilder.newBuilder().maximumSize(1024).expireAfterAccess(30, TimeUnit.MINUTES).build()

    init {
        plugin.reloadManager.register(this)
    }

    /**
     * Generate the override files storage path
     *
     * @param path The distribution file path
     * @return Override files storage path
     */
    private fun getOverrideFilesFolder(path: String): File {
        val file = File(path)
        val module = file.parentFile.name
        val moduleFolder = File(File(plugin.dataFolder, "overrides"), module)
        moduleFolder.mkdirs()
        val fileFolder = File(moduleFolder, file.name)
        if (fileFolder.isDirectory) {
            Files.deleteIfExists(fileFolder.toPath()) //TODO Workaround for v5 beta stage a bug, delete it in future
        }
        return moduleFolder
    }

    /**
     * Loading bundled files from Jar file
     *
     * @param file The Crowdin file path
     * @return The bundled file configuration object
     */
    private fun loadBundled(file: String): JsonConfiguration {
        val fileObject = File(file)
        val parentStr = fileObject.toPath().parent?.toFile()?.name.orEmpty()
        val fileName = fileObject.name
        return try {
            //Try to fetch matched i18n resources, fallback to default
            val stream = (if (parentStr.isNotEmpty()) plugin.getResource("$LOCALE_DIRECTORY$parentStr/$fileName") else null)
                ?: plugin.getResource("lang/$fileName")
            if (stream == null) {
                plugin.logger.log(Level.WARNING, "Cannot load bundled language file from jar, bundled language files $parentStr/$fileName not found.")
                return JsonConfiguration()
            }
            JsonConfiguration().apply {
                loadFromString(stream.reader(StandardCharsets.UTF_8).use { it.readText() })
            }
        } catch (ex: IOException) {
            bundledLoadFailed(ex)
        } catch (ex: InvalidConfigurationException) {
            bundledLoadFailed(ex)
        }
    }

    private fun bundledLoadFailed(ex: Exception): JsonConfiguration {
        plugin.logger.log(Level.SEVERE, "Cannot load bundled language file from jar, some strings may missing!", ex)
        return JsonConfiguration()
    }

    /**
     * Reset everything
     */
    private fun reset() {
        languagesCache.invalidateAll()
        languageFilesManager.reset()
        postProcessors.clear()
        languages.clear()
    }

    /**
     * Return the set of available Languages
     */
    override val availableLanguages: List<String>
        get() = Collections.unmodifiableList(languages)

    /**
     * Gets specific locale status
     *
     * @param locale The locale
     * @param regex  The regexes
     * @return The locale enabled status
     */
    override fun localeEnabled(locale: String, regex: List<String>): Boolean = regex.any { languagesRegex ->
        try {
            Pattern.matches(Util.createRegexFromGlob(languagesRegex), locale)
        } catch (_: PatternSyntaxException) {
            Util.debugLog("Pattern $languagesRegex invalid, skipping...")
            false
        }
    }

    /**
     * Merge override data into distribution configuration to override texts
     *
     * @param distributionConfiguration The configuration that from distribution (will override it)
     * @param overrideConfiguration     The configuration that from local
     */
    private fun applyOverrideConfiguration(distributionConfiguration: JsonConfiguration, overrideConfiguration: JsonConfiguration) {
        for (key in overrideConfiguration.getKeys(true)) {
            if (key in IGNORED_OVERRIDE_KEYS) {
                continue
            }
            val content = overrideConfiguration.get(key)
            if (content is ConfigurationSection) {
                continue
            }
            distributionConfiguration.set(key, content)
        }
    }

    private fun bundledLocales(): List<String> = try {
        val source = Path.of(plugin.javaClass.protectionDomain.codeSource.location.toURI())
        val locales = if (source.isDirectory()) {
            Files.list(source.resolve(LOCALE_DIRECTORY)).use { paths ->
                paths.filter { it.resolve("messages.json").isRegularFile() }.map { it.name }.toList()
            }
        } else {
            JarFile(source.toFile()).use { jar ->
                jar.stream().filter { !it.isDirectory }
                    .map { it.name }
                    .filter { it.startsWith(LOCALE_DIRECTORY) && it.endsWith(MESSAGES_SUFFIX) }
                    .map { it.substring(LOCALE_DIRECTORY.length, it.length - MESSAGES_SUFFIX.length) }
                    .toList()
            }
        }
        // ロケール名は上書きファイルのフォルダ名にも使うため、パス区切りを含むものは除外する
        locales.filter { LOCALE_NAME.matches(it) }.sorted()
    } catch (exception: IOException) {
        bundledLocalesFailed(exception)
    } catch (exception: URISyntaxException) {
        bundledLocalesFailed(exception)
    }

    private fun bundledLocalesFailed(exception: Exception): List<String> {
        plugin.logger.log(Level.WARNING, "Could not list bundled QuickShop translations", exception)
        return emptyList()
    }

    fun load() {
        reset()
        val enabledLanguages = plugin.config.getStringList("enabled-languages").map { it.lowercase(Locale.ROOT).replace('-', '_') }
        val defaultFile = loadBundled(LANGUAGE_FILE)
        languageFilesManager.deployBundled(LANGUAGE_FILE, defaultFile)

        for (locale in bundledLocales()) {
            val minecraftCode = locale.lowercase(Locale.ROOT).replace('-', '_')
            if (!localeEnabled(minecraftCode, enabledLanguages)) {
                continue
            }
            val configuration = loadBundled(LANGUAGE_FILE.replace("%locale%", locale))
            try {
                applyOverrideConfiguration(configuration, getOverrideConfiguration(LANGUAGE_FILE, minecraftCode))
            } catch (exception: IOException) {
                plugin.logger.log(Level.WARNING, "Could not load translation overrides for $minecraftCode", exception)
            } catch (exception: InvalidConfigurationException) {
                plugin.logger.log(Level.WARNING, "Could not load translation overrides for $minecraftCode", exception)
            }
            languageFilesManager.deploy(LANGUAGE_FILE, minecraftCode, configuration, defaultFile)
            languages.add(minecraftCode)
        }

        postProcessors.add(ColorProcessor())
        postProcessors.add(FillerProcessor())
        postProcessors.add(PlaceHolderApiProcessor())
    }

    private fun findRelativeLanguages(langCode: String?): String {
        //langCode may null when some plugins providing fake player
        if (langCode.isNullOrEmpty()) {
            return "en_us"
        }
        languagesCache.getIfPresent(langCode)?.let { return it }
        val result = when {
            languages.size == 1 -> languages.getOrNull(0) ?: "en_us"
            langCode in languages -> langCode
            else -> {
                val splits = langCode.split("_", limit = 2)
                if (splits.size != 2) {
                    languages.firstOrNull { it.startsWith(langCode) || it.endsWith(langCode) }
                } else {
                    val start = splits[0] + "_"
                    val end = "_" + splits[1]
                    languages.firstOrNull { it.startsWith(start) || it.endsWith(end) }
                } ?: "en_us"
            }
        }
        languagesCache.put(langCode, result)
        return result
    }

    /**
     * Getting user's override configuration for specific distribution path
     *
     * @param overrideFile The distribution
     * @param locale       the locale
     * @return The override configuration
     */
    @Throws(IOException::class, InvalidConfigurationException::class)
    private fun getOverrideConfiguration(overrideFile: String, locale: String): JsonConfiguration {
        val localePath = overrideFile.replace("%locale%", locale)
        val localOverrideFile = File(getOverrideFilesFolder(localePath), File(localePath).name)
        if (!localOverrideFile.exists()) {
            Util.debugLog("Creating locale override file: $localOverrideFile")
            localOverrideFile.parentFile.mkdirs()
            localOverrideFile.createNewFile()
        }
        val result = JsonConfiguration.loadConfiguration(localOverrideFile)
        //Add a comment for user guide if file is empty
        if (result.getKeys(false).isEmpty()) {
            result.set("_comment", "Please visit https://github.com/PotatoCraft-Studio/QuickShop-Reremake/wiki/Use-translation-override-system for override language file tutorial.")
            result.save(localOverrideFile)
        }
        return result
    }

    private val distribution: Map<String, JsonConfiguration>
        get() = languageFilesManager.getDistribution(LANGUAGE_FILE)

    private val bundled: JsonConfiguration?
        get() = languageFilesManager.getBundled(LANGUAGE_FILE)

    /**
     * Getting the translation with path with default locale
     *
     * @param path THe path
     * @param args The arguments
     * @return The text object
     */
    override fun of(path: String, vararg args: Any?): Text = Text(this, null as CommandSender?, distribution, bundled, path, args)

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The sender
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    override fun of(sender: CommandSender?, path: String, vararg args: Any?): Text = Text(this, sender, distribution, bundled, path, args)

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The player unique id
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    override fun of(sender: UUID?, path: String, vararg args: Any?): Text =
        Text(this, sender?.let { Bukkit.getPlayer(it) }, distribution, bundled, path, args)

    /**
     * Getting the translation with path with default locale (if available)
     *
     * @param path The path
     * @param args The arguments
     * @return The text object
     */
    override fun ofList(path: String, vararg args: Any?): TextList = TextList(this, null as CommandSender?, distribution, bundled, path, args)

    /**
     * Getting the translation with path  with player's locale (if available)
     *
     * @param sender The player unique id
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    override fun ofList(sender: UUID?, path: String, vararg args: Any?): TextList =
        TextList(this, sender?.let { Bukkit.getPlayer(it) }, distribution, bundled, path, args)

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The player
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    override fun ofList(sender: CommandSender?, path: String, vararg args: Any?): TextList = TextList(this, sender, distribution, bundled, path, args)

    override fun reloadModule(): ReloadResult {
        load()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    class TextList internal constructor(
        private val manager: SimpleTextManager,
        private val sender: CommandSender?,
        private val mapping: Map<String, JsonConfiguration>,
        private val bundled: JsonConfiguration?,
        private val path: String,
        private val args: Array<out Any?>
    ) : org.maxgamer.quickshop.api.localization.text.TextList {

        /**
         * Getting the bundled fallback text
         */
        private fun fallbackLocal(): List<String> = bundled?.getStringList(path).orEmpty()

        /**
         * Post processes the text
         *
         * 各行に全ての後処理を順に適用する（後処理の数だけ行が複製されないようにする）
         */
        private fun postProcess(text: List<String>): List<String> = text.map { line ->
            manager.postProcessors.fold(line) { processed, postProcessor -> postProcessor.process(processed, sender, *args) }
        }

        /**
         * Getting the text that use specify locale
         *
         * @param locale The minecraft locale code (like en_us)
         * @return The text
         */
        override fun forLocale(locale: String): List<String> {
            val index = mapping[manager.findRelativeLanguages(locale)]
            if (index == null) {
                Util.debugLog("Fallback $locale to default game-language locale caused by QuickShop doesn't support this locale")
                val languageCode = MsgUtil.getDefaultGameLanguageCode()
                if (languageCode != locale) {
                    return forLocale(languageCode)
                }
                val str = fallbackLocal()
                return if (str.isEmpty()) listOf(missingKey(path)) else postProcess(str)
            }
            var str = index.getStringList(path)
            if (str.isEmpty()) {
                // Fallback
                Util.debugLog("Fallback $path to bundle translation caused OTA & User's override file doesn't contains this key")
                str = fallbackLocal()
                if (str.isEmpty()) {
                    return listOf(missingKey(path))
                }
            }
            return postProcess(str)
        }

        /**
         * Getting the text for player locale
         */
        override fun forLocale(): List<String> =
            if (sender is Player) forLocale(sender.locale) else forLocale(MsgUtil.getDefaultGameLanguageCode())

        /**
         * Send text to the player
         */
        override fun send() {
            if (sender == null) {
                return
            }
            withSenderOwnership(sender) {
                for (s in forLocale()) MsgUtil.sendDirectMessage(sender, s)
            }
        }
    }

    class Text internal constructor(
        private val manager: SimpleTextManager,
        private val sender: CommandSender?,
        private val mapping: Map<String, JsonConfiguration>,
        private val bundled: JsonConfiguration?,
        private val path: String,
        private val args: Array<out Any?>
    ) : org.maxgamer.quickshop.api.localization.text.Text {

        /**
         * Getting the bundled fallback text
         */
        private fun fallbackLocal(): String? = bundled?.getString(path)

        /**
         * Post processes the text
         */
        private fun postProcess(text: String): String =
            manager.postProcessors.fold(text) { processed, postProcessor -> postProcessor.process(processed, sender, *args) }

        /**
         * Getting the text that use specify locale
         *
         * @param locale The minecraft locale code (like en_us)
         * @return The text
         */
        override fun forLocale(locale: String): String {
            val index = mapping[manager.findRelativeLanguages(locale)]
            if (index == null) {
                Util.debugLog("Fallback $locale to default game-language locale caused by QuickShop doesn't support this locale")
                val languageCode = MsgUtil.getDefaultGameLanguageCode()
                if (languageCode != locale) {
                    return forLocale(languageCode)
                }
                return fallbackLocal()?.let { postProcess(it) } ?: missingKey(path)
            }
            val str = index.getString(path) ?: run {
                // Fallback
                Util.debugLog("Fallback $path to bundle translation caused OTA & User's override file doesn't contains this key")
                fallbackLocal() ?: return missingKey(path)
            }
            return postProcess(str)
        }

        /**
         * Getting the text for player locale
         */
        override fun forLocale(): String =
            if (sender is Player) forLocale(sender.locale) else forLocale(MsgUtil.getDefaultGameLanguageCode())

        /**
         * Send text to the player
         */
        override fun send() {
            if (sender == null) {
                return
            }
            withSenderOwnership(sender) { MsgUtil.sendDirectMessage(sender, forLocale()) }
        }
    }

    private companion object {
        fun withSenderOwnership(sender: CommandSender, task: () -> Unit) {
            if (sender !is Player || Bukkit.isOwnedByCurrentRegion(sender)) {
                task()
                return
            }
            val plugin = QuickShop.getInstance()
            if (plugin.isEnabled) sender.scheduler.run(plugin, { task() }, null)
        }

        const val LOCALE_DIRECTORY = "crowdin/lang/"
        const val LANGUAGE_FILE = "/$LOCALE_DIRECTORY%locale%/messages.json"
        const val MESSAGES_SUFFIX = "/messages.json"
        val LOCALE_NAME = Regex("[A-Za-z0-9_-]+")
        val IGNORED_OVERRIDE_KEYS = setOf("language-version", "config-version", "_comment", "version")

        fun missingKey(path: String) = "Fallback Missing Language Key: $path, report to QuickShop!"
    }
}
