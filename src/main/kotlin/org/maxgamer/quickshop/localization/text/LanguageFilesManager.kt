/*
 * This file is a part of project QuickShop, the name is TextMapper.java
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
import java.util.concurrent.ConcurrentHashMap

//TODO: Refactor to a localeCode->localeContentBean class mapping
class LanguageFilesManager {
    //distributionPath->[localeCode->OTA files]
    private val locale2ContentMapping: MutableMap<String, MutableMap<String, JsonConfiguration>> = ConcurrentHashMap()

    //distributionPath->bundled files
    private val bundledFile2ContentMapping: MutableMap<String, JsonConfiguration> = ConcurrentHashMap()

    /**
     * Reset TextMapper
     */
    fun reset() {
        locale2ContentMapping.clear()
        bundledFile2ContentMapping.clear()
    }

    /**
     * Deploy new locale to TextMapper with cloud values and bundle values
     *
     * @param distributionPath Distribution Path
     * @param locale           The locale code
     * @param distribution     The values from Distribution platform
     * @param bundled          The values from bundled file
     */
    fun deploy(distributionPath: String, locale: String, distribution: JsonConfiguration, bundled: JsonConfiguration) {
        bundledFile2ContentMapping[distributionPath] = bundled
        // 読み込み中も他スレッドから参照されるため、ロケール側も並行 Map にする
        locale2ContentMapping.computeIfAbsent(distributionPath) { ConcurrentHashMap() }[locale] = distribution
    }

    /**
     * Deploy bundled file
     *
     * @param distributionPath Distribution Path
     * @param bundled          The values from bundled file
     */
    fun deployBundled(distributionPath: String, bundled: JsonConfiguration) {
        bundledFile2ContentMapping[distributionPath] = bundled
    }

    /**
     * Remove all locales data under specific distribution path
     *
     * @param distributionPath The distribution path
     */
    fun remove(distributionPath: String) {
        bundledFile2ContentMapping.remove(distributionPath)
        locale2ContentMapping.remove(distributionPath)
    }

    /**
     * Remove specific locales data under specific distribution path
     *
     * @param distributionPath The distribution path
     * @param locale           The locale
     */
    fun remove(distributionPath: String, locale: String) {
        locale2ContentMapping[distributionPath]?.remove(locale)
    }

    /**
     * Remove specific bundled data
     *
     * @param distributionPath The distribution path
     */
    fun removeBundled(distributionPath: String) {
        bundledFile2ContentMapping.remove(distributionPath)
    }

    /**
     * Getting specific bundled data
     *
     * @param distributionPath The distribution path
     * @return The bundled data, null if never deployed
     */
    fun getBundled(distributionPath: String): JsonConfiguration? = bundledFile2ContentMapping[distributionPath]

    /**
     * Getting locales data under specific distribution data
     *
     * @param distributionPath The distribution path
     * @return The locales data, empty if never deployed
     */
    fun getDistribution(distributionPath: String): Map<String, JsonConfiguration> =
        locale2ContentMapping[distributionPath] ?: emptyMap()

    /**
     * Getting specific locale data under specific distribution data
     *
     * @param distributionPath The distribution path
     * @param locale           The specific locale
     * @return The locale data, null if never deployed
     */
    fun getDistribution(distributionPath: String, locale: String): JsonConfiguration? = getDistribution(distributionPath)[locale]
}
