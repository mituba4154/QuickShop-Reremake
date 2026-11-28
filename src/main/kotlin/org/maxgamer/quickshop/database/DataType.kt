package org.maxgamer.quickshop.database

import org.apache.commons.lang3.Validate

/**
 * 列の型定義。Java 版と同じく公開フィールドと getter の両方を提供する。
 */
class DataType {
    @JvmField
    var datatype: DataTypeMapping

    @JvmField
    var length: Int?

    @JvmField
    var defaultValue: Any?

    constructor(type: DataTypeMapping, length: Int?, defaultValue: Any) {
        this.datatype = type
        this.length = checkLength(length)
        this.defaultValue = defaultValue
    }

    constructor(type: DataTypeMapping, length: Int?) {
        this.datatype = type
        this.length = checkLength(length)
        this.defaultValue = null
    }

    constructor(type: DataTypeMapping, defaultValue: Any) {
        this.datatype = type
        this.length = null
        this.defaultValue = defaultValue
    }

    constructor(type: DataTypeMapping) {
        this.datatype = type
        this.length = null
        this.defaultValue = null
    }

    fun getDatatype(): DataTypeMapping = datatype

    fun getLength(): Int? = length

    fun getDefaultValue(): Any? = defaultValue

    private companion object {
        fun checkLength(length: Int?): Int? {
            if (length != null) {
                Validate.isTrue(length > 1, "Field length cannot be negative or zero.")
            }
            return length
        }
    }
}
