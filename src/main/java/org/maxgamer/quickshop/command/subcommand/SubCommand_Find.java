/*
 * This file is a part of project QuickShop, the name is SubCommand_Find.java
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

package org.maxgamer.quickshop.command.subcommand;

import lombok.AllArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.command.CommandHandler;
import org.maxgamer.quickshop.api.shop.Shop;
import org.maxgamer.quickshop.api.shop.ShopChunk;
import org.maxgamer.quickshop.api.chat.ComponentPackage;
import org.maxgamer.quickshop.util.MsgUtil;
import org.maxgamer.quickshop.util.Util;

import java.util.*;
import java.util.stream.Collectors;

import static org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat.toLegacyText;

@AllArgsConstructor
public class SubCommand_Find implements CommandHandler<Player> {

    private final QuickShop plugin;

    @Override
    public void onCommand(@NotNull Player sender, @NotNull String commandLabel, @NotNull String[] cmdArg) {
        if (cmdArg.length == 0) {
            plugin.text().of(sender, "command.no-type-given").send();
            return;
        }

        final Location loc = sender.getLocation().clone();
        final Vector playerVector = loc.toVector();

        //Combing command args
        final StringBuilder sb = new StringBuilder(cmdArg[0]);
        for (int i = 1; i < cmdArg.length; i++) {
            sb.append("_").append(cmdArg[i]);
        }


        final String lookFor = sb.toString().toLowerCase(Locale.ROOT);
        final double maxDistance = plugin.getConfig().getInt("shop.finding.distance");
        final boolean usingOldLogic = plugin.getConfig().getBoolean("shop.finding.oldLogic");
        final int shopLimit = usingOldLogic ? 1 : plugin.getConfig().getInt("shop.finding.limit");
        final boolean allShops = plugin.getConfig().getBoolean("shop.finding.all");
        final boolean excludeOutOfStock = plugin.getConfig().getBoolean("shop.finding.exclude-out-of-stock");

        //Rewrite by Ghost_chu - Use vector to replace old chunks finding.

        Map<Shop, Double> aroundShops = new HashMap<>();
        final double maxDistanceSquared = maxDistance * maxDistance;

        //Calc distance between player and shop
        for (Shop shop : collectScanPool(loc, maxDistance, allShops)) {
            if (shopLimit >= 0 && aroundShops.size() >= shopLimit) {
                break;
            }
            if (!Objects.equals(shop.getLocation().getWorld(), loc.getWorld())) {
                continue;
            }
            Vector shopVector = shop.getLocation().toVector();
            double distanceSquared = shopVector.distanceSquared(playerVector);
            //Check distance
            if (maxDistance < 0 || distanceSquared > maxDistanceSquared) {
                continue;
            }
            // Collect valid shop that trading items we want
            if (!shop.getItem().getType().name().toLowerCase(Locale.ROOT).contains(lookFor)
                    && !Util.getItemStackName(shop.getItem()).toLowerCase(Locale.ROOT).contains(lookFor)
                    && !Util.isBookEnchantmentsMatched(shop.getItem(), lookFor)) {
                continue;
            }
            // 在庫を数えるとコンテナへアクセスするため、チャンク読込済みかつ所有スレッドのショップに限る
            if (excludeOutOfStock && canInspect(shop)) {
                if ((shop.isSelling() && shop.getRemainingStock() == 0) || (shop.isBuying() && shop.getRemainingSpace() == 0)) {
                    continue;
                }
            }
            aroundShops.put(shop, Math.sqrt(distanceSquared));
        }
        //Check if no shops found
        if (aroundShops.isEmpty()) {
            plugin.text().of(sender, "no-nearby-shop", lookFor).send();
            return;
        }

        //Okay now all shops is our wanted shop in Map

        List<Map.Entry<Shop, Double>> sortedShops = aroundShops.entrySet().stream().sorted(Map.Entry.<Shop, Double>comparingByValue(Double::compare).reversed())
                .collect(Collectors.toList());

        //Function
        if (usingOldLogic) {
            Map.Entry<Shop, Double> closest = sortedShops.get(0);
            Location lookAt = closest.getKey().getLocation().clone().add(0.5, 0.5, 0.5);
            sender.teleportAsync(Util.lookAt(sender.getEyeLocation(), lookAt).add(0, -1.62, 0),
                    PlayerTeleportEvent.TeleportCause.UNKNOWN);
            plugin.text().of(sender, "nearby-shop-this-way", String.valueOf(closest.getValue().intValue())).send();
        } else {
            StringBuilder stringBuilder = new StringBuilder(plugin.text().of(sender, "nearby-shop-header", lookFor).forLocale()).append("\n");
            for (Map.Entry<Shop, Double> shopDoubleEntry : sortedShops) {
                Shop shop = shopDoubleEntry.getKey();
                Location location = shop.getLocation();
                String[] info = describe(shop, sender.getLocale());
                //  "nearby-shop-entry": "&a- Info:{0} &aPrice:&b{1} &ax:&b{2} &ay:&b{3} &az:&b{4} &adistance: &b{5} &ablock(s)"
                stringBuilder.append(plugin.text().of(sender, "nearby-shop-entry",
                        info[0],
                        info[1],
                        String.valueOf(location.getBlockX()),
                        String.valueOf(location.getBlockY()),
                        String.valueOf(location.getBlockZ()),
                        String.valueOf(shopDoubleEntry.getValue().intValue())
                ).forLocale()).append("\n");
            }
            MsgUtil.sendDirectMessage(sender, stringBuilder.toString());
        }
    }

    /**
     * 検索対象のショップを集める。全ショップ対象のときも、検索半径に掛かるチャンクだけを参照する。
     */
    @NotNull
    private Collection<Shop> collectScanPool(@NotNull Location center, double maxDistance, boolean allShops) {
        if (!allShops) {
            return plugin.getShopManager().getLoadedShops();
        }
        final World world = center.getWorld();
        if (world == null || maxDistance < 0) {
            return Collections.emptyList();
        }
        final Map<ShopChunk, Map<Location, Shop>> inWorld = plugin.getShopManager().getShops(world.getName());
        if (inWorld == null || inWorld.isEmpty()) {
            return Collections.emptyList();
        }
        final int minChunkX = (int) Math.floor((center.getX() - maxDistance) / 16.0);
        final int maxChunkX = (int) Math.floor((center.getX() + maxDistance) / 16.0);
        final int minChunkZ = (int) Math.floor((center.getZ() - maxDistance) / 16.0);
        final int maxChunkZ = (int) Math.floor((center.getZ() + maxDistance) / 16.0);
        final List<Shop> pool = new ArrayList<>();
        final long chunkCount = ((long) maxChunkX - minChunkX + 1) * ((long) maxChunkZ - minChunkZ + 1);
        if (chunkCount > inWorld.size()) {
            // 半径が広すぎる場合は、ショップのあるチャンクだけを範囲判定する
            for (Map.Entry<ShopChunk, Map<Location, Shop>> entry : inWorld.entrySet()) {
                final ShopChunk chunk = entry.getKey();
                if (chunk.getX() >= minChunkX && chunk.getX() <= maxChunkX && chunk.getZ() >= minChunkZ && chunk.getZ() <= maxChunkZ) {
                    pool.addAll(entry.getValue().values());
                }
            }
            return pool;
        }
        for (int x = minChunkX; x <= maxChunkX; x++) {
            for (int z = minChunkZ; z <= maxChunkZ; z++) {
                final Map<Location, Shop> inChunk = plugin.getShopManager().getShops(world.getName(), x, z);
                if (inChunk != null) {
                    pool.addAll(inChunk.values());
                }
            }
        }
        return pool;
    }

    private boolean canInspect(@NotNull Shop shop) {
        return shop.isLoaded() && Bukkit.isOwnedByCurrentRegion(shop.getLocation());
    }

    /**
     * 一覧に表示する取引種別と価格の文字列を作る。看板テキストの行数に依存せず、
     * コンテナへ触れられないショップは在庫数を伏せて表示する。
     */
    @NotNull
    private String[] describe(@NotNull Shop shop, @NotNull String locale) {
        if (canInspect(shop)) {
            try {
                final List<ComponentPackage> lines = shop.getSignText(locale);
                if (lines != null && lines.size() > 3) {
                    return new String[]{toLegacyText(lines.get(1).getComponents()), toLegacyText(lines.get(3).getComponents())};
                }
            } catch (UnsupportedOperationException ignored) {
                // 看板テキストを提供しない実装は下の簡易表示を使う
            }
        }
        final String tradingKey;
        if (shop.isBuying()) {
            tradingKey = shop.isStackingShop() ? "signs.stack-buying" : "signs.buying";
        } else {
            tradingKey = shop.isStackingShop() ? "signs.stack-selling" : "signs.selling";
        }
        final String trading = plugin.text().of(tradingKey, "?").forLocale(locale);
        final String price;
        if (shop.isStackingShop()) {
            price = plugin.text().of("signs.stack-price", plugin.getShopManager().format(shop.getPrice(), shop),
                    Integer.toString(shop.getItem().getAmount()), Util.getItemStackName(shop.getItem())).forLocale(locale);
        } else {
            price = plugin.text().of("signs.price", plugin.getShopManager().format(shop.getPrice(), shop)).forLocale(locale);
        }
        return new String[]{trading, price};
    }
}
