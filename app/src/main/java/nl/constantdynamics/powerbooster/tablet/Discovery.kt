package nl.constantdynamics.powerbooster.tablet

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import kotlin.coroutines.resume

/** Finds Tep tablets in the home network (mDNS / DNS-SD, service type `_tep._tcp`). */
class Discovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)

    /** Addresses ("host:port") of the Teps that answered within [timeoutMs]. */
    suspend fun find(timeoutMs: Long = 4_000): List<String> {
        val nsd = nsd ?: return emptyList()
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { found.close() }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        }
        val out = LinkedHashSet<String>()
        try {
            nsd.discoverServices(PbLan.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            return emptyList()
        }
        try {
            withTimeoutOrNull(timeoutMs) {
                for (info in found) {
                    // One resolve at a time: older Android versions refuse a second while one runs.
                    withTimeoutOrNull(2_500) { resolve(nsd, info) }?.let { out += it }
                }
            }
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
        return out.toList()
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): String? = suspendCancellableCoroutine { cont ->
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) { if (cont.isActive) cont.resume(null) }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = pickHost(info)
                    if (cont.isActive) cont.resume(host?.let { "${it.hostAddress}:${info.port}" })
                }
            })
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    @Suppress("DEPRECATION")
    private fun pickHost(info: NsdServiceInfo): InetAddress? {
        val all = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
        return all.firstOrNull { it is Inet4Address } ?: all.firstOrNull()?.takeIf { !it.isLinkLocalAddress }
    }
}
