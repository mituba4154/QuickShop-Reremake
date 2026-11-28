/*
 * This file is a part of project QuickShop, the name is SimpleTextManager.java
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

package org.maxgamer.quickshop.localization.text;

import com.dumptruckman.bukkit.configuration.json.JsonConfiguration;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lombok.SneakyThrows;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.localization.text.TextManager;
import org.maxgamer.quickshop.api.localization.text.postprocessor.PostProcessor;
import org.maxgamer.quickshop.localization.text.postprocessing.impl.ColorProcessor;
import org.maxgamer.quickshop.localization.text.postprocessing.impl.FillerProcessor;
import org.maxgamer.quickshop.localization.text.postprocessing.impl.PlaceHolderApiProcessor;
import org.maxgamer.quickshop.util.MsgUtil;
import org.maxgamer.quickshop.util.Util;
import org.maxgamer.quickshop.util.reload.ReloadResult;
import org.maxgamer.quickshop.util.reload.ReloadStatus;
import org.maxgamer.quickshop.util.reload.Reloadable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URISyntaxException;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class SimpleTextManager implements TextManager, Reloadable {
    private static final String LOCALE_DIRECTORY = "crowdin/lang/";
    private static final String LANGUAGE_FILE = "/" + LOCALE_DIRECTORY + "%locale%/messages.json";
    public final List<PostProcessor> postProcessors = new ArrayList<>();
    private final QuickShop plugin;
    // <File <Locale, Section>>
    private final LanguageFilesManager languageFilesManager = new LanguageFilesManager();


    public SimpleTextManager(QuickShop plugin) {
        this.plugin = plugin;
        plugin.getReloadManager().register(this);
    }

    /**
     * Generate the override files storage path
     *
     * @param path The distribution file path
     * @return Override files storage path
     */
    @SneakyThrows
    @NotNull
    private File getOverrideFilesFolder(@NotNull String path) {
        File file = new File(path);
        String module = file.getParentFile().getName();
        File moduleFolder = new File(new File(plugin.getDataFolder(), "overrides"), module);
        moduleFolder.mkdirs();
        File fileFolder = new File(moduleFolder, file.getName());
        if (fileFolder.isDirectory())
            Files.deleteIfExists(fileFolder.toPath()); //TODO Workaround for v5 beta stage a bug, delete it in future
        return moduleFolder;
    }

    private final List<String> availableLanguages = new CopyOnWriteArrayList<>();

    /**
     * Loading bundled files from Jar file
     *
     * @param file The Crowdin file path
     * @return The bundled file configuration object
     */
    private JsonConfiguration loadBundled(String file) {
        JsonConfiguration bundledLang = new JsonConfiguration();
        File fileObject = new File(file);
        Path parentPath = fileObject.toPath().getParent();
        String parentStr = parentPath != null ? parentPath.toFile().getName() : "";
        String fileName = fileObject.getName();
        try {
            InputStream stream = null;
            if (!StringUtils.isEmpty(parentStr)) {
                //Try to fetch matched i18n resources
                stream = plugin.getResource("crowdin/lang/" + parentStr + "/" + fileName);
            }
            if (stream == null) {
                //Fallback to default
                stream = plugin.getResource("lang/" + fileName);
            }
            if (stream != null) {
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    bundledLang.loadFromString(IOUtils.toString(reader));
                }
            } else {
                plugin.getLogger().log(Level.WARNING, "Cannot load bundled language file from jar, bundled language files " + (parentStr == null ? "" : parentStr) + "/" + fileName + " not found.");
                bundledLang = new JsonConfiguration();
            }
        } catch (IOException | InvalidConfigurationException ex) {
            bundledLang = new JsonConfiguration();
            plugin.getLogger().log(Level.SEVERE, "Cannot load bundled language file from jar, some strings may missing!", ex);
        }
        return bundledLang;
    }

    // キーはクライアントが送るロケール文字列なので件数に上限を設ける
    private final Cache<String, String> languagesCache =
            CacheBuilder.newBuilder().maximumSize(1024).expireAfterAccess(30, TimeUnit.MINUTES).build();
    private static final Pattern LOCALE_NAME = Pattern.compile("[A-Za-z0-9_-]+");

    /**
     * Reset everything
     */
    private void reset() {
        languagesCache.invalidateAll();
        languageFilesManager.reset();
        postProcessors.clear();
        availableLanguages.clear();
    }

    /**
     * Return the set of available Languages
     *
     * @return the set of available Languages
     */
    @Override
    public List<String> getAvailableLanguages() {
        return Collections.unmodifiableList(availableLanguages);
    }

    /**
     * Gets specific locale status
     *
     * @param locale The locale
     * @param regex  The regexes
     * @return The locale enabled status
     */
    @Override
    public boolean localeEnabled(@NotNull String locale, @NotNull List<String> regex) {
        for (String languagesRegex : regex) {
            try {
                if (Pattern.matches(Util.createRegexFromGlob(languagesRegex), locale)) {
                    return true;
                }
            } catch (PatternSyntaxException exception) {
                Util.debugLog("Pattern " + languagesRegex + " invalid, skipping...");
            }
        }
        return false;
    }


    /**
     * Merge override data into distribution configuration to override texts
     *
     * @param distributionConfiguration The configuration that from distribution (will override it)
     * @param overrideConfiguration     The configuration that from local
     */
    private void applyOverrideConfiguration(@NotNull JsonConfiguration distributionConfiguration, @NotNull JsonConfiguration overrideConfiguration) {
        for (String key : overrideConfiguration.getKeys(true)) {
            if ("language-version".equals(key) || "config-version".equals(key) || "_comment".equals(key) || "version".equals(key)) {
                continue;
            }
            Object content = overrideConfiguration.get(key);
            if (content instanceof ConfigurationSection) {
                continue;
            }
            //Util.debugLog("Override key " + key + " with content: " + content);
            distributionConfiguration.set(key, content);
        }
    }

    private List<String> bundledLocales() {
        try {
            Path source = Path.of(plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isDirectory(source)) {
                try (Stream<Path> paths = Files.list(source.resolve(LOCALE_DIRECTORY))) {
                    return paths.filter(path -> Files.isRegularFile(path.resolve("messages.json")))
                            .map(path -> path.getFileName().toString())
                            .filter(name -> LOCALE_NAME.matcher(name).matches()).sorted().toList();
                }
            }
            try (JarFile jar = new JarFile(source.toFile())) {
                return jar.stream().filter(entry -> !entry.isDirectory())
                        .map(entry -> entry.getName())
                        .filter(name -> name.startsWith(LOCALE_DIRECTORY) && name.endsWith("/messages.json"))
                        .map(name -> name.substring(LOCALE_DIRECTORY.length(), name.length() - "/messages.json".length()))
                        // ロケール名は上書きファイルのフォルダ名にも使うため、パス区切りを含むものは除外する
                        .filter(name -> LOCALE_NAME.matcher(name).matches())
                        .sorted().toList();
            }
        } catch (IOException | URISyntaxException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not list bundled QuickShop translations", exception);
            return List.of();
        }
    }

    public void load() {
        reset();
        List<String> enabledLanguages = plugin.getConfig().getStringList("enabled-languages").stream()
                .map(locale -> locale.toLowerCase(Locale.ROOT).replace('-', '_')).toList();
        JsonConfiguration defaultFile = loadBundled(LANGUAGE_FILE);
        languageFilesManager.deployBundled(LANGUAGE_FILE, defaultFile);

        for (String locale : bundledLocales()) {
            String minecraftCode = locale.toLowerCase(Locale.ROOT).replace('-', '_');
            if (!localeEnabled(minecraftCode, enabledLanguages)) {
                continue;
            }
            JsonConfiguration configuration = loadBundled(LANGUAGE_FILE.replace("%locale%", locale));
            try {
                applyOverrideConfiguration(configuration, getOverrideConfiguration(LANGUAGE_FILE, minecraftCode));
            } catch (IOException | InvalidConfigurationException exception) {
                plugin.getLogger().log(Level.WARNING, "Could not load translation overrides for " + minecraftCode, exception);
            }
            languageFilesManager.deploy(LANGUAGE_FILE, minecraftCode, configuration, defaultFile);
            availableLanguages.add(minecraftCode);
        }

        postProcessors.add(new ColorProcessor());
        postProcessors.add(new FillerProcessor());
        postProcessors.add(new PlaceHolderApiProcessor());
    }

    private String findRelativeLanguages(String langCode) {
        //langCode may null when some plugins providing fake player
        if (langCode == null || langCode.isEmpty()) {
            return "en_us";
        }
        String result = languagesCache.getIfPresent(langCode);
        if (result == null) {
            result = "en_us";
            if (availableLanguages.size() == 1) {
                result = availableLanguages.get(0);
            } else if (availableLanguages.contains(langCode)) {
                result = langCode;
            } else {
                String[] splits = langCode.split("_", 2);
                if (splits.length != 2) {
                    for (String availableLanguage : availableLanguages) {
                        if (availableLanguage.startsWith(langCode) || availableLanguage.endsWith(langCode)) {
                            result = availableLanguage;
                            break;
                        }
                    }
                } else {
                    String start = splits[0] + "_";
                    String end = "_" + splits[1];
                    for (String availableLanguage : availableLanguages) {
                        if (availableLanguage.startsWith(start) || availableLanguage.endsWith(end)) {
                            result = availableLanguage;
                            break;
                        }
                    }
                }
            }
            languagesCache.put(langCode, result);
        }
        return result;
    }

    /**
     * Getting user's override configuration for specific distribution path
     *
     * @param overrideFile The distribution
     * @param locale       the locale
     * @return The override configuration
     * @throws IOException                   IOException
     * @throws InvalidConfigurationException File invalid
     */
    private JsonConfiguration getOverrideConfiguration(@NotNull String overrideFile, @NotNull String locale) throws IOException, InvalidConfigurationException {
        File localOverrideFile = new File(getOverrideFilesFolder(overrideFile.replace("%locale%", locale)), new File(overrideFile.replace("%locale%", locale)).getName());
        if (!localOverrideFile.exists()) {
            Util.debugLog("Creating locale override file: " + localOverrideFile);
            localOverrideFile.getParentFile().mkdirs();
            localOverrideFile.createNewFile();
        }
        JsonConfiguration result = JsonConfiguration.loadConfiguration(localOverrideFile);
        //Add a comment for user guide if file is empty
        if (result.getKeys(false).isEmpty()) {
            result.set("_comment", "Please visit https://github.com/PotatoCraft-Studio/QuickShop-Reremake/wiki/Use-translation-override-system for override language file tutorial.");
            result.save(localOverrideFile);
        }
        return result;
    }

    /**
     * Getting the translation with path with default locale
     *
     * @param path THe path
     * @param args The arguments
     * @return The text object
     */
    @Override
    public @NotNull Text of(@NotNull String path, Object... args) {
        return new Text(this, (CommandSender) null, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The sender
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    @Override
    public @NotNull Text of(@Nullable CommandSender sender, @NotNull String path, Object... args) {
        return new Text(this, sender, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The player unique id
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    @Override
    public @NotNull Text of(@Nullable UUID sender, @NotNull String path, Object... args) {
        return new Text(this, sender, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    /**
     * Getting the translation with path with default locale (if available)
     *
     * @param path The path
     * @param args The arguments
     * @return The text object
     */
    @Override
    public @NotNull TextList ofList(@NotNull String path, Object... args) {
        return new TextList(this, (CommandSender) null, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    /**
     * Getting the translation with path  with player's locale (if available)
     *
     * @param sender The player unique id
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    @Override
    public @NotNull TextList ofList(@Nullable UUID sender, @NotNull String path, Object... args) {
        return new TextList(this, sender, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    /**
     * Getting the translation with path with player's locale (if available)
     *
     * @param sender The player
     * @param path   The path
     * @param args   The arguments
     * @return The text object
     */
    @Override
    public @NotNull TextList ofList(@Nullable CommandSender sender, @NotNull String path, Object... args) {
        return new TextList(this, sender, languageFilesManager.getDistribution(LANGUAGE_FILE), languageFilesManager.getBundled(LANGUAGE_FILE), path, args);
    }

    @Override
    public ReloadResult reloadModule() {
        this.load();
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build();
    }

    public static class TextList implements org.maxgamer.quickshop.api.localization.text.TextList {
        private final SimpleTextManager manager;
        private final String path;
        private final Map<String, JsonConfiguration> mapping;
        private final CommandSender sender;
        private final Object[] args;
        @Nullable
        private final JsonConfiguration bundled;

        private TextList(SimpleTextManager manager, CommandSender sender, Map<String, JsonConfiguration> mapping, @Nullable JsonConfiguration bundled, String path, Object... args) {
            this.manager = manager;
            this.sender = sender;
            this.mapping = mapping;
            this.bundled = bundled;
            this.path = path;
            this.args = args;
        }

        private TextList(SimpleTextManager manager, UUID sender, Map<String, JsonConfiguration> mapping, @Nullable JsonConfiguration bundled, String path, Object... args) {
            this.manager = manager;
            if (sender != null) {
                this.sender = Bukkit.getPlayer(sender);
            } else {
                this.sender = null;
            }
            this.mapping = mapping;
            this.bundled = bundled;
            this.path = path;
            this.args = args;
        }

        /**
         * Getting the bundled fallback text
         *
         * @return The bundled text
         */
        private @NotNull List<String> fallbackLocal() {
            return this.bundled != null ? this.bundled.getStringList(path) : Collections.emptyList();
        }

        /**
         * Post processes the text
         *
         * @param text The text
         * @return The text that processed
         */
        @NotNull
        private List<String> postProcess(@NotNull List<String> text) {
            // 各行に全ての後処理を順に適用する（後処理の数だけ行が複製されないようにする）
            List<String> texts = new ArrayList<>(text.size());
            for (String s : text) {
                for (PostProcessor postProcessor : this.manager.postProcessors) {
                    s = postProcessor.process(s, sender, args);
                }
                texts.add(s);
            }
            return texts;
        }
        /**
         * Getting the text that use specify locale
         *
         * @param locale The minecraft locale code (like en_us)
         * @return The text
         */
        @Override
        @NotNull
        public List<String> forLocale(@NotNull String locale) {
            JsonConfiguration index = mapping.get(manager.findRelativeLanguages(locale));
            if (index == null) {
                Util.debugLog("Fallback " + locale + " to default game-language locale caused by QuickShop doesn't support this locale");
                String languageCode = MsgUtil.getDefaultGameLanguageCode();
                if (languageCode.equals(locale)) {
                    List<String> str = fallbackLocal();
                    if (str.isEmpty()) {
                        return Collections.singletonList("Fallback Missing Language Key: " + path + ", report to QuickShop!");
                    }
                    return postProcess(str);
                } else {
                    return forLocale(languageCode);
                }
            } else {
                List<String> str = index.getStringList(path);
                if (str.isEmpty()) {
                    // Fallback
                    Util.debugLog("Fallback " + path + " to bundle translation caused OTA & User's override file doesn't contains this key");
                    str = fallbackLocal();
                    if (str.isEmpty()) {
                        return Collections.singletonList("Fallback Missing Language Key: " + path + ", report to QuickShop!");
                    }
                }
                return postProcess(str);
            }
        }

        /**
         * Getting the text for player locale
         *
         * @return Getting the text for player locale
         */
        @Override
        @NotNull
        public List<String> forLocale() {
            if (sender instanceof Player) {
                return forLocale(((Player) sender).getLocale());
            } else {
                return forLocale(MsgUtil.getDefaultGameLanguageCode());
            }
        }

        /**
         * Send text to the player
         */
        @Override
        public void send() {
            if (sender == null) {
                return;
            }
            for (String s : forLocale()) {
                MsgUtil.sendDirectMessage(sender, s);
            }
        }
    }

    public static class Text implements org.maxgamer.quickshop.api.localization.text.Text {
        private final SimpleTextManager manager;
        private final String path;
        private final Map<String, JsonConfiguration> mapping;
        private final CommandSender sender;
        private final Object[] args;
        @Nullable
        private final JsonConfiguration bundled;

        private Text(SimpleTextManager manager, CommandSender sender, Map<String, JsonConfiguration> mapping, @Nullable JsonConfiguration bundled, String path, Object... args) {
            this.manager = manager;
            this.sender = sender;
            this.mapping = mapping;
            this.path = path;
            this.bundled = bundled;
            this.args = args;
        }

        private Text(SimpleTextManager manager, UUID sender, Map<String, JsonConfiguration> mapping, @Nullable JsonConfiguration bundled, String path, Object... args) {
            this.manager = manager;
            if (sender != null) {
                this.sender = Bukkit.getPlayer(sender);
            } else {
                this.sender = null;
            }
            this.mapping = mapping;
            this.bundled = bundled;
            this.path = path;
            this.args = args;
        }

        /**
         * Getting the bundled fallback text
         *
         * @return The bundled text
         */
        @Nullable
        private String fallbackLocal() {
            return this.bundled != null ? this.bundled.getString(path) : null;
        }

        /**
         * Post processes the text
         *
         * @param text The text
         * @return The text that processed
         */
        @NotNull
        private String postProcess(@NotNull String text) {
            for (PostProcessor postProcessor : this.manager.postProcessors) {
                text = postProcessor.process(text, sender, args);
            }
            return text;
        }

        /**
         * Getting the text that use specify locale
         *
         * @param locale The minecraft locale code (like en_us)
         * @return The text
         */
        @Override
        @NotNull
        public String forLocale(@NotNull String locale) {
            JsonConfiguration index = mapping.get(manager.findRelativeLanguages(locale));
            if (index == null) {
                Util.debugLog("Fallback " + locale + " to default game-language locale caused by QuickShop doesn't support this locale");
                if (MsgUtil.getDefaultGameLanguageCode().equals(locale)) {
                    String str = fallbackLocal();
                    if (str == null) {
                        return "Fallback Missing Language Key: " + path + ", report to QuickShop!";
                    }
                    return postProcess(str);
                } else {
                    return forLocale(MsgUtil.getDefaultGameLanguageCode());
                }
            } else {
                String str = index.getString(path);
                if (str == null) {
                    // Fallback
                    Util.debugLog("Fallback " + path + " to bundle translation caused OTA & User's override file doesn't contains this key");
                    str = fallbackLocal();
                    if (str == null) {
                        return "Fallback Missing Language Key: " + path + ", report to QuickShop!";
                    }
                }
                return postProcess(str);
            }
        }

        /**
         * Getting the text for player locale
         *
         * @return Getting the text for player locale
         */
        @Override
        @NotNull
        public String forLocale() {
            if (sender instanceof Player) {
                return forLocale(((Player) sender).getLocale());
            } else {
                return forLocale(MsgUtil.getDefaultGameLanguageCode());
            }
        }

        /**
         * Send text to the player
         */
        @Override
        public void send() {
            if (sender == null) {
                return;
            }
            String lang = forLocale();
            MsgUtil.sendDirectMessage(sender, lang);
            // plugin.getQuickChat().send(sender, lang);
        }
    }
}
