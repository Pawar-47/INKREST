package com.inkrest.app.engine

enum class RecoveryVariant(val fileStem: String) {
    NATURAL("natural"),
    INK_ENHANCED("ink_enhanced"),
    PENCIL_ENHANCED("pencil_enhanced");

    companion object {
        fun fromStored(value: String): RecoveryVariant? = entries.firstOrNull { it.name == value }
    }
}
