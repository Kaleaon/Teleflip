package com.teleflip.app.notifications

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class TeleFlipNotificationServiceTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        TelegramManager.resetInstance()
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
    }

    @Test
    fun testForegroundServiceAnchorsTelegramManagerSingleton() {
        val manager = TelegramManager.getInstance(mockContext)
        assertNotNull("TelegramManager instance must be initialized", manager)

        val sameManager = TelegramManager.getInstance(mockContext)
        assertEquals("Service and Application share the exact same TelegramManager instance", manager, sameManager)
    }

    @Test
    fun testSetNetworkType_forwardsToTdClient() {
        val manager = TelegramManager.getInstance(mockContext)
        val mockClient = mock(Client::class.java)
        manager.setTdClientForTesting(mockClient)

        manager.setNetworkType(TdApi.NetworkTypeWiFi())

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient).send(captor.capture(), any())
        val req = captor.value
        assertTrue("Request must be TdApi.SetNetworkType", req is TdApi.SetNetworkType)
        val networkReq = req as TdApi.SetNetworkType
        assertTrue("Network type should be NetworkTypeWiFi", networkReq.type is TdApi.NetworkTypeWiFi)
    }

    @Test
    fun testSetNetworkType_deduplicatesIdenticalTypeAndResetsOnClientRestart() {
        val manager = TelegramManager.getInstance(mockContext)
        val firstClient = mock(Client::class.java)
        manager.setTdClientForTesting(firstClient)

        manager.setNetworkType(TdApi.NetworkTypeWiFi())
        manager.setNetworkType(TdApi.NetworkTypeWiFi())
        verify(firstClient, times(1)).send(any(), any())

        manager.setNetworkType(TdApi.NetworkTypeMobile())
        manager.setNetworkType(TdApi.NetworkTypeMobile())
        verify(firstClient, times(2)).send(any(), any())

        // Resetting or replacing tdClient clears the deduplication cache
        manager.setTdClientForTesting(null)
        val restartedClient = mock(Client::class.java)
        manager.setTdClientForTesting(restartedClient)

        manager.setNetworkType(TdApi.NetworkTypeMobile())
        manager.setNetworkType(TdApi.NetworkTypeMobile())
        verify(restartedClient, times(1)).send(any(), any())
    }

    @Test
    fun testOnCapabilitiesChanged_usesPassedCapabilitiesDeduplicatesAndCachesTelephonyManager() {
        val manager = TelegramManager.getInstance(mockContext)
        val mockClient = mock(Client::class.java)
        manager.setTdClientForTesting(mockClient)

        val cm = mock(ConnectivityManager::class.java)
        val tm = mock(TelephonyManager::class.java)
        val network = mock(Network::class.java)
        val wifiCaps = mockCapabilities(transport = NetworkCapabilities.TRANSPORT_WIFI)
        val cellCaps = mockCapabilities(transport = NetworkCapabilities.TRANSPORT_CELLULAR)
        `when`(tm.isNetworkRoaming).thenReturn(false)
        `when`(cm.activeNetwork).thenReturn(network)
        `when`(cm.getNetworkCapabilities(network)).thenReturn(wifiCaps)

        val service = spy(TeleFlipNotificationService())
        doReturn(mockContext).`when`(service).applicationContext
        doReturn(cm).`when`(service).getSystemService(Context.CONNECTIVITY_SERVICE)
        doReturn(tm).`when`(service).getSystemService(Context.TELEPHONY_SERVICE)

        service.registerNetworkCallback()

        val callbackCaptor = ArgumentCaptor.forClass(ConnectivityManager.NetworkCallback::class.java)
        verify(cm).registerDefaultNetworkCallback(callbackCaptor.capture())
        val callback = callbackCaptor.value

        // Initial registration sent Wi-Fi once
        verify(mockClient, times(1)).send(any(), any())
        clearInvocations(cm)

        // Repeated identical Wi-Fi capability changes should not re-query ConnectivityManager or resend RPC
        callback.onCapabilitiesChanged(network, wifiCaps)
        callback.onCapabilitiesChanged(network, wifiCaps)
        verify(cm, never()).activeNetwork
        verify(cm, never()).getNetworkCapabilities(any())
        verify(mockClient, times(1)).send(any(), any())

        // Switching to cellular dispatches once, and repeated cellular updates reuse cached TelephonyManager
        callback.onCapabilitiesChanged(network, cellCaps)
        callback.onCapabilitiesChanged(network, cellCaps)
        verify(cm, never()).activeNetwork
        verify(cm, never()).getNetworkCapabilities(any())
        verify(service, times(1)).getSystemService(Context.TELEPHONY_SERVICE)
        verify(mockClient, times(2)).send(any(), any())

        // Switching to roaming cellular dispatches MobileRoaming without re-looking up TelephonyManager
        `when`(tm.isNetworkRoaming).thenReturn(true)
        callback.onCapabilitiesChanged(network, cellCaps)
        verify(service, times(1)).getSystemService(Context.TELEPHONY_SERVICE)
        verify(mockClient, times(3)).send(any(), any())

        val reqCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, times(3)).send(reqCaptor.capture(), any())
        val sentTypes = reqCaptor.allValues.map { (it as TdApi.SetNetworkType).type }
        assertTrue(sentTypes[0] is TdApi.NetworkTypeWiFi)
        assertTrue(sentTypes[1] is TdApi.NetworkTypeMobile)
        assertTrue(sentTypes[2] is TdApi.NetworkTypeMobileRoaming)
    }

    private fun mockCapabilities(
        transport: Int,
        hasInternet: Boolean = true,
    ): NetworkCapabilities {
        val caps = mock(NetworkCapabilities::class.java)
        `when`(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)).thenReturn(hasInternet)
        `when`(caps.hasTransport(transport)).thenReturn(true)
        return caps
    }
}
