/*
 * This file is a part of project QuickShop, the name is ShopInfoStorage.kt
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

package org.maxgamer.quickshop.api.shop

import org.maxgamer.quickshop.util.JsonUtil
import java.util.UUID

/**
 * TODO This class used for storage the shop
 *
 * Gson でログに保存するため、フィールド名と宣言順を変えないこと。
 */
data class ShopInfoStorage(
    val world: String?,
    val position: BlockPosition?,
    val moderator: String?,
    val price: Double,
    val item: String?,
    val unlimited: Int,
    val shopType: Int,
    val extra: String?,
    val currency: String?,
    @get:JvmName("isDisableDisplay") val disableDisplay: Boolean,
    val taxAccount: UUID?
) {
    fun toJson(): String = JsonUtil.standard().toJson(this)

    /** 外部アドオン互換のため Lombok @Builder と同じ形の Builder を残す */
    class ShopInfoStorageBuilder internal constructor() {
        private var world: String? = null
        private var position: BlockPosition? = null
        private var moderator: String? = null
        private var price = 0.0
        private var item: String? = null
        private var unlimited = 0
        private var shopType = 0
        private var extra: String? = null
        private var currency: String? = null
        private var disableDisplay = false
        private var taxAccount: UUID? = null

        fun world(world: String?): ShopInfoStorageBuilder = apply { this.world = world }
        fun position(position: BlockPosition?): ShopInfoStorageBuilder = apply { this.position = position }
        fun moderator(moderator: String?): ShopInfoStorageBuilder = apply { this.moderator = moderator }
        fun price(price: Double): ShopInfoStorageBuilder = apply { this.price = price }
        fun item(item: String?): ShopInfoStorageBuilder = apply { this.item = item }
        fun unlimited(unlimited: Int): ShopInfoStorageBuilder = apply { this.unlimited = unlimited }
        fun shopType(shopType: Int): ShopInfoStorageBuilder = apply { this.shopType = shopType }
        fun extra(extra: String?): ShopInfoStorageBuilder = apply { this.extra = extra }
        fun currency(currency: String?): ShopInfoStorageBuilder = apply { this.currency = currency }
        fun disableDisplay(disableDisplay: Boolean): ShopInfoStorageBuilder = apply { this.disableDisplay = disableDisplay }
        fun taxAccount(taxAccount: UUID?): ShopInfoStorageBuilder = apply { this.taxAccount = taxAccount }

        fun build(): ShopInfoStorage = ShopInfoStorage(
            world, position, moderator, price, item, unlimited, shopType, extra, currency, disableDisplay, taxAccount
        )

        override fun toString(): String =
            "ShopInfoStorage.ShopInfoStorageBuilder(world=$world, position=$position, moderator=$moderator, " +
                "price=$price, item=$item, unlimited=$unlimited, shopType=$shopType, extra=$extra, " +
                "currency=$currency, disableDisplay=$disableDisplay, taxAccount=$taxAccount)"
    }

    companion object {
        @JvmStatic
        fun builder(): ShopInfoStorageBuilder = ShopInfoStorageBuilder()
    }
}
