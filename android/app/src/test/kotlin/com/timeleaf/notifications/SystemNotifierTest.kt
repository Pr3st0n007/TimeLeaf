package com.timeleaf.notifications

import android.Manifest
import android.app.Application
import android.app.Notification as SystemNotification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.timeleaf.data.repository.Notification
import com.timeleaf.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-rUS")
@SdkSuppress(minSdkVersion = 33)
class SystemNotifierTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager
    private lateinit var notifier: SystemNotifier

    private val now = 1_800_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifier = SystemNotifier(context)
    }

    @Test
    fun `task reminder alarm is shown once and opens the task`() {
        val shown = notifier.postLocalReminder(
            "task", "task-1", "Buy milk", null, triggerAtMs = now, ownerUserId = "user-1", nowMs = now,
        )
        val repeated = notifier.postLocalReminder("task", "task-1", "Buy milk", null, triggerAtMs = now, nowMs = now)

        assertTrue(shown)
        assertFalse(repeated)
        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("reminders", posted.channelId)
        assertEquals("Buy milk", posted.title())
        assertEquals(context.getString(com.timeleaf.R.string.notification_body_task_reminder), posted.text())
        val launch = shadowOf(posted.contentIntent).savedIntent
        assertTrue(launch.getBooleanExtra(MainActivity.EXTRA_LOCAL_REMINDER, false))
        assertEquals("task", launch.getStringExtra(MainActivity.EXTRA_TARGET_TYPE))
        assertEquals("task-1", launch.getStringExtra(MainActivity.EXTRA_TARGET_ID))
        assertEquals("user-1", launch.getStringExtra(MainActivity.EXTRA_NOTIFICATION_OWNER))
    }

    @Test
    fun `event reminder from the inbox matches the local alarm wording and replaces it`() {
        val startsAt = now + 5 * 60_000L
        notifier.postLocalReminder("event", "event-1", "Dentist", startsAt, triggerAtMs = now, nowMs = now)
        notifier.post(inboxEntry(type = "reminder", title = "Dentist", occurrenceStart = startsAt), nowMs = now)

        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("Dentist", posted.title())
        assertEquals("Starts in 5 min", posted.text())
    }

    @Test
    fun `lock screen version never contains the item title`() {
        notifier.post(inboxEntry(type = "new_event", title = "Surprise party"), nowMs = now)

        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("updates", posted.channelId)
        assertEquals("New event", posted.title())
        assertEquals("Surprise party", posted.text())
        assertEquals(SystemNotification.VISIBILITY_PRIVATE, posted.visibility)
        assertEquals("New event", posted.publicVersion.title())
        assertEquals("A new event was added to one of your calendars.", posted.publicVersion.text())
    }

    @Test
    fun `channels follow urgency and the legacy push channel is removed`() {
        manager.createNotificationChannel(
            android.app.NotificationChannel("push", "Push notifications", NotificationManager.IMPORTANCE_HIGH),
        )

        notifier.ensureChannels()

        assertNull(manager.getNotificationChannel("push"))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("reminders").importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, manager.getNotificationChannel("invitations").importance)
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel("activity").importance)
        assertEquals(NotificationChannelSpec.INVITATIONS, NotificationType.fromWire("invite").channel)
        assertEquals(NotificationChannelSpec.ACTIVITY, NotificationType.fromWire("comment").channel)
        assertEquals(NotificationType.OTHER, NotificationType.fromWire("something_new"))
    }

    @Test
    fun `a reminder that could not be shown can be delivered again`() {
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notifier.postLocalReminder("event", "event-1", "Dentist", now, triggerAtMs = now, nowMs = now)

        assertTrue(shadowOf(manager).allNotifications.isEmpty())
        assertTrue(notifier.claimReminder("event", "event-1", now, now))
    }

    @Test
    fun `reset clears the tray and forgets shown reminders`() {
        notifier.postLocalReminder("event", "event-1", "Dentist", now, triggerAtMs = now, nowMs = now)

        notifier.reset()

        assertTrue(shadowOf(manager).allNotifications.isEmpty())
        assertTrue(notifier.claimReminder("event", "event-1", now, now))
    }

    private fun inboxEntry(type: String, title: String, occurrenceStart: Long? = null) = Notification(
        id = "10000000-0000-4000-8000-000000000001",
        type = type,
        title = title,
        body = "",
        createdAt = now,
        readAt = null,
        eventId = "event-1",
        calendarId = null,
        ownerUserId = "10000000-0000-4000-8000-000000000002",
        targetType = "event",
        targetId = "event-1",
        occurrenceStart = occurrenceStart,
    )

    private fun SystemNotification.title(): String? =
        extras.getCharSequence(SystemNotification.EXTRA_TITLE)?.toString()

    private fun SystemNotification.text(): String? =
        extras.getCharSequence(SystemNotification.EXTRA_TEXT)?.toString()
}
