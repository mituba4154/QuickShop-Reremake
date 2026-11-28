/*
 * This file is a part of project QuickShop, the name is SimpleInfo.kt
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

package org.maxgamer.quickshop.shop

import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.api.shop.ShopType
import java.util.UUID

/**
 * プレイヤーの入力待ち操作（ショップ作成・取引）の状態。
 *
 * 取引用の Info は開いた時点のショップの状態を保持し、実行時に [hasChanged] で差し替えや変更を検出する。
 */
class SimpleInfo(
    private val loc: Location,
    private var action: ShopAction,
    item: ItemStack?,
    private val last: Block?,
    shop: Shop?,
    private val bypass: Boolean
) : Info {
    private val item: ItemStack? = item?.clone()
    private val trade: TradeSnapshot? = shop?.let(::TradeSnapshot)
    private var shopType: ShopType = shop?.shopType ?: ShopType.SELLING
    private var pendingCreateMessage: String? = null

    constructor(loc: Location, action: ShopAction, item: ItemStack?, last: Block?, bypass: Boolean) :
        this(loc, action, item, last, null, bypass)

    override fun getShopType(): ShopType = shopType

    override fun setShopType(shopType: ShopType) {
        this.shopType = shopType
    }

    override fun getAction(): ShopAction = action

    override fun setAction(action: ShopAction) {
        this.action = action
    }

    /** 作成用の Info にのみ存在する */
    override fun getItem(): ItemStack = checkNotNull(item) { "This info was not created for shop creation" }

    /** Pending create message, use as temporary store when creating shop needs select shop type. */
    override fun getPendingCreateMessage(): String? = pendingCreateMessage

    override fun setPendingCreateMessage(pendingCreateMessage: String?) {
        this.pendingCreateMessage = pendingCreateMessage
    }

    override fun getLocation(): Location = loc

    override fun getSignBlock(): Block? = last

    override fun hasChanged(shop: Shop): Boolean {
        val snapshot = trade ?: return true
        return snapshot.shop !== shop ||
            snapshot.unlimited != shop.isUnlimited ||
            snapshot.counting != shop.isAlwaysCountingContainer ||
            snapshot.type != shop.shopType ||
            snapshot.owner != shop.owner ||
            snapshot.price != shop.price ||
            snapshot.currency != shop.currency ||
            snapshot.item.amount != shop.item.amount ||
            !shop.matches(snapshot.item)
    }

    override fun isBypassed(): Boolean = bypass

    override fun toString(): String =
        "SimpleInfo(last=$last, loc=$loc, bypass=$bypass, action=$action, item=$item, trade=$trade, " +
            "pendingCreateMessage=$pendingCreateMessage, shopType=$shopType)"

    private data class TradeSnapshot(
        val shop: Shop,
        val owner: UUID,
        val type: ShopType,
        val price: Double,
        val currency: String?,
        val unlimited: Boolean,
        val counting: Boolean,
        val item: ItemStack
    ) {
        constructor(shop: Shop) : this(
            shop, shop.owner, shop.shopType, shop.price, shop.currency,
            shop.isUnlimited, shop.isAlwaysCountingContainer, shop.item.clone()
        )
    }
}
