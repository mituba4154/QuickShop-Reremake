/*
 * This file is a part of project QuickShop, the name is SimpleInfo.java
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

package org.maxgamer.quickshop.shop;

import lombok.ToString;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.api.shop.Info;
import org.maxgamer.quickshop.api.shop.Shop;
import org.maxgamer.quickshop.api.shop.ShopAction;
import org.maxgamer.quickshop.api.shop.ShopType;

import java.util.Objects;
import java.util.UUID;

/**
 * A class contains shop's infomations
 */
@ToString
public class SimpleInfo implements Info {
    private final Block last;
    private final Location loc;
    private final boolean bypass;
    private ShopAction action;
    private ItemStack item;
    private final TradeSnapshot trade;
    private String pendingCreateMessage;

    private ShopType shopType = ShopType.SELLING;

    public SimpleInfo(
            @NotNull Location loc,
            @NotNull ShopAction action,
            @Nullable ItemStack item,
            @Nullable Block last,
            @Nullable Shop shop,
            boolean bypass) {
        this.loc = loc;
        this.action = action;
        this.last = last;
        this.bypass = bypass;
        if (item != null) {
            this.item = item.clone();
        }
        this.trade = shop == null ? null : new TradeSnapshot(shop);
        if (shop != null) {
            this.shopType = shop.getShopType();
        }
    }

    public ShopType getShopType() {
        return shopType;
    }

    public SimpleInfo(
            @NotNull Location loc,
            @NotNull ShopAction action,
            @Nullable ItemStack item,
            @Nullable Block last,
            boolean bypass) {
        this(loc, action, item, last, null, bypass);
    }

    public void setShopType(ShopType shopType) {
        this.shopType = shopType;
    }

    /**
     * @return ShopAction action, Get shop action.
     */
    @Override
    public @NotNull ShopAction getAction() {
        return this.action;
    }

    @Override
    public void setAction(@NotNull ShopAction action) {
        this.action = action;
    }

    /**
     * @return ItemStack iStack, Get Shop's selling/buying item's ItemStack.
     */
    @Override
    public @NotNull ItemStack getItem() {
        return this.item;
    }

    /**
     * @return Pending create message, use as temporary store when creating shop needs select shop type.
     */
    public String getPendingCreateMessage() {
        return pendingCreateMessage;
    }

    public void setPendingCreateMessage(String pendingCreateMessage) {
        this.pendingCreateMessage = pendingCreateMessage;
    }

    /**
     * @return Location loc, Get shop's location,
     */
    @Override
    public @NotNull Location getLocation() {
        return this.loc;
    }

    /**
     * @return Block signBlock, Get block of shop's sign, may return the null.
     */
    @Override
    public @Nullable Block getSignBlock() {
        return this.last;
    }

    /**
     * Get shop is or not has changed.
     *
     * @param shop, The need checked with this shop.
     * @return hasChanged
     */
    @Override
    public boolean hasChanged(@NotNull Shop shop) {
        return trade == null || trade.shop != shop
                || trade.unlimited != shop.isUnlimited()
                || trade.counting != shop.isAlwaysCountingContainer()
                || trade.type != shop.getShopType()
                || !trade.owner.equals(shop.getOwner())
                || trade.price != shop.getPrice()
                || !Objects.equals(trade.currency, shop.getCurrency())
                || trade.item.getAmount() != shop.getItem().getAmount()
                || !shop.matches(trade.item);
    }

    private record TradeSnapshot(Shop shop, UUID owner, ShopType type, double price, String currency,
                                 boolean unlimited, boolean counting, ItemStack item) {
        TradeSnapshot(Shop shop) {
            this(shop, shop.getOwner(), shop.getShopType(), shop.getPrice(), shop.getCurrency(),
                    shop.isUnlimited(), shop.isAlwaysCountingContainer(), shop.getItem().clone());
        }
    }

    @Override
    public boolean isBypassed() {
        return bypass;
    }

}
