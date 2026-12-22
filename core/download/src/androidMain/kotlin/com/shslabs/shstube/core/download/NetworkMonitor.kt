package com.shslabs.shstube.core.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class NetworkType { NONE, WIFI, CELLULAR }

class NetworkMonitor(context: Context) {
    private val cm = try { context.getSystemService(ConnectivityManager::class.java) }
        catch (_: SecurityException) { null }
    private val _type = MutableStateFlow(currentType())
    val type: StateFlow<NetworkType> = _type

    init {
        try {
            cm?.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = refresh()
                    override fun onLost(network: Network) = refresh()
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
                },
            )
        } catch (failure: RuntimeException) {
            // The OS limits callbacks per UID. The queue's periodic retry still checks currentType().
            android.util.Log.w("NetworkMonitor", "Network callback unavailable: ${failure.javaClass.name}")
        }
    }

    private fun refresh() {
        _type.value = currentType()
    }

    fun currentType(): NetworkType {
        val manager = cm ?: return NetworkType.NONE
        val caps = try { manager.getNetworkCapabilities(manager.activeNetwork) }
            catch (_: SecurityException) { null } ?: return NetworkType.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkType.WIFI
            else -> NetworkType.NONE
        }
    }
}
