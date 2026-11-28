/*
 * This file is a part of project QuickShop, the name is HttpUtil.kt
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

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import org.maxgamer.quickshop.QuickShop
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

class HttpUtil {
    @Deprecated("Use HttpUtil.getClientInstance()")
    val client: OkHttpClient
        get() = getClientInstance()

    companion object {
        /** レスポンス本文の上限（Mojang の言語ファイルやアセット索引より十分大きい値） */
        private const val MAX_RESPONSE_BYTES = 32L * 1024L * 1024L

        /** メモリ上のレスポンスキャッシュの上限（URL と本文の文字数の合計） */
        private const val MAX_CACHE_WEIGHT = 32L * 1024L * 1024L

        private const val DISK_CACHE_BYTES = 50L * 1024L * 1024L

        private val IPV4_LITERAL = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

        private val requestCachePool: Cache<String, String> = CacheBuilder.newBuilder()
            .expireAfterWrite(7, TimeUnit.DAYS)
            .maximumWeight(MAX_CACHE_WEIGHT)
            .weigher<String, String> { key, value -> key.length + value.length }
            .build()

        private val cacheFolder: File by lazy {
            File(Util.getCacheFolder(), "okhttp_tmp").also { it.mkdirs() }
        }

        @Volatile
        private var sharedClient: OkHttpClient = buildClient()

        @Volatile
        private var isShutdown = false

        private fun buildClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            // ミラーのリダイレクトは許可するが、http/https の切り替えと内部アドレスへの転送は拒否する
            .followRedirects(true)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.isRedirect) {
                    val from = response.request.url
                    val location = response.header("Location")
                    val target = location?.let { from.resolve(it) }
                    if (target == null || !isAllowedRedirectTarget(from, target)) {
                        response.close()
                        throw IOException("Blocked redirect from ${from.host} to $location")
                    }
                }
                response
            }
            .cache(okhttp3.Cache(cacheFolder, DISK_CACHE_BYTES))
            .build()

        private fun isAllowedRedirectTarget(from: HttpUrl, target: HttpUrl): Boolean {
            if (target.scheme != from.scheme) {
                return false
            }
            val host = target.host.lowercase(Locale.ROOT)
            if (host == "localhost" || host.endsWith(".localhost")) {
                return false
            }
            // IP リテラルだけを判定する（ここでは名前解決しない）
            if (!host.contains(':') && !IPV4_LITERAL.matches(host)) {
                return true
            }
            val address = try {
                InetAddress.getByName(host)
            } catch (_: IOException) {
                return false
            }
            if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress
                || address.isSiteLocalAddress || address.isMulticastAddress
            ) {
                return false
            }
            // IPv6 ユニークローカル (fc00::/7)
            val bytes = address.address
            return !(bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC)
        }

        @Deprecated("Use static methods")
        @JvmStatic
        fun create(): HttpUtil = HttpUtil()

        @JvmStatic
        @Throws(IOException::class)
        fun makeGet(url: String): Response =
            getClientInstance().newCall(Request.Builder().get().url(url).build()).execute()

        @JvmStatic
        fun createGet(url: String, def: String, caching: Boolean): String {
            val result = createGet(url, false) ?: def
            if (caching) {
                requestCachePool.put(url, result)
            }
            return result
        }

        @JvmStatic
        fun createGet(url: String, def: String): String = createGet(url, def, true)

        @JvmStatic
        fun createGet(url: String): String? = createGet(url, false)

        @JvmStatic
        fun createGet(url: String, flushCache: Boolean): String? {
            if (!flushCache) {
                requestCachePool.getIfPresent(url)?.let { return it }
            }
            val httpUrl = url.toHttpUrlOrNull() ?: return null
            val request = Request.Builder().get().url(httpUrl)
                .header("User-Agent", "Java QuickShop-" + QuickShop.getFork() + " " + QuickShop.getVersion())
                .build()
            return try {
                getClientInstance().newCall(request).execute().use { response ->
                    if (response.code != 200) {
                        return null
                    }
                    val body = response.body ?: return null
                    readLimited(body)?.also { requestCachePool.put(url, it) }
                }
            } catch (_: IOException) {
                null
            }
        }

        /** 上限を超える本文は読み切らずに null を返す。 */
        @Throws(IOException::class)
        private fun readLimited(body: ResponseBody): String? {
            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                return null
            }
            val source = body.source()
            if (source.request(MAX_RESPONSE_BYTES + 1)) {
                return null
            }
            val charset = body.contentType()?.charset(StandardCharsets.UTF_8) ?: StandardCharsets.UTF_8
            return source.buffer.readString(charset)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun makePost(url: String, body: RequestBody): Response =
            getClientInstance().newCall(Request.Builder().post(body).url(url).build()).execute()

        @JvmStatic
        @Synchronized
        fun getClientInstance(): OkHttpClient {
            if (isShutdown) {
                isShutdown = false
                sharedClient = buildClient()
                RuntimeException("Quickshop HTTPUtil: OkHttpClient is rebuilding, it should not happened outside the testing!").printStackTrace()
            }
            return sharedClient
        }

        @JvmStatic
        @Synchronized
        fun shutdown() {
            try {
                if (!isShutdown) {
                    isShutdown = true
                    sharedClient.dispatcher.executorService.shutdown()
                    sharedClient.connectionPool.evictAll()
                    sharedClient.cache?.close()
                }
            } catch (_: Throwable) {
            }
        }
    }
}
