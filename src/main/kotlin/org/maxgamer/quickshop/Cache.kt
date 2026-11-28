/*
 * This file is a part of project QuickShop, the name is Cache.kt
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

import com.google.common.cache.CacheBuilder
import com.google.common.cache.CacheStats
import org.bukkit.Location
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.shop.SimpleShopManager
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * 位置からショップを引く処理のキャッシュ（`use-caching`）。
 * Guava のキャッシュはスレッドセーフなので、Folia の複数リージョンから同時に使ってよい。
 *
 * @author Ghost_chu
 */
class Cache(private val plugin: QuickShop) {
    private val accessCaching: com.google.common.cache.Cache<Location, BoxedShop> = CacheBuilder
        .newBuilder()
        .initialCapacity(5000)
        .expireAfterAccess(120, TimeUnit.MINUTES)
        .recordStats()
        .build()

    val stats: CacheStats
        get() = accessCaching.stats()

    /**
     * キャッシュからショップを探す。
     *
     * @param location 探す位置
     * @param attached 隣接するショップも探すか
     * @return ショップ。キャッシュにもメモリ上にも無ければ null
     */
    fun find(location: Location, attached: Boolean): Shop? {
        val boxedShop = accessCaching.getIfPresent(location)
        if (boxedShop != null && boxedShop.isValid) {
            return boxedShop.shop
        }
        // キャッシュが無効なので引き直す
        val shop = if (attached) {
            (plugin.shopManager as SimpleShopManager).findShopIncludeAttached(location, false)
        } else {
            plugin.shopManager.getShop(location)
        }
        setCache(location, shop)
        return shop
    }

    /**
     * キャッシュを更新する。
     *
     * @param location 更新する位置
     * @param shop     null なら「ショップ無し」として記録する
     */
    fun setCache(location: Location, shop: Shop?) {
        accessCaching.put(location, BoxedShop(shop))
    }

    fun invalidate(location: Location) {
        accessCaching.invalidate(location)
    }

    /** ショップを弱参照で保持し、削除・アンロード済みなら無効とみなす */
    private class BoxedShop(shop: Shop?) {
        private val shopWeakRef: WeakReference<Shop>? = shop?.let { WeakReference(it) }

        val shop: Shop?
            get() = shopWeakRef?.get()

        val isValid: Boolean
            get() = shop?.isValid == true
    }
}
