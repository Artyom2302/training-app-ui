package com.example.kbell.ai

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** Text of a field, or null when it is missing, null, or a boolean. */
internal fun JsonObject.text(key: String): String? = when (val value = this[key]) {
    is JsonPrimitive -> if (value is JsonNull || value.booleanOrNull != null) null else value.content
    else -> null
}

/** Integer of a field; 0 when it is missing or not a number. Decimals and numeric strings pass. */
internal fun JsonObject.int(key: String): Int = intOrNull(key) ?: 0

/** Integer of a field, or null when it is missing or not a number. Decimals and numeric strings pass. */
internal fun JsonObject.intOrNull(key: String): Int? = when (val value = this[key]) {
    is JsonPrimitive -> if (value is JsonNull) null else value.intOrNull ?: value.content.trim().toDoubleOrNull()?.toInt()
    else -> null
}
