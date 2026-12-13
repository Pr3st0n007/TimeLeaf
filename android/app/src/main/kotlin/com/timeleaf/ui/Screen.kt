package com.timeleaf.ui

import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

/**
 * Every navigation destination of the app. Property names are the argument names a
 * destination's SavedStateHandle exposes (e.g. `eventId`, `calendarId`).
 */
sealed interface Screen {
    @Serializable data object Splash : Screen
    @Serializable data object Login : Screen
    @Serializable data object Register : Screen
    @Serializable data object Setup : Screen

    /** The Calendar tab and start destination. */
    @Serializable data object Calendar : Screen

    /** The calendar opened at a date by a widget or `timeleaf://calendar` link. */
    @Serializable
    data class CalendarDate(
        val date: String? = null,
        val create: Boolean = false,
        val openDay: Boolean = false,
        val monthView: Boolean = false,
    ) : Screen

    /** The calendar with one event's preview opened (`timeleaf://event/<id>`). */
    @Serializable data class CalendarEvent(val eventId: String) : Screen

    @Serializable
    data class EventDetail(
        val eventId: String,
        val notificationId: String? = null,
        val notificationOwner: String? = null,
        val occurrenceStart: String? = null,
        val widgetDate: String? = null,
        val fromNotification: Boolean = false,
    ) : Screen

    @Serializable data object Tasks : Screen

    /** The task board with one task opened. */
    @Serializable
    data class Task(
        val taskId: String,
        val notificationId: String? = null,
        val notificationOwner: String? = null,
        val fromNotification: Boolean = false,
    ) : Screen

    @Serializable data object Keep : Screen
    @Serializable data object Notifications : Screen
    @Serializable data object Settings : Screen
    @Serializable data object Profile : Screen
    @Serializable data object Appearance : Screen
    @Serializable data object PushNotifications : Screen
    @Serializable data object People : Screen
    @Serializable data class PersonDetail(val personId: String) : Screen
    @Serializable data class GroupDetail(val groupId: String) : Screen

    @Serializable
    data class Calendars(
        val notificationId: String? = null,
        val notificationOwner: String? = null,
        val notificationInvite: String? = null,
        val notificationCalendar: String? = null,
        val fromInbox: Boolean = false,
    ) : Screen

    @Serializable data object Admin : Screen

    @Serializable
    data class CalendarDetail(
        val calendarId: String,
        val notificationId: String? = null,
        val notificationOwner: String? = null,
    ) : Screen
}

private val screenTypes: List<KClass<out Screen>> = listOf(
    Screen.Splash::class,
    Screen.Login::class,
    Screen.Register::class,
    Screen.Setup::class,
    Screen.Calendar::class,
    Screen.CalendarDate::class,
    Screen.CalendarEvent::class,
    Screen.EventDetail::class,
    Screen.Tasks::class,
    Screen.Task::class,
    Screen.Keep::class,
    Screen.Notifications::class,
    Screen.Settings::class,
    Screen.Profile::class,
    Screen.Appearance::class,
    Screen.PushNotifications::class,
    Screen.People::class,
    Screen.PersonDetail::class,
    Screen.GroupDetail::class,
    Screen.Calendars::class,
    Screen.Admin::class,
    Screen.CalendarDetail::class,
)

/** The [Screen] type this destination was registered for, or null for a foreign destination. */
internal fun NavDestination.screenType(): KClass<out Screen>? = screenTypes.firstOrNull { hasRoute(it) }

/** Screens shown before a session exists; they have no bottom bar and defer incoming links. */
internal val authScreenTypes: Set<KClass<out Screen>> = setOf(
    Screen.Splash::class,
    Screen.Login::class,
    Screen.Register::class,
    Screen.Setup::class,
)

private val calendarTabScreenTypes: Set<KClass<out Screen>> = setOf(
    Screen.Calendar::class,
    Screen.CalendarDate::class,
    Screen.CalendarEvent::class,
    Screen.EventDetail::class,
)

private val settingsTabScreenTypes: Set<KClass<out Screen>> = setOf(
    Screen.Settings::class,
    Screen.Profile::class,
    Screen.Appearance::class,
    Screen.PushNotifications::class,
    Screen.People::class,
    Screen.PersonDetail::class,
    Screen.GroupDetail::class,
    Screen.Calendars::class,
    Screen.Admin::class,
    Screen.CalendarDetail::class,
)

/** The bottom-bar tab highlighted while [current] is shown. */
internal fun selectedBottomNavigationTab(current: KClass<out Screen>?): KClass<out Screen>? = when (current) {
    in settingsTabScreenTypes -> Screen.Settings::class
    Screen.Task::class -> Screen.Tasks::class
    in calendarTabScreenTypes -> Screen.Calendar::class
    else -> current
}

internal fun shouldHandleBottomNavigationClick(
    current: KClass<out Screen>?,
    tab: KClass<out Screen>,
): Boolean {
    if (current == tab) return false
    if (tab != Screen.Settings::class) return true
    if (selectedBottomNavigationTab(current) != Screen.Settings::class) return true
    return current == Screen.Calendars::class || current == Screen.CalendarDetail::class
}

/** Screens that draw their own header and therefore consume the app Scaffold's insets. */
internal fun consumesAppInsets(current: KClass<out Screen>?): Boolean =
    current == Screen.Tasks::class ||
        current == Screen.Keep::class ||
        current == Screen.Notifications::class ||
        current == Screen.EventDetail::class ||
        current in settingsTabScreenTypes

/** The main screen placed beneath an externally opened [target] on a cold start. */
internal fun externalNavigationRoot(target: Screen): Screen = when (target) {
    is Screen.Tasks, is Screen.Task -> Screen.Tasks
    is Screen.Calendars, is Screen.CalendarDetail -> Screen.Calendars()
    else -> Screen.Calendar
}
