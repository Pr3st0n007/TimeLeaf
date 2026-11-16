package com.timeleaf.ui.widgets

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MonthWidgetConnectivityTest {
    @Test
    fun `validated active internet is required to consider the widget online`() {
        val connectivityManager = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        var validated = false
        every { connectivityManager.activeNetwork } returns network
        every { connectivityManager.getNetworkCapabilities(network) } returns capabilities
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } answers { validated }

        assertFalse(hasValidatedInternet(connectivityManager))

        validated = true
        assertTrue(hasValidatedInternet(connectivityManager))

        every { connectivityManager.activeNetwork } returns null
        assertFalse(hasValidatedInternet(connectivityManager))
    }

    @Test
    fun `connectivity monitor reports only online state transitions`() {
        val connectivityManager = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        val callbackSlot = slot<ConnectivityManager.NetworkCallback>()
        val states = mutableListOf<Boolean>()
        var activeNetwork: Network? = null
        var validated = false
        every { connectivityManager.registerDefaultNetworkCallback(capture(callbackSlot)) } returns Unit
        every { connectivityManager.activeNetwork } answers { activeNetwork }
        every { connectivityManager.getNetworkCapabilities(network) } returns capabilities
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } answers { validated }

        MonthWidgetConnectivityMonitor(connectivityManager) { states += it }.start()
        assertEquals(listOf(false), states)

        activeNetwork = network
        validated = true
        callbackSlot.captured.onCapabilitiesChanged(network, capabilities)
        callbackSlot.captured.onCapabilitiesChanged(network, capabilities)
        assertEquals(listOf(false, true), states)

        activeNetwork = null
        callbackSlot.captured.onLost(network)
        assertEquals(listOf(false, true, false), states)
    }
}
