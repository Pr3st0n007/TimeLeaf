package com.timeleaf.data.db

import androidx.room.TypeConverter
import java.time.Instant
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class Converters {
    @TypeConverter
    fun fromStringList(value: List<String>?): String = Gson().toJson(value.orEmpty())

    @TypeConverter
    fun toStringList(value: String?): List<String> = if (value.isNullOrBlank()) emptyList()
        else Gson().fromJson<List<String>>(value, object : TypeToken<List<String>>() {}.type).orEmpty()

    @TypeConverter
    fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun toInstant(value: Long?): Instant? = value?.let { Instant.ofEpochMilli(it) }

    @TypeConverter
    fun fromIntList(value: List<Int>?): String =
        value?.joinToString(",") ?: ""

    @TypeConverter
    fun toIntList(value: String?): List<Int> =
        if (value.isNullOrBlank()) emptyList()
        else value.split(",").mapNotNull { it.trim().toIntOrNull() }
}
