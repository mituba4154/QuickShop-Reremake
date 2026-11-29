/*
 * This file is a part of project QuickShop, the name is PendingSignCleanup.kt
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

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.block.Sign
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

/**
 * ワールドが読み込まれていない間に削除したショップの看板の撤去を、ワールド・チャンクが読み込まれた時に完了させる。
 *
 * ショップ本体はメモリと DB から削除済みで、ここでは看板だけを扱う。看板の PersistentDataContainer に記録された
 * ショップ座標が一致し、その位置にショップが再作成されていない場合だけ撤去する。チャンクやワールドを読み込ませない。
 * 保留は `plugins/QuickShop/pending-sign-cleanup.json` に保存し、再起動後も続ける。
 */
class PendingSignCleanup(private val plugin: QuickShop) {
    private val file = File(plugin.dataFolder, "pending-sign-cleanup.json")
    private val gson = Gson()

    /** "world:x:y:z" → まだ確認していない看板の向き */
    private val pending = ConcurrentHashMap<String, MutableSet<BlockFace>>()

    val hasPending: Boolean
        get() = pending.isNotEmpty()

    fun load() {
        if (!file.isFile) return
        try {
            JsonParser.parseString(Files.readString(file.toPath())).asJsonArray.forEach { element ->
                val entry = element.asJsonObject
                val faces = entry.getAsJsonArray("faces").mapNotNullTo(ConcurrentHashMap.newKeySet()) {
                    runCatching { BlockFace.valueOf(it.asString) }.getOrNull()
                }
                if (faces.isNotEmpty()) pending[entry.get("key").asString] = faces
            }
        } catch (failure: Exception) {
            plugin.logger.log(Level.WARNING, "Could not read ${file.name}; signs of shops deleted in unloaded worlds stay until removed by hand.", failure)
        }
        if (pending.isNotEmpty()) plugin.logger.info("${pending.size} shops deleted in unloaded worlds still have signs to remove when their chunks load.")
    }

    /** 未ロードのワールドで削除したショップの看板を、後で撤去する対象に加える */
    fun add(world: String, x: Int, y: Int, z: Int) {
        pending[key(world, x, y, z)] = ConcurrentHashMap.newKeySet<BlockFace>().apply { addAll(FACES) }
        save()
    }

    /** チャンクの読み込み時（そのチャンクを所有するスレッド）に呼ぶ。このチャンクにある看板の位置だけを処理する */
    fun onChunkLoad(chunk: Chunk) {
        if (pending.isEmpty()) return
        val world = chunk.world.name
        var changed = false
        for ((entryKey, faces) in pending) {
            val parts = entryKey.split(':')
            if (parts.size != 4 || parts[0] != world) continue
            val x = parts[1].toIntOrNull() ?: continue
            val y = parts[2].toIntOrNull() ?: continue
            val z = parts[3].toIntOrNull() ?: continue
            for (face in faces.toList()) {
                val position = Location(chunk.world, (x + face.modX).toDouble(), y.toDouble(), (z + face.modZ).toDouble())
                if (position.blockX shr 4 != chunk.x || position.blockZ shr 4 != chunk.z) continue
                if (!Bukkit.isOwnedByCurrentRegion(position)) continue
                removeIfOrphaned(position, world, x, y, z)
                faces.remove(face)
                changed = true
            }
            if (faces.isEmpty()) pending.remove(entryKey, faces)
        }
        if (changed) save()
    }

    private fun removeIfOrphaned(position: Location, world: String, x: Int, y: Int, z: Int) {
        val shopLocation = Location(position.world, x.toDouble(), y.toDouble(), z.toDouble())
        // 同じ位置にショップが作り直されていれば、その看板は残す
        if (plugin.shopManager.getShop(shopLocation, true) != null) return
        val block = position.block
        val sign = block.getState(false) as? Sign ?: return
        val storage = sign.persistentDataContainer.get(Shop.SHOP_NAMESPACED_KEY, ShopSignPersistentDataType.INSTANCE) ?: return
        if (storage.equals(world, x, y, z)) block.type = Material.AIR
    }

    /** 書き込む時点の最新の内容を保存する（非同期の書き込みが前後しても古い内容で上書きしない） */
    private fun save() {
        Bukkit.getAsyncScheduler().runNow(plugin) { write() }
    }

    @Synchronized
    private fun write() {
        val snapshot = JsonArray().apply {
            pending.forEach { (entryKey, faces) ->
                add(JsonObject().apply {
                    addProperty("key", entryKey)
                    add("faces", JsonArray().apply { faces.forEach { add(it.name) } })
                })
            }
        }
        val text = gson.toJson(snapshot)
        try {
            val temporary = File(file.parentFile, file.name + ".tmp")
            Files.writeString(temporary.toPath(), text, StandardCharsets.UTF_8)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (failure: Exception) {
            plugin.logger.log(Level.WARNING, "Could not save ${file.name}", failure)
        }
    }

    private fun key(world: String, x: Int, y: Int, z: Int) = "$world:$x:$y:$z"

    private companion object {
        val FACES = listOf(BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST)
    }
}
