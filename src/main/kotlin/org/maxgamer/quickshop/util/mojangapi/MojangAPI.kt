/*
 * This file is a part of project QuickShop, the name is MojangAPI.kt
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

package org.maxgamer.quickshop.util.mojangapi

import com.google.gson.JsonParseException
import org.maxgamer.quickshop.util.HttpUtil
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.Util
import java.util.Optional

class MojangAPI(private val mirror: MojangApiMirror) {

    fun getAssetsAPI(serverVersion: String): AssetsAPI = AssetsAPI(mirror, serverVersion)

    fun getGameInfoAPI(gameVersionJson: String): GameInfoAPI = GameInfoAPI(gameVersionJson)

    fun getMetaAPI(serverVersion: String): MetaAPI = MetaAPI(mirror, serverVersion)

    val resourcesAPI: ResourcesAPI
        get() = ResourcesAPI(mirror)

    data class AssetsFileData(
        var content: String,
        var sha1: String,
        var id: String
    )

    class ResourcesAPI(private val apiMirror: MojangApiMirror) {
        fun get(hash: String?): Optional<String> {
            if (hash == null || !isAssetHash(hash)) {
                return Optional.empty()
            }
            val url = apiMirror.resourcesDownloadRoot + "/" + hash.substring(0, 2) + "/" + hash
            return Optional.ofNullable(HttpUtil.createGet(url))
        }

        companion object {
            private val ASSET_HASH = Regex("[0-9a-f]{40}")

            /**
             * リモート JSON 由来の hash をファイル名・URL に使う前に、SHA-1 の16進40文字であることを確かめる。
             */
            @JvmStatic
            fun isAssetHash(hash: String?): Boolean = hash != null && ASSET_HASH.matches(hash)
        }
    }

    class AssetsAPI internal constructor(apiMirror: MojangApiMirror, version: String) {
        private val metaAPI = MetaAPI(apiMirror, version)

        val isAvailable: Boolean
            get() = metaAPI.get().isPresent

        /**
         * Gets the GameAsset file content
         *
         * @return The file content
         */
        val gameAssetsFile: Optional<AssetsFileData>
            get() {
                val content = metaAPI.get().orElse(null) ?: return Optional.empty()
                val assetIndex = GameInfoAPI(content).get()?.assetIndex ?: return Optional.empty()
                val url = assetIndex.url
                val id = assetIndex.id
                val sha1 = assetIndex.sha1
                if (url == null || id == null || sha1 == null || !ResourcesAPI.isAssetHash(sha1)) {
                    return Optional.empty()
                }
                val data = HttpUtil.createGet(url) ?: return Optional.empty()
                return Optional.of(AssetsFileData(data, sha1, id))
            }
    }

    class GameInfoAPI(private val json: String) {
        fun get(): DataBean? = try {
            JsonUtil.getGson().fromJson(json, DataBean::class.java)
        } catch (_: JsonParseException) {
            null
        }

        class DataBean {
            var assetIndex: AssetIndexBean? = null
            var assets: String? = null

            class AssetIndexBean {
                /**
                 * id : 1.16
                 * sha1 : 3a5d110a6ab102c7083bae4296d2de4b8fcf92eb
                 * size : 295421
                 * totalSize : 330604420
                 * url : https://launchermeta.mojang.com/v1/packages/3a5d110a6ab102c7083bae4296d2de4b8fcf92eb/1.16.json
                 */
                var id: String? = null
                var sha1: String? = null
                var url: String? = null
            }
        }
    }

    class MetaAPI(mirror: MojangApiMirror, private val version: String) {
        private val metaEndpoint: String = mirror.launcherMetaRoot + "/mc/game/version_manifest.json"

        /**
         * Gets the available status and the Game Version Meta Json File content.
         *
         * @return The meta data
         */
        fun get(): Optional<String> {
            val result = HttpUtil.createGet(metaEndpoint)
            if (result == null) {
                Util.debugLog("Request Meta Endpoint failed.")
                return Optional.empty()
            }
            return try {
                val index = JsonUtil.readObject(result)
                val versions = index.get("versions")
                if (versions == null || !versions.isJsonArray) {
                    return Optional.empty()
                }
                for (gameVersionData in versions.asJsonArray) {
                    if (!gameVersionData.isJsonObject) {
                        continue
                    }
                    val gameId = gameVersionData.asJsonObject.get("id")
                    val gameIndexUrl = gameVersionData.asJsonObject.get("url")
                    if (gameId != null && gameIndexUrl != null && gameId.asString == version) {
                        return Optional.ofNullable(HttpUtil.createGet(gameIndexUrl.asString))
                    }
                }
                Optional.empty()
            } catch (_: RuntimeException) {
                Optional.empty()
            }
        }
    }
}
