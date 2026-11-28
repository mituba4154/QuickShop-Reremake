/*
 * This file is a part of project QuickShop, the name is ShopTransactionMessageContainer.kt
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
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import org.maxgamer.quickshop.localization.LocalizedMessagePair
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.MsgUtil
import java.lang.reflect.Type

/**
 * DB に保存する取引メッセージの入れ物。保存形式は `version` と `shopTransactionMessage` の 2 フィールド。
 */
class ShopTransactionMessageContainer private constructor(message: ShopTransactionMessage) {
    // 読み込み時の版判定用に JSON へ書き出す（従来どおり version を先に出力する）
    val version: Int = message.version
    private val shopTransactionMessage: ShopTransactionMessage = message

    fun getMessage(locale: String?): String = when (val message = shopTransactionMessage) {
        is ShopTransactionMessage.V1 -> message.message
        is ShopTransactionMessage.V2 -> message.message
        is ShopTransactionMessage.V3 -> message.message.getLocalizedMessage(locale)
        else -> ""
    }

    val hoverItemStr: String?
        get() = when (val message = shopTransactionMessage) {
            is ShopTransactionMessage.V2 -> message.hoverItem
            is ShopTransactionMessage.V3 -> message.hoverItem
            else -> null
        }

    fun getHoverText(locale: String?): String? = when (val message = shopTransactionMessage) {
        is ShopTransactionMessage.V2 -> message.hoverText
        is ShopTransactionMessage.V3 -> message.hoverText?.getLocalizedMessage(locale)
        else -> null
    }

    fun toJson(): String = JsonUtil.getGson().toJson(this)

    private class Deserializer : JsonDeserializer<ShopTransactionMessageContainer> {
        override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): ShopTransactionMessageContainer {
            val jsonObject = json.asJsonObject
            if (!jsonObject.has("shopTransactionMessage")) {
                // 旧形式（V2 をそのまま保存したもの）
                return ShopTransactionMessageContainer(context.deserialize(json, ShopTransactionMessage.V2::class.java))
            }
            val message = jsonObject.getAsJsonObject("shopTransactionMessage")
            // version の無いものはスナップショット版で保存された V3
            val type = when (val version = if (jsonObject.has("version")) jsonObject.get("version").asInt else 3) {
                1 -> ShopTransactionMessage.V1::class.java
                2 -> ShopTransactionMessage.V2::class.java
                3 -> ShopTransactionMessage.V3::class.java
                else -> throw JsonParseException("Unknown ShopTransactionMessage version +$version+!")
            }
            return ShopTransactionMessageContainer(context.deserialize<ShopTransactionMessage>(message, type))
        }
    }

    companion object {
        private val gson: Gson = GsonBuilder()
            .registerTypeAdapter(ShopTransactionMessageContainer::class.java, Deserializer())
            .create()

        @JvmStatic
        fun fromJson(json: String): ShopTransactionMessageContainer {
            try {
                if (MsgUtil.isJson(json)) {
                    return gson.fromJson(json, ShopTransactionMessageContainer::class.java)
                }
            } catch (ignored: Exception) {
            }
            // JSON でなければ V1 の平文
            return ShopTransactionMessageContainer(ShopTransactionMessage.V1(json))
        }

        @JvmStatic
        fun ofPlainStr(message: String): ShopTransactionMessageContainer =
            ShopTransactionMessageContainer(ShopTransactionMessage.V1(message))

        @JvmStatic
        fun ofStrWithItem(message: String, hoverItem: String?, hoverText: String?): ShopTransactionMessageContainer =
            ShopTransactionMessageContainer(ShopTransactionMessage.V2(message, hoverItem, hoverText))

        @JvmStatic
        fun ofLocalizedMessageWithItem(
            message: LocalizedMessagePair,
            hoverItem: String?,
            hoverText: LocalizedMessagePair?
        ): ShopTransactionMessageContainer =
            ShopTransactionMessageContainer(ShopTransactionMessage.V3(message, hoverItem, hoverText))
    }
}
