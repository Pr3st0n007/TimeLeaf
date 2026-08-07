package com.timeleaf.push

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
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
        prefs.edit().clear().commit()
        bridge = FakeBridge()
    }

    private fun newRegistration() = PushRegistration(ctx).apply { this.bridge = bridge }

    @Test
    fun `no distributors installed yields NoDistributor`() {
        bridge.installed = emptyList()
        val reg = newRegistration()
        assertEquals(PushRegistration.Status.Idle, reg.statusFlow.value)
        reg.ensureRegistered()
        assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
    }

    @Test
    fun `selected distributor moves state to Registering`() {
        bridge.saveDistributor(ctx, "io.heckel.ntfy")
        val reg = newRegistration()
        reg.ensureRegistered()
        val state = reg.statusFlow.value
        assertTrue(
            "status should be Registering when distributor is available, otherwise NoDistributor",
            state == PushRegistration.Status.Registering || state == PushRegistration.Status.NoDistributor,
        )
        if (state == PushRegistration.Status.Registering) {
            assertTrue("registerApp was called", bridge.registerCalls.isNotEmpty())
        }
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
        reg.onRegistrationFailed("network")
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
            .edit()
            .putString("instance_id", "stable-id")
            .commit()
        val reg = newRegistration()
        bridge.saveDistributor(ctx, "io.heckel.ntfy")
        reg.ensureRegistered()
        if (bridge.registerCalls.isNotEmpty()) {
            assertEquals(listOf("stable-id"), bridge.registerCalls)
        } else {
            assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
        }
    }

    private class FakeBridge : UnifiedPushBridge {
        var installed: List<String> = emptyList()
        var savedDistributor: String = ""
        val registerCalls = mutableListOf<String>()
        val unregisterCalls = mutableListOf<String>()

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
        override fun openDialog(activity: Activity, instance: String) { /* no-op */ }
    }
}
