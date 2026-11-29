/*
 * This file is a part of project QuickShop, the name is ProviderContracts.kt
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

package org.maxgamer.quickshop.economy

import org.bukkit.plugin.RegisteredServiceProvider

/**
 * Folia で、非同期 API を持たない Vault 1 プロバイダーの同期 API を、QuickShop の決済キュー
 * （Folia ではグローバルリージョンの単一スレッド）から呼んでよいと確認できたものの一覧。
 *
 * プラグイン単位ではなく、実際に呼ぶ API（残高照会・入金・出金・口座確認）の実装を版ごとに確認して登録する。
 * 一覧に無いプロバイダー、確認していない版は、Folia では従来どおり決済を拒否する。
 */
object ProviderContracts {
    /** 確認済みの同期実行契約 */
    class SyncContract(
        val plugin: String,
        val versionPrefix: String,
        /** 管理者向けの根拠（文書・ログに出す） */
        val basis: String,
        /** プロバイダー自身の機能上の制約（スレッドとは別） */
        val limitation: String?
    )

    private val CONTRACTS = listOf(
        SyncContract(
            "ExyliaEconomy", "1.4.",
            "StoredCurrency changes balances inside its own monitor, keeps them in a ConcurrentHashMap and writes them " +
                "through an asynchronous store queue; the Vault bridge touches no world, entity or region state",
            "withdrawals are refused for accounts that are not loaded on this server (offline players)"
        )
    )

    /** [registration] を提供するプラグインと版に、確認済みの同期実行契約があれば返す */
    @JvmStatic
    fun foliaSyncContract(registration: RegisteredServiceProvider<*>): SyncContract? {
        val plugin = registration.plugin
        val version = plugin.pluginMeta.version
        return CONTRACTS.firstOrNull { it.plugin == plugin.name && version.startsWith(it.versionPrefix) }
    }
}
