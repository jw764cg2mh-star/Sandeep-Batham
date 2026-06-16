package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NsdHelper(context: Context) {
    private val tag = "AirBridgeNSD"
    private val serviceType = "_airbridge._tcp."
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // List of active discovered nearby AirBridge devices
    data class DiscoveredDevice(
        val name: String,
        val hostAddress: String?,
        val port: Int,
        val fullUrl: String
    )

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    fun registerService(port: Int, deviceName: String) {
        unregisterService() // Ensure clean start

        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = "AirBridge-$deviceName"
            this.serviceType = this@NsdHelper.serviceType
            this.port = port
        }

        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.d(tag, "Service registered successfully: ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.e(tag, "Service registration failed: $errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                Log.d(tag, "Service unregistered: ${info.serviceName}")
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.e(tag, "Service unregistration failed: $errorCode")
            }
        }

        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (e: Exception) {
            Log.e(tag, "Error registering NSD: ${e.message}")
        }
    }

    fun unregisterService() {
        registrationListener?.let {
            try {
                nsdManager.unregisterService(it)
            } catch (e: Exception) {
                Log.e(tag, "Error unregistering NSD service: ${e.message}")
            }
            registrationListener = null
        }
    }

    fun startDiscovery() {
        stopDiscovery() // Ensure clean start
        _discoveredDevices.value = emptyList()

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(tag, "Discovery start failed: $errorCode")
                _isDiscovering.value = false
                try { nsdManager.stopServiceDiscovery(this) } catch (e: Exception) {}
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.e(tag, "Discovery stop failed: $errorCode")
                _isDiscovering.value = false
            }

            override fun onDiscoveryStarted(serviceType: String) {
                Log.d(tag, "Discovery started successfully")
                _isDiscovering.value = true
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.d(tag, "Discovery stopped")
                _isDiscovering.value = false
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                Log.d(tag, "Service found: ${serviceInfo.serviceName}")
                if (serviceInfo.serviceType != serviceType) {
                    Log.d(tag, "Unknown service type: ${serviceInfo.serviceType}")
                    return
                }

                // Resolve service details
                nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.e(tag, "Resolve failed for ${serviceInfo.serviceName}: $errorCode")
                    }

                    override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                        Log.d(tag, "Service resolved: ${resolvedInfo.serviceName}")
                        val host = resolvedInfo.host ?: return
                        val hostAddress = host.hostAddress ?: return

                        // Avoid discovering ourselves
                        val myName = resolvedInfo.serviceName ?: ""
                        
                        val cleanName = myName.replace("AirBridge-", "")
                        val device = DiscoveredDevice(
                            name = cleanName,
                            hostAddress = hostAddress,
                            port = resolvedInfo.port,
                            fullUrl = "http://$hostAddress:${resolvedInfo.port}/"
                        )

                        synchronized(this@NsdHelper) {
                            val currentList = _discoveredDevices.value.toMutableList()
                            if (currentList.none { it.name == device.name }) {
                                currentList.add(device)
                                _discoveredDevices.value = currentList
                            }
                        }
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                Log.d(tag, "Service lost: ${serviceInfo.serviceName}")
                val lostName = serviceInfo.serviceName?.replace("AirBridge-", "") ?: return
                synchronized(this@NsdHelper) {
                    val currentList = _discoveredDevices.value.toMutableList()
                    currentList.removeAll { it.name == lostName }
                    _discoveredDevices.value = currentList
                }
            }
        }

        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            Log.e(tag, "Error starting NSD discovery: ${e.message}")
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        discoveryListener?.let {
            try {
                nsdManager.stopServiceDiscovery(it)
            } catch (e: Exception) {
                Log.e(tag, "Error stopping NSD discovery: ${e.message}")
            }
            discoveryListener = null
        }
        _isDiscovering.value = false
    }
}
