package com.timeleaf.data.auth

import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Minimal in-memory [SharedPreferences] used by unit tests so we can exercise
 * [SessionStore] without spinning up Robolectric or the Android Keystore. Only
 * implements the surface area the production code touches (string get/put,
 * remove, clear, contains, and a no-op listener registry).
 */
internal class FakeSharedPreferences : SharedPreferences {
    private val map = ConcurrentHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(map)

    override fun getString(key: String, defValue: String?): String? =
        map[key] as? String ?: defValue

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? {
        @Suppress("UNCHECKED_CAST")
        return (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    }

    override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        map[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = map.containsKey(key)

    override fun edit(): SharedPreferences.Editor = FakeEditor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class FakeEditor : SharedPreferences.Editor {
        private val pending = mutableListOf<() -> Unit>()
        private var clearAll = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            pending += { if (value == null) map.remove(key) else map[key] = value }
        }

        override fun putStringSet(
            key: String,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = apply {
            pending += { if (values == null) map.remove(key) else map[key] = values.toSet() }
        }

        override fun putInt(key: String, value: Int): SharedPreferences.Editor =
            apply { pending += { map[key] = value } }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor =
            apply { pending += { map[key] = value } }

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor =
            apply { pending += { map[key] = value } }

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
            apply { pending += { map[key] = value } }

        override fun remove(key: String): SharedPreferences.Editor =
            apply { pending += { map.remove(key) } }

        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

        override fun commit(): Boolean { apply(); return true }

        override fun apply() {
            if (clearAll) map.clear()
            pending.forEach { it() }
            pending.clear()
            clearAll = false
        }
    }
}
