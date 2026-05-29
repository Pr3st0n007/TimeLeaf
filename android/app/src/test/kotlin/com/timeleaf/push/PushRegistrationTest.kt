package com.timeleaf.push

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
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
    private lateinit var prefs: SharedPreferences
    private lateinit var bridge: FakeBridge

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        prefs = ctx.getSharedPreferences("push_registration_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        bridge = FakeBridge()
    }

    private fun newRegistration() = PushRegistration(ctx, prefs, bridge)

    @Test
    fun `no distributors installed yields NoDistributor`() {
        bridge.installed = emptyList()
        val reg = newRegistration()
        assertEquals(PushRegistration.Status.NoDistributor, reg.statusFlow.value)
        val after = reg.ensureRegistered()
        assertEquals(PushRegistration.Status.NoDistributor, after)
    }

    @Test
    fun `single distributor auto-selects and moves to Picking`() {
        bridge.installed = listOf("io.heckel.ntfy")
        val reg = newRegistration()
        val after = reg.ensureRegistered()
        assertEquals(PushRegistration.Status.Picking, after)
        assertEquals("io.heckel.ntfy", bridge.savedDistributor)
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
    fun `onRegistrationFailed moves to Failed with reason`() {
        bridge.installed = listOf("io.heckel.ntfy")
        val reg = newRegistration()
        reg.onRegistrationFailed("network")
        val s = reg.statusFlow.value as PushRegistration.Status.Failed
        assertEquals("network", s.reason)
    }

    @Test
    fun `onUnregistered clears endpoint and returns to Unregistered`() {
        bridge.installed = listOf("io.heckel.ntfy")
        bridge.savedDistributor = "io.heckel.ntfy"
        val reg = newRegistration()
        reg.onEndpointRegistered("https://x/topic")
        reg.onUnregistered()
        assertEquals(PushRegistration.Status.Unregistered, reg.statusFlow.value)
    }

    @Test
    fun `instanceId is stable across calls and persisted`() {
        val reg = newRegistration()
        val a = reg.instanceId()
        val b = reg.instanceId()
        assertEquals(a, b)
        val reg2 = newRegistration()
        assertEquals(a, reg2.instanceId())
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
