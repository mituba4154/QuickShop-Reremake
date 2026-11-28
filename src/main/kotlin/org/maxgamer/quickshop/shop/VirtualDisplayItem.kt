/*
 * This file is a part of project QuickShop, the name is VirtualDisplayItem.kt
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

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes
import com.github.retrooper.packetevents.protocol.item.ItemStack as PacketItem
import com.github.retrooper.packetevents.protocol.nbt.NBTLimiter
import com.github.retrooper.packetevents.protocol.nbt.serializer.DefaultNBTSerializer
import com.github.retrooper.packetevents.util.Vector3d
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity
import io.papermc.paper.event.packet.PlayerChunkLoadEvent
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.ShopDisplayItemSpawnEvent
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.DisplayType
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.Util
import java.io.DataInputStream
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

class VirtualDisplayItem(shop: Shop) : AbstractDisplayItem(shop) {
    private val entityId = nextEntityId.decrementAndGet()
    private val entityUuid = UUID.randomUUID()
    private val viewers = HashSet<UUID>()

    @Volatile
    private var activeDisplay: Display? = null

    override fun checkDisplayIsMoved() = false
    override fun checkDisplayNeedRegen() = false
    override fun checkIsShopEntity(entity: Entity?) = false
    override fun fixDisplayMoved() = Unit
    override fun fixDisplayNeedRegen() = Unit
    override fun removeDupe() = false
    override fun safeGuard(entity: Entity) = Unit
    override val display: Entity?
        get() = null

    override fun respawn() {
        remove()
        spawn()
    }

    override val isSpawned: Boolean get() {
        if (shop.isLeftShop) {
            val attached = shop.attachedShop as? ContainerShop
            return attached?.displayItem?.isSpawned == true
        }
        return activeDisplay != null
    }

    override fun spawn() {
        Util.ensureThread(false)
        if (!QuickShop.getInstance().isEnabled || activeDisplay != null || shop.isLeftShop || shop.isDeleted || !shop.isLoaded) return
        val location = displayLocation ?: return
        if (location.world == null) return
        val event = ShopDisplayItemSpawnEvent(shop, originalItemStack, DisplayType.VIRTUALITEM)
        if (!event.callEvent()) return

        val stack = originalItemStack
        if (stack.type.isAir) return
        val packetItem = DataInputStream(GZIPInputStream(stack.serializeAsBytes().inputStream())).use { input ->
            val data = DefaultNBTSerializer.INSTANCE.deserializeTag(NBTLimiter.noop(), input, true)
            PacketItem.decode(data, PacketEvents.getAPI().serverManager.version.toClientVersion())
        }
        val metadata = mutableListOf<EntityData<*>>(EntityData(8, EntityDataTypes.ITEMSTACK, packetItem))
        if (QuickShop.getInstance().config.getBoolean("shop.display-item-use-name")) {
            val name = LegacyComponentSerializer.legacySection().deserialize(Util.getItemStackName(stack))
            metadata += EntityData(2, EntityDataTypes.OPTIONAL_ADV_COMPONENT, Optional.of(name))
            metadata += EntityData(3, EntityDataTypes.BOOLEAN, true)
        }
        val chunk = location.chunk
        synchronized(this) {
            if (activeDisplay != null) return
            val state = Display(ChunkKey(chunk), Vector3d(location.x, location.y, location.z), metadata)
            activeDisplay = state
            VirtualDisplayItemManager.add(state.chunk, this)
        }
        for (player in chunk.playersSeeingChunk) sendFakeItem(player)
    }

    @Synchronized
    override fun remove() {
        val state = activeDisplay ?: return
        activeDisplay = null
        VirtualDisplayItemManager.remove(state.chunk, this)
        for (id in viewers) {
            val player = Bukkit.getPlayer(id) ?: continue
            sendPacket(player, WrapperPlayServerDestroyEntities(entityId))
        }
        viewers.clear()
    }

    fun sendFakeItemToAll() {
        val state = activeDisplay ?: return
        val world = Bukkit.getWorld(state.chunk.world) ?: return
        for (player in world.getPlayersSeeingChunk(state.chunk.x, state.chunk.z)) sendFakeItem(player)
    }

    @Synchronized
    fun sendFakeItem(player: Player) {
        val state = activeDisplay ?: return
        if (!player.isOnline || !viewers.add(player.uniqueId)) return
        val spawned = sendPacket(
            player,
            WrapperPlayServerSpawnEntity(
                entityId, Optional.of(entityUuid), EntityTypes.ITEM, state.position,
                0f, 0f, 0f, 0, Optional.of(Vector3d.zero())
            )
        ) && sendPacket(player, WrapperPlayServerEntityMetadata(entityId, state.metadata))
        // 送れなかった相手は次のチャンク送信で送り直せるよう表示中として扱わない
        if (!spawned) viewers.remove(player.uniqueId)
    }

    /**
     * 1 人のプレイヤーへパケットを送る。PacketEvents の送信は Netty のチャネルへ書き込むだけなので
     * どのスレッドからでもよく、相手のプレイヤーを所有するリージョンに触れない。
     * 切断中などで送れない相手がいても他のプレイヤーへの送信を止めない。
     */
    private fun sendPacket(player: Player, packet: PacketWrapper<*>): Boolean = try {
        PacketEvents.getAPI().playerManager.sendPacket(player, packet)
        true
    } catch (exception: RuntimeException) {
        Util.debugLog("Could not send a virtual display packet to ${player.name}: ${exception.message}")
        false
    }

    @Synchronized
    private fun removeViewer(player: Player, sendDestroy: Boolean) {
        if (viewers.remove(player.uniqueId) && sendDestroy) {
            sendPacket(player, WrapperPlayServerDestroyEntities(entityId))
        }
    }

    internal data class ChunkKey(val world: UUID, val x: Int, val z: Int) {
        constructor(chunk: Chunk) : this(chunk.world.uid, chunk.x, chunk.z)
    }

    private data class Display(val chunk: ChunkKey, val position: Vector3d, val metadata: List<EntityData<*>>)

    object VirtualDisplayItemManager : Listener {
        private val displays = ConcurrentHashMap<ChunkKey, Set<VirtualDisplayItem>>()

        @JvmStatic
        fun load() {
            Bukkit.getPluginManager().registerEvents(this, QuickShop.getInstance())
        }

        @JvmStatic
        fun unload() {
            HandlerList.unregisterAll(this)
            // 停止時に所有リージョン外でアンロードされなかった表示も、パケット送信だけなのでここで破棄する
            for (display in displays.values.flatten()) {
                runCatching { display.remove() }
            }
            displays.clear()
        }

        internal fun add(chunk: ChunkKey, display: VirtualDisplayItem) {
            displays.compute(chunk) { _, existing -> existing.orEmpty() + display }
        }

        internal fun remove(chunk: ChunkKey, display: VirtualDisplayItem) {
            displays.computeIfPresent(chunk) { _, existing -> (existing - display).takeIf { it.isNotEmpty() } }
        }

        @EventHandler
        fun onChunkSent(event: PlayerChunkLoadEvent) {
            displays[ChunkKey(event.chunk)]?.forEach { it.sendFakeItem(event.player) }
        }

        @EventHandler
        fun onChunkUnloaded(event: PlayerChunkUnloadEvent) {
            displays[ChunkKey(event.chunk)]?.forEach { it.removeViewer(event.player, true) }
        }

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) {
            displays.values.forEach { displaysInChunk ->
                displaysInChunk.forEach { it.removeViewer(event.player, false) }
            }
        }
    }

    companion object {
        private val nextEntityId = AtomicInteger(Int.MAX_VALUE)

        @JvmStatic
        fun isPacketEventsReady(): Boolean = PacketEvents.getAPI()?.isInitialized == true
    }
}
