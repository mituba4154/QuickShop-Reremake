package org.maxgamer.quickshop.database

enum class DataTypeMapping(val mysql: String, val sqlite: String) {
    INT("integer", "integer"),
    BIGINT("bigint", "integer"),
    FLOAT("float", "float"),
    DOUBLE("double", "float"),
    VARCHAR("varchar", "varchar"),
    TEXT("text", "text"),
    LONGBLOB("longblob", "blob"),
    LONGTEXT("longtext", "text");
}
