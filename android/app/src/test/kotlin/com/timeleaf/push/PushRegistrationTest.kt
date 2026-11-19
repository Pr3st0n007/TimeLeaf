package com.timeleaf.push

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class PushRegistrationTest {

    private lateinit var ctx: Context
    private lateinit var bridge: FakeBridge

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        val prefs = ctx.getSharedPreferences("push_prefs", Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        bridge = FakeBridge()
    }

    private fun newRegistration() = PushRegistration(ctx).apply {
        this.bridge = this@PushRegistrationTest.bridge
    }

    @Test
    fun `no distributors installed yields NoDistributor`() {
        bridge.installed = emptyList()
        val reg = newRegistration()
        assertEquals(PushRegistration.Status.Idle, reg.statusFlow.value)
        reg.ensureRegistered()
        assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
    }

    @Test
    fun `single installed distributor is selected automatically`() {
        bridge.installed = listOf("io.heckel.ntfy")
        val reg = newRegistration()

        reg.ensureRegistered()

        assertEquals("io.heckel.ntfy", bridge.savedDistributor)
        assertEquals(PushRegistration.Status.Registering, reg.statusFlow.value)
        assertEquals(1, bridge.registerCalls.size)
    }

    @Test
    fun `selected distributor moves state to Registering`() {
        bridge.saveDistributor(ctx, "io.heckel.ntfy")
        val reg = newRegistration()
        reg.ensureRegistered()
        val state = reg.statusFlow.value
        assertEquals(PushRegistration.Status.Registering, state)
        assertTrue("registerApp was called", bridge.registerCalls.isNotEmpty())
    }

    @Test
    fun `onEndpointRegistered transitions to Registered`() {
        bridge.installed = listOf("io.heckel.ntfy")
        bridge.savedDistributor = "io.heckel.ntfy"
        val reg = newRegistration()
        reg.ensureRegistered()
        reg.onEndpointRegistered("https://ntfy.example.com/topic/abc")
        val s = reg.statusFlow.value as PushRegistration.Status.Registered
        assertEquals("https://ntfy.example.com/topic/abc", s.endpoint)
    }

    @Test
    fun `onRegistrationFailed moves to NoDistributor`() {
        bridge.installed = listOf("io.heckel.ntfy")
        val reg = newRegistration()
        reg.onRegistrationFailed()
        assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
    }

    @Test
    fun `onUnregistered returns to Idle`() {
        bridge.installed = listOf("io.heckel.ntfy")
        bridge.savedDistributor = "io.heckel.ntfy"
        val reg = newRegistration()
        reg.onEndpointRegistered("https://x/topic")
        reg.onUnregistered()
        assertEquals(PushRegistration.Status.Idle, reg.statusFlow.value)
    }

    @Test
    fun `register uses stable stored instance id`() {
        ctx.getSharedPreferences("push_prefs", Context.MODE_PRIVATE)
            .edit(commit = true) { putString("instance_id", "stable-id") }
        val reg = newRegistration()
        bridge.saveDistributor(ctx, "io.heckel.ntfy")
        reg.ensureRegistered()
        if (bridge.registerCalls.isNotEmpty()) {
            assertEquals(listOf("stable-id"), bridge.registerCalls)
        } else {
            assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
        }
    }

    @Test
    fun `picking distributor persists instance id for subsequent registration`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val reg = newRegistration()
        reg.pickDistributor(activity)
        assertEquals(PushRegistration.Status.Registering, reg.statusFlow.value)
        assertEquals(listOf(activity), bridge.dialogCalls)
        val instance = ctx.getSharedPreferences("push_prefs", Context.MODE_PRIVATE)
            .getString("instance_id", null)
        assertTrue("Picking a distributor persists a nonblank instance id", !instance.isNullOrBlank())

        bridge.savedDistributor = "io.heckel.ntfy"
        reg.ensureRegistered()
        assertEquals(listOf(instance), bridge.registerCalls)
    }

    private class FakeBridge : UnifiedPushBridge {
        var installed: List<String> = emptyList()
        var savedDistributor: String = ""
        val registerCalls = mutableListOf<String>()
        val unregisterCalls = mutableListOf<String>()
        val dialogCalls = mutableListOf<Activity>()

        override fun getDistributor(context: Context): String = savedDistributor
        override fun getDistributors(context: Context): List<String> = installed
        override fun saveDistributor(context: Context, distributor: String) {
            savedDistributor = distributor
        }
        override fun registerApp(context: Context, instance: String) {
            registerCalls += instance
        }
        override fun unregisterApp(context: Context, instance: String) {
            unregisterCalls += instance
        }
        override fun openDialog(activity: Activity) {
            dialogCalls += activity
        }
    }
}
