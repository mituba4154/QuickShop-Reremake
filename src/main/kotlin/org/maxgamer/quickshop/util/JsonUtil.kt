/*
 * This file is a part of project QuickShop, the name is JsonUtil.kt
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

package org.maxgamer.quickshop.util

import com.google.gson.ExclusionStrategy
import com.google.gson.FieldAttributes
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.internal.Streams
import com.google.gson.stream.JsonReader
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import java.io.Reader
import java.io.StringReader

/**
 * Utilities to prevent create Gson object in other place and reuse gson object in runtime
 *
 * @author Ghost_chu and sandtechnology, modified based on Lucko's Helper project
 */
object JsonUtil {
    private val REGULAR_GSON = Gson()
    private val STANDARD_GSON: Gson = baseBuilder().create()
    private val PRETTY_PRINT_GSON: Gson = baseBuilder().setPrettyPrinting().create()

    /*
     * Adventure 4.15 以降の populator は UUID を整数配列で書く型アダプターを登録する。サーバーが提供する Adventure の版で
     * 保存形式が変わり、上流の QuickShop や旧データの読み込み側が読めなくなるため、後から登録した [CompatibleUuidAdapter]
     * （後の登録が優先される）で上書きし、保存は常に従来の文字列形式にする。
     */
    private fun baseBuilder(): GsonBuilder = GsonComponentSerializer.gson().populator().apply(GsonBuilder())
        .registerTypeAdapter(java.util.UUID::class.java, CompatibleUuidAdapter)
        .enableComplexMapKeySerialization()
        .setExclusionStrategies(HiddenAnnotationExclusionStrategy())
        .serializeNulls()
        .disableHtmlEscaping()

    /** UUID を従来の文字列で書き、文字列と整数配列（Adventure 5 の既定）のどちらも読む */
    private object CompatibleUuidAdapter : com.google.gson.TypeAdapter<java.util.UUID>() {
        override fun write(out: com.google.gson.stream.JsonWriter, value: java.util.UUID?) {
            if (value == null) out.nullValue() else out.value(value.toString())
        }

        override fun read(reader: JsonReader): java.util.UUID? = when (reader.peek()) {
            com.google.gson.stream.JsonToken.NULL -> {
                reader.nextNull()
                null
            }
            com.google.gson.stream.JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                val parts = IntArray(4) { reader.nextInt() }
                reader.endArray()
                java.util.UUID(
                    (parts[0].toLong() shl 32) or (parts[1].toLong() and 0xFFFFFFFFL),
                    (parts[2].toLong() shl 32) or (parts[3].toLong() and 0xFFFFFFFFL)
                )
            }
            else -> java.util.UUID.fromString(reader.nextString())
        }
    }

    @JvmStatic
    fun regular(): Gson = REGULAR_GSON

    @JvmStatic
    fun standard(): Gson = STANDARD_GSON

    @JvmStatic
    fun getGson(): Gson = STANDARD_GSON

    @JvmStatic
    fun prettyPrinting(): Gson = PRETTY_PRINT_GSON

    @JvmStatic
    fun readObject(reader: Reader): JsonObject = JsonParser.parseReader(reader).asJsonObject

    @JvmStatic
    fun readElement(s: String): JsonElement = try {
        Streams.parse(JsonReader(StringReader(s)))
    } catch (_: LinkageError) {
        // Gson の内部 API が使えない環境向け
        JsonParser.parseString(s)
    }

    @JvmStatic
    fun readObject(s: String): JsonObject = readElement(s).asJsonObject

    @Deprecated("Use standard()", ReplaceWith("standard()"))
    @JvmStatic
    fun get(): Gson = standard()

    @Deprecated("Use prettyPrinting()", ReplaceWith("prettyPrinting()"))
    @JvmStatic
    fun getPrettyPrinting(): Gson = prettyPrinting()

    /**
     * このアノテーションを付けたフィールド・クラスは JSON に書き出さない。
     * （Java 版は保持期間が CLASS のままで実行時に効いていなかった）
     */
    @Retention(AnnotationRetention.RUNTIME)
    annotation class Hidden

    class HiddenAnnotationExclusionStrategy : ExclusionStrategy {
        override fun shouldSkipClass(clazz: Class<*>): Boolean = clazz.getDeclaredAnnotation(Hidden::class.java) != null

        override fun shouldSkipField(f: FieldAttributes): Boolean = f.getAnnotation(Hidden::class.java) != null
    }
}
