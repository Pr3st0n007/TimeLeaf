package com.timeleaf.ui.calendar

import android.content.Context

/**
 * Simple SharedPreferences-backed store for the set of calendar IDs the user
 * has chosen to hide in the calendar view. Kept intentionally tiny — no
 * DataStore dependency needed for a single-string-set preference.
 */
internal object CalendarFilterPrefs {
    private const val PREFS_NAME = "timeleaf_calendar_filter"
    private const val KEY_HIDDEN_IDS = "hidden_calendar_ids"
    private const val KEY_SELECTED_PEOPLE = "selected_people_ids"

    fun getSelectedPeople(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_SELECTED_PEOPLE, emptySet())
            ?.toSet() ?: emptySet()

    fun setSelectedPeople(context: Context, people: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_SELECTED_PEOPLE, people.toSet())
            .apply()
    }

    fun getShowTasks(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("show_tasks", true)

    fun setShowTasks(context: Context, showTasks: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("show_tasks", showTasks).apply()
    }

    fun getHiddenIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN_IDS, emptySet())
            ?.toSet() ?: emptySet()

    fun setHiddenIds(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_HIDDEN_IDS, ids)
            .apply()
    }
}
