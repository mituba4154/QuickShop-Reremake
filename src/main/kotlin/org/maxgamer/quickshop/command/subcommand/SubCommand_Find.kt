/*
 * This file is a part of project QuickShop, the name is SubCommand_Find.kt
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

package org.maxgamer.quickshop.command.subcommand

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerTeleportEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat.Companion.toLegacyText
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.Locale
import kotlin.math.floor
import kotlin.math.sqrt

class SubCommand_Find(private val plugin: QuickShop) : CommandHandler<Player> {
    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        if (cmdArg.isEmpty()) {
            plugin.sendText(sender, "command.no-type-given")
            return
        }
        val loc = sender.location.clone()
        val playerVector = loc.toVector()
        //Combing command args
        val lookFor = cmdArg.joinToString("_").lowercase(Locale.ROOT)
        val config = plugin.config
        val maxDistance = config.getInt("shop.finding.distance").toDouble()
        val usingOldLogic = config.getBoolean("shop.finding.oldLogic")
        val shopLimit = if (usingOldLogic) 1 else config.getInt("shop.finding.limit")
        val allShops = config.getBoolean("shop.finding.all")
        val excludeOutOfStock = config.getBoolean("shop.finding.exclude-out-of-stock")
        val maxDistanceSquared = maxDistance * maxDistance

        //Calc distance between player and shop
        val aroundShops = HashMap<Shop, Double>()
        for (shop in collectScanPool(loc, maxDistance, allShops)) {
            if (shopLimit >= 0 && aroundShops.size >= shopLimit) {
                break
            }
            if (shop.location.world != loc.world) {
                continue
            }
            val distanceSquared = shop.location.toVector().distanceSquared(playerVector)
            if (maxDistance < 0 || distanceSquared > maxDistanceSquared) {
                continue
            }
            // Collect valid shop that trading items we want
            val item = shop.item
            if (!item.type.name.lowercase(Locale.ROOT).contains(lookFor) &&
                !Util.getItemStackName(item).lowercase(Locale.ROOT).contains(lookFor) &&
                !Util.isBookEnchantmentsMatched(item, lookFor)
            ) {
                continue
            }
            // 在庫を数えるとコンテナへアクセスするため、チャンク読込済みかつ所有スレッドのショップに限る
            if (excludeOutOfStock && canInspect(shop) &&
                ((shop.isSelling && shop.remainingStock == 0) || (shop.isBuying && shop.remainingSpace == 0))
            ) {
                continue
            }
            aroundShops[shop] = sqrt(distanceSquared)
        }
        //Check if no shops found
        if (aroundShops.isEmpty()) {
            plugin.sendText(sender, "no-nearby-shop", lookFor)
            return
        }

        // 既存の表示順（距離の降順）を維持する
        val sortedShops = aroundShops.entries.sortedByDescending { it.value }
        if (usingOldLogic) {
            val closest = sortedShops.first()
            val lookAt = closest.key.location.clone().add(0.5, 0.5, 0.5)
            sender.teleportAsync(Util.lookAt(sender.eyeLocation, lookAt).add(0.0, -1.62, 0.0), PlayerTeleportEvent.TeleportCause.UNKNOWN)
            plugin.sendText(sender, "nearby-shop-this-way", closest.value.toInt().toString())
            return
        }
        val message = StringBuilder(plugin.text().of(sender, "nearby-shop-header", lookFor).forLocale()).append("\n")
        for ((shop, distance) in sortedShops) {
            val location = shop.location
            val (trading, price) = describe(shop, sender.locale)
            //  "nearby-shop-entry": "&a- Info:{0} &aPrice:&b{1} &ax:&b{2} &ay:&b{3} &az:&b{4} &adistance: &b{5} &ablock(s)"
            message.append(
                plugin.text().of(
                    sender, "nearby-shop-entry",
                    trading,
                    price,
                    location.blockX.toString(),
                    location.blockY.toString(),
                    location.blockZ.toString(),
                    distance.toInt().toString(),
                ).forLocale()
            ).append("\n")
        }
        MsgUtil.sendDirectMessage(sender, message.toString())
    }

    /**
     * 検索対象のショップを集める。全ショップ対象のときも、検索半径に掛かるチャンクだけを参照する。
     */
    private fun collectScanPool(center: Location, maxDistance: Double, allShops: Boolean): Collection<Shop> {
        if (!allShops) {
            return plugin.shopManager.loadedShops
        }
        val world = center.world
        if (world == null || maxDistance < 0) {
            return emptyList()
        }
        val inWorld = plugin.shopManager.getShops(world.name)
        if (inWorld.isNullOrEmpty()) {
            return emptyList()
        }
        val minChunkX = floor((center.x - maxDistance) / 16.0).toInt()
        val maxChunkX = floor((center.x + maxDistance) / 16.0).toInt()
        val minChunkZ = floor((center.z - maxDistance) / 16.0).toInt()
        val maxChunkZ = floor((center.z + maxDistance) / 16.0).toInt()
        val chunkCount = (maxChunkX.toLong() - minChunkX + 1) * (maxChunkZ.toLong() - minChunkZ + 1)
        if (chunkCount > inWorld.size) {
            // 半径が広すぎる場合は、ショップのあるチャンクだけを範囲判定する
            return inWorld.entries
                .filter { (chunk, _) -> chunk.x in minChunkX..maxChunkX && chunk.z in minChunkZ..maxChunkZ }
                .flatMap { it.value.values }
        }
        val pool = ArrayList<Shop>()
        for (x in minChunkX..maxChunkX) {
            for (z in minChunkZ..maxChunkZ) {
                plugin.shopManager.getShops(world.name, x, z)?.let { pool.addAll(it.values) }
            }
        }
        return pool
    }

    private fun canInspect(shop: Shop): Boolean = shop.isLoaded && Bukkit.isOwnedByCurrentRegion(shop.location)

    /**
     * 一覧に表示する取引種別と価格の文字列を作る。看板テキストの行数に依存せず、
     * コンテナへ触れられないショップは在庫数を伏せて表示する。
     */
    private fun describe(shop: Shop, locale: String): Pair<String, String> {
        if (canInspect(shop)) {
            try {
                val lines = shop.getSignText(locale)
                if (lines != null && lines.size > 3) {
                    return toLegacyText(lines[1].components) to toLegacyText(lines[3].components)
                }
            } catch (unsupported: UnsupportedOperationException) {
                // 看板テキストを提供しない実装は下の簡易表示を使う
            }
        }
        val stacking = shop.isStackingShop
        val tradingKey = when {
            shop.isBuying -> if (stacking) "signs.stack-buying" else "signs.buying"
            else -> if (stacking) "signs.stack-selling" else "signs.selling"
        }
        val trading = plugin.text().of(tradingKey, "?").forLocale(locale)
        val formattedPrice = plugin.shopManager.format(shop.price, shop)
        val price = if (stacking) {
            plugin.text().of("signs.stack-price", formattedPrice, shop.item.amount.toString(), Util.getItemStackName(shop.item)).forLocale(locale)
        } else {
            plugin.text().of("signs.price", formattedPrice).forLocale(locale)
        }
        return trading to price
    }
}
