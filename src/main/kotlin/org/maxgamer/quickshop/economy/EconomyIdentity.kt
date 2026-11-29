/*
 * This file is a part of project QuickShop, the name is EconomyIdentity.kt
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

import com.google.gson.JsonObject
import org.bukkit.Bukkit
import org.maxgamer.quickshop.api.economy.EconomyCore

/**
 * 決済を処理した経済サービスの識別情報。取引記録に保存し、補償・管理者返金・起動時の復旧で
 * 「同じ経済サービスか」を判定する。
 *
 * [stableKey] は再起動後も変わらない部分（アダプター、提供プラグイン名、提供クラス）だけで作る。
 * プラグインのバージョンや非同期経路の有無は記録するが、照合には使わない（更新後の返金を妨げないため）。
 * 照合できない、または一致しない場合は自動復旧を行わない。
 */
data class EconomyIdentity(
    val adapter: String,
    val plugin: String?,
    val pluginVersion: String?,
    val provider: String?,
    val asynchronous: Boolean
) {
    val stableKey: String
        get() = listOf(adapter, plugin.orEmpty(), provider.orEmpty()).joinToString("|")

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("adapter", adapter)
        addProperty("plugin", plugin)
        addProperty("pluginVersion", pluginVersion)
        addProperty("provider", provider)
        addProperty("asynchronous", asynchronous)
    }

    override fun toString(): String =
        "$adapter(${plugin ?: "-"} ${pluginVersion ?: "-"}, ${provider ?: "-"}${if (asynchronous) ", async" else ""})"

    companion object {
        /** 現在 [core] が使っている経済サービスを識別する。Vault のサービスが未登録なら null */
        @JvmStatic
        fun of(core: EconomyCore?): EconomyIdentity? {
            if (core == null) return null
            if (core is Economy_Vault) {
                val binding = core.currentBinding() ?: return null
                return of(core, binding)
            }
            val owner = when (core) {
                is Economy_TNE -> Bukkit.getPluginManager().getPlugin("TheNewEconomy")
                is Economy_GemsEconomy -> Bukkit.getPluginManager().getPlugin("GemsEconomy")
                else -> null
            }
            return EconomyIdentity(core.name, owner?.name, owner?.pluginMeta?.version, core.javaClass.name, false)
        }

        internal fun of(core: Economy_Vault, binding: Economy_Vault.ProviderBinding): EconomyIdentity {
            val registration = binding.registration
            return EconomyIdentity(
                core.name, registration.plugin.name, registration.plugin.pluginMeta.version,
                providerName(registration.provider.javaClass), binding.asynchronous != null
            )
        }

        /**
         * 提供クラスの識別名。動的プロキシ（ExyliaEconomy の Vault 連携など）のクラス名は起動ごとに変わり得るので、
         * 実装するインターフェース名で表す。
         */
        private fun providerName(type: Class<*>): String =
            if (java.lang.reflect.Proxy.isProxyClass(type)) "proxy(" + type.interfaces.joinToString(",") { it.name } + ")"
            else type.name

        /** 記録から復元する。必要な項目が無い旧形式の記録は null */
        @JvmStatic
        fun fromJson(json: JsonObject?): EconomyIdentity? {
            if (json == null) return null
            val adapter = json.get("adapter")?.takeUnless { it.isJsonNull }?.asString ?: return null
            fun text(key: String) = json.get(key)?.takeUnless { it.isJsonNull }?.asString
            return EconomyIdentity(adapter, text("plugin"), text("pluginVersion"), text("provider"),
                json.get("asynchronous")?.takeUnless { it.isJsonNull }?.asBoolean ?: false)
        }
    }
}
