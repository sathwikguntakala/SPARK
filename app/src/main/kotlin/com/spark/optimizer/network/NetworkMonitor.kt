package com.spark.optimizer.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.TelephonyManager
import com.spark.core.metric.Metric
import com.spark.core.metric.metricOf
import com.spark.core.parse.HostValidator
import com.spark.core.parse.PingParser
import com.spark.core.parse.PingSummary
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

data class NetworkStatus(
    val connected: Boolean,
    val type: String,
    val validated: Boolean = false,
    val metered: Boolean = false,
    val vpn: Boolean = false,
    /** Android's own estimate for the link, not a speed test. */
    val linkDownMbps: Metric<Float> = Metric.Unavailable("Not connected."),
    val signalDbm: Metric<Int> = Metric.Unavailable("Not connected."),
)

enum class ProbeMethod(val label: String) { ICMP("Ping (ICMP)"), TCP("Connection time (TCP, port 443)") }

sealed interface ProbeResult {
    data class Done(val host: String, val method: ProbeMethod, val summary: PingSummary) : ProbeResult
    data class Failed(val message: String) : ProbeResult
}

class NetworkMonitor(private val context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    /** Active only while a screen collects it. */
    val status: Flow<NetworkStatus> = callbackFlow {
        trySend(NetworkStatus(false, "No connection"))
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(describe(caps))
            }
            override fun onLost(network: Network) {
                trySend(NetworkStatus(false, "No connection"))
            }
        }
        cm.registerDefaultNetworkCallback(cb)
        awaitClose { cm.unregisterNetworkCallback(cb) }
    }.conflate()

    private fun describe(c: NetworkCapabilities): NetworkStatus {
        val wifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val cell = c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val dbm = when {
            wifi -> wifiRssi(c)
            cell && Build.VERSION.SDK_INT >= 29 -> context.getSystemService(TelephonyManager::class.java)
                ?.signalStrength?.cellSignalStrengths?.firstOrNull()?.dbm
            else -> null
        }?.takeIf { it in -140..-1 && it != -127 }
        return NetworkStatus(
            connected = true,
            type = when {
                wifi -> "Wi-Fi"
                cell -> "Mobile data"
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other"
            },
            validated = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            vpn = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            linkDownMbps = metricOf(
                c.linkDownstreamBandwidthKbps.takeIf { it > 0 }?.div(1000f), "Android link estimate", "Not reported.",
            ),
            signalDbm = metricOf(dbm, if (wifi) "WifiInfo" else "TelephonyManager", "Not reported for this connection."),
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiRssi(c: NetworkCapabilities): Int? =
        if (Build.VERSION.SDK_INT >= 31) (c.transportInfo as? WifiInfo)?.rssi ?: c.signalStrength
        else context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.rssi

    /**
     * Sends [PROBES] probes to a host the user chose. Uses the system ping tool, and falls back to
     * timing TCP connections where the network drops ICMP.
     */
    suspend fun probe(input: String, onProgress: (Int) -> Unit): ProbeResult = withContext(Dispatchers.IO) {
        val host = HostValidator.clean(input) ?: return@withContext ProbeResult.Failed("Enter a host name or an IPv4 address.")
        val address = try {
            InetAddress.getByName(host)
        } catch (_: Exception) {
            return@withContext ProbeResult.Failed("\"$host\" was not found. Check the name and your connection.")
        }
        val icmp = ping(address.hostAddress ?: host, onProgress)
        if (icmp != null && icmp.received > 0) return@withContext ProbeResult.Done(host, ProbeMethod.ICMP, icmp)
        onProgress(0)
        val tcp = tcp(address, onProgress)
        when {
            tcp.received > 0 -> ProbeResult.Done(host, ProbeMethod.TCP, tcp)
            icmp != null -> ProbeResult.Done(host, ProbeMethod.ICMP, icmp)
            else -> ProbeResult.Failed("\"$host\" did not answer. It may block tests like this one.")
        }
    }

    private suspend fun ping(ip: String, onProgress: (Int) -> Unit): PingSummary? {
        val process = try {
            ProcessBuilder("/system/bin/ping", "-c", "$PROBES", "-i", "0.3", "-W", "2", ip).redirectErrorStream(true).start()
        } catch (_: Exception) {
            return null
        }
        return try {
            val out = StringBuilder()
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    out.appendLine(line)
                    Regex("icmp_seq=(\\d+)").find(line)?.let { onProgress(it.groupValues[1].toInt()) }
                }
            }
            process.waitFor(2, TimeUnit.SECONDS)
            PingParser.parse(out.toString())
        } finally {
            process.destroy()
        }
    }

    private suspend fun tcp(address: InetAddress, onProgress: (Int) -> Unit): PingSummary {
        val times = mutableListOf<Float>()
        for (n in 1..PROBES) {
            currentCoroutineContext().ensureActive()
            try {
                Socket().use { s ->
                    val t = System.nanoTime()
                    s.connect(InetSocketAddress(address, 443), 2000)
                    times += (System.nanoTime() - t) / 1e6f
                }
            } catch (_: java.io.IOException) {
                // Counted as a lost probe.
            }
            onProgress(n)
            delay(200)
        }
        return PingSummary(PROBES, times.size, times.minOrNull(), times.average().toFloat().takeIf { times.isNotEmpty() }, times.maxOrNull())
    }

    companion object { const val PROBES = 10 }
}
