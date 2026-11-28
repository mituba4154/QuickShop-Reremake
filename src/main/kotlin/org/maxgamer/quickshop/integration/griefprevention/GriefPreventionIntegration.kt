/*
 * This file is a part of project QuickShop, the name is GriefPreventionIntegration.kt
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

package org.maxgamer.quickshop.integration.griefprevention

import me.ryanhamshire.GriefPrevention.Claim
import me.ryanhamshire.GriefPrevention.ClaimPermission
import me.ryanhamshire.GriefPrevention.GriefPrevention
import me.ryanhamshire.GriefPrevention.events.ClaimChangeEvent
import me.ryanhamshire.GriefPrevention.events.ClaimCreatedEvent
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent
import me.ryanhamshire.GriefPrevention.events.ClaimExpirationEvent
import me.ryanhamshire.GriefPrevention.events.TrustChangedEvent
import org.bukkit.Location
import org.bukkit.configuration.MemoryConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.integration.IntegrateStage
import org.maxgamer.quickshop.api.integration.IntegrationStage
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
class GriefPreventionIntegration(plugin: QuickShop) : AbstractQSIntegratedPlugin(plugin) {
    private val griefPrevention: GriefPrevention = GriefPrevention.instance

    @Volatile
    private var tradeLimits: List<Flag> = emptyList()

    @Volatile
    private var createLimit: Flag = Flag.INVENTORY
    private var whiteList = false
    private var deleteOnClaimTrustChanged = false
    private var deleteOnClaimUnclaimed = false
    private var deleteOnClaimExpired = false
    private var deleteOnClaimResized = false
    private var deleteOnSubClaimCreated = false

    init {
        plugin.reloadManager.register(this)
        init()
    }

    private fun init() {
        val section = plugin.config.getConfigurationSection("integration.griefprevention") ?: MemoryConfiguration()
        whiteList = section.getBoolean("whitelist-mode")
        deleteOnClaimTrustChanged = section.getBoolean("delete-on-claim-trust-changed")
        deleteOnClaimUnclaimed = section.getBoolean("delete-on-claim-unclaimed")
        deleteOnClaimExpired = section.getBoolean("delete-on-claim-expired")
        deleteOnClaimResized = section.getBoolean("delete-on-claim-resized")
        deleteOnSubClaimCreated = section.getBoolean("delete-on-subclaim-created")
        val create = section.getString("create")
        createLimit = Flag.getFlag(create) ?: Flag.INVENTORY.also {
            // 不正な値のまま判定すると NPE になるため、既定値 INVENTORY で判定する
            plugin.logger.warning("Invalid GriefPrevention create check: $create, using INVENTORY")
        }
        // 再読み込みのたびに重複して積み上がらないよう、毎回作り直す
        tradeLimits = section.getStringList("trade").mapNotNull { Flag.getFlag(it) }
    }

    override val name: String
        get() = "GriefPrevention"

    override fun load() {
        registerListener()
    }

    override fun unload() {
        unregisterListener()
    }

    override fun canCreateShopHere(player: Player, location: Location): Boolean =
        checkPermission(player, location, listOf(createLimit))

    override fun canTradeShopHere(player: Player, location: Location): Boolean =
        checkPermission(player, location, tradeLimits)

    // We will check if the shop belongs to user whose permissions were changed.
    // It will remove a shop if the shop owner no longer has permission to build a shop there.
    // We will not delete the shops of the claim owner.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onClaimTrustChanged(event: TrustChangedEvent) {
        if (!deleteOnClaimTrustChanged) {
            return
        }
        if (event.isGiven && event.claimPermission == null) {
            return
        }
        if (createLimit.toClaimPermission().isGrantedBy(event.claimPermission)) {
            return
        }
        for (claim in event.claims) {
            handleClaimTrustChanged(claim.parent ?: claim, event)
        }
    }

    // Player can unclaim the main claim or the subclaim.
    // So we need to call either the handleMainClaimUnclaimedOrExpired or the handleSubClaimUnclaimed method.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onClaimUnclaimed(event: ClaimDeletedEvent) {
        if (!deleteOnClaimUnclaimed) {
            return
        }
        if (event.claim.parent == null) {
            handleMainClaimUnclaimedOrExpired(event.claim, "[SHOP DELETE] GP Integration: Single delete (Claim Unclaimed) #")
        } else {
            handleSubClaimUnclaimed(event.claim)
        }
    }

    // Since only the main claim expires, we will call the handleMainClaimUnclaimedOrExpired method.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onClaimExpired(event: ClaimExpirationEvent) {
        if (deleteOnClaimExpired) {
            handleMainClaimUnclaimedOrExpired(event.claim, "[SHOP DELETE] GP Integration: Single delete (Claim Expired) #")
        }
    }

    // Player can resize the main claim or the subclaim.
    // So we need to call either the handleMainClaimResized or the handleSubClaimResized method.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onClaimResized(event: ClaimChangeEvent) {
        if (!deleteOnClaimResized) {
            return
        }
        val oldClaim = event.from
        val newClaim = event.to
        if (oldClaim.parent == null) {
            handleMainClaimResized(oldClaim, newClaim)
        } else {
            handleSubClaimResized(oldClaim, newClaim)
        }
    }

    // Player can create subclaims inside a claim.
    // So if a subclaim is created that will contain, initially, shops from others players, then we will remove them.
    // Because they won't have, initially, permission to create a shop in that subclaim.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSubClaimCreated(event: ClaimCreatedEvent) {
        if (!deleteOnSubClaimCreated) {
            return
        }
        val claim = event.claim
        if (claim.parent == null) {
            return
        }
        val actor = Util.getSenderUniqueId(event.creator)
        forEachShopInClaim(claim) { shop ->
            if (shop.owner != claim.ownerID && claim.contains(shop.location, false, false)) {
                scheduleRemoval(shop, actor, "[$name Integration]Shop $shop deleted caused by [Single] SubClaim Created")
            }
        }
    }

    // Helper to the Claim Trust Changed Event Handler (to avoid duplicate code above)
    private fun handleClaimTrustChanged(claim: Claim, event: TrustChangedEvent) {
        val actor = Util.getSenderUniqueId(event.changer)
        val identifier = event.identifier
        forEachShopInClaim(claim) { shop ->
            if (shop.owner == claim.ownerID) {
                return@forEachShopInClaim
            }
            val owner = shop.owner.toString()
            val kind = when {
                identifier == owner -> "[Single]"
                identifier.contains(owner) -> "[Group]"
                identifier == "all" || identifier == "public" -> "[All/Public]"
                else -> return@forEachShopInClaim
            }
            scheduleRemoval(shop, actor, "[$name Integration]Shop $shop deleted caused by $kind Claim/SubClaim Trust Changed")
        }
    }

    // If it is the main claim, then we will delete all the shops that were inside of it.
    private fun handleMainClaimUnclaimedOrExpired(claim: Claim, logMessage: String) {
        forEachShopInClaim(claim) { shop ->
            if (claim.contains(shop.location, false, false)) {
                scheduleRemoval(shop, Util.getNilUniqueId(),
                    "[$name Integration]Shop $shop deleted caused by [System] Claim/SubClaim Unclaimed/Expired: $logMessage")
            }
        }
    }

    // If it is a subclaim, then we will not remove the shops of the main claim owner.
    // But we will remove all the others.
    private fun handleSubClaimUnclaimed(subClaim: Claim) {
        forEachShopInClaim(subClaim) { shop ->
            if (shop.owner != subClaim.ownerID && subClaim.contains(shop.location, false, false)) {
                scheduleRemoval(shop, Util.getNilUniqueId(), "[$name Integration]Shop $shop deleted caused by [Single] SubClaim Unclaimed")
            }
        }
    }

    // If it is a main claim, then we will remove the shops if the main claim was resized (size was decreased).
    // A shop will be removed if the old claim contains it but the new claim doesn't.
    private fun handleMainClaimResized(oldClaim: Claim, newClaim: Claim) {
        forEachShopInClaim(oldClaim) { shop ->
            if (oldClaim.contains(shop.location, false, false) && !newClaim.contains(shop.location, false, false)) {
                scheduleRemoval(shop, Util.getNilUniqueId(), "[$name Integration]Shop $shop deleted caused by [Single] Claim Resized: ")
            }
        }
    }

    // If it is a subclaim, then we will remove the shops in 2 situations.
    // We will never remove the shops of the claim owner.
    // We will remove a shop if the shop was inside the subclaim but now it is outside the subclaim.
    // We will remove a shop if the shop was outside the subclaim but now it is inside the subclaim.
    private fun handleSubClaimResized(oldClaim: Claim, newClaim: Claim) {
        handleSubClaimResizedHelper(oldClaim, newClaim)
        handleSubClaimResizedHelper(newClaim, oldClaim)
    }

    private fun handleSubClaimResizedHelper(claimVerifyChunks: Claim, claimVerifyShop: Claim) {
        forEachShopInClaim(claimVerifyChunks) { shop ->
            if (shop.owner != claimVerifyChunks.ownerID
                && claimVerifyChunks.contains(shop.location, false, false)
                && !claimVerifyShop.contains(shop.location, false, false)) {
                scheduleRemoval(shop, Util.getNilUniqueId(), "[$name Integration]Shop $shop deleted caused by [Single] SubClaim Resized: ")
            }
        }
    }

    /**
     * 区画の範囲に掛かるチャンクのショップを列挙する。
     * Claim#getChunks はチャンクを読み込むため使わず、境界座標からチャンク座標を求めてショップの索引だけを引く。
     */
    private inline fun forEachShopInClaim(claim: Claim, action: (Shop) -> Unit) {
        val lesser = claim.lesserBoundaryCorner
        val greater = claim.greaterBoundaryCorner
        val worldName = lesser.world?.name ?: return
        val shops = ArrayList<Shop>()
        for (chunkX in (lesser.blockX shr 4)..(greater.blockX shr 4)) {
            for (chunkZ in (lesser.blockZ shr 4)..(greater.blockZ shr 4)) {
                plugin.shopManager.getShops(worldName, chunkX, chunkZ)?.values?.let { shops.addAll(it) }
            }
        }
        shops.forEach(action)
    }

    /**
     * ショップのブロックを所有するリージョンで削除する（Folia）
     */
    private fun scheduleRemoval(shop: Shop, actor: UUID, reason: String) {
        val location = shop.location.clone()
        Util.mainThreadRun(location) {
            if (shop.isDeleted || plugin.shopManager.getShop(location, true) !== shop) {
                return@mainThreadRun
            }
            plugin.logEvent(ShopRemoveLog(actor, reason, shop.saveToInfoStorage()))
            shop.delete()
        }
    }

    private fun checkPermission(player: Player, location: Location, limits: List<Flag>): Boolean {
        if (!griefPrevention.claimsEnabledForWorld(location.world)) {
            return true
        }
        val claim = griefPrevention.dataStore.getClaimAt(location, false, false,
            griefPrevention.dataStore.getPlayerData(player.uniqueId).lastClaim) ?: return !whiteList
        return limits.all { it.check(claim, player) }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    internal enum class Flag {
        BUILD {
            override fun toClaimPermission(): ClaimPermission = ClaimPermission.Build
        },
        INVENTORY {
            override fun toClaimPermission(): ClaimPermission = ClaimPermission.Inventory
        },
        ACCESS {
            override fun toClaimPermission(): ClaimPermission = ClaimPermission.Access
        };

        fun check(claim: Claim, player: Player): Boolean = claim.checkPermission(player, toClaimPermission(), null) == null

        abstract fun toClaimPermission(): ClaimPermission

        companion object {
            @JvmStatic
            fun getFlag(flag: String?): Flag? = entries.firstOrNull { it.name.equals(flag, ignoreCase = true) }
        }
    }
}
