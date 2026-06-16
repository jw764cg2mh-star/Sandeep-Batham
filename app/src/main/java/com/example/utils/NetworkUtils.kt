package com.example.utils

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

object NetworkUtils {
    /**
     * Gets the current IPv4 address of the device on Wi-Fi or Local Ethernet interface.
     */
    fun getLocalIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            // Prioritize Wi-Fi and common local adapters
            val sortedInterfaces = interfaces.sortedBy {
                val name = it.name.lowercase()
                when {
                    name.contains("wlan") || name.contains("ap") || name.contains("p2p") -> 1
                    name.contains("eth") -> 2
                    else -> 3
                }
            }

            for (networkInterface in sortedInterfaces) {
                // Ignore loopback and inactive interfaces
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                
                val addresses = Collections.list(networkInterface.inetAddresses)
                for (address in addresses) {
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        val ip = address.hostAddress ?: ""
                        // Exclude self-assigned local link-local (169.254.x.x) addresses
                        if (ip.isNotEmpty() && !ip.startsWith("169.254")) {
                            return ip
                        }
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
        return "127.0.0.1"
    }
}
