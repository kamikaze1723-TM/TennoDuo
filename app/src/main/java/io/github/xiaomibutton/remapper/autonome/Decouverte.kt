package io.github.xiaomibutton.remapper.autonome

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap

/**
 * Trouve le port que le débogage sans fil annonce sur le réseau. [port] reçoit celui de CE téléphone (jamais celui d’un
 * autre appareil du même Wi-Fi), ou null quand l’annonce disparaît.
 */
@Suppress("DEPRECATION")
internal class Decouverte(context: Context, private val type: String, private val port: (Int?) -> Unit) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val vus = ConcurrentHashMap<String, Int>()
    @Volatile private var arretee = false

    private val ecoute = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(t: String) = Unit
        override fun onDiscoveryStopped(t: String) = Unit
        override fun onStartDiscoveryFailed(t: String, code: Int) = Unit
        override fun onStopDiscoveryFailed(t: String, code: Int) = Unit
        override fun onServiceFound(info: NsdServiceInfo) = resoudre(info)
        override fun onServiceLost(info: NsdServiceInfo) {
            if (vus.remove(info.serviceName) != null && !arretee) port(vus.values.lastOrNull())
        }
    }

    private fun resoudre(info: NsdServiceInfo) {
        if (arretee) return
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, code: Int) = Unit
                override fun onServiceResolved(i: NsdServiceInfo) {
                    if (arretee || !occupeIci(i.port)) return
                    vus[i.serviceName] = i.port
                    port(i.port)
                }
            })
        }
    }

    fun demarrer() = nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, ecoute)

    fun arreter() {
        arretee = true
        runCatching { nsd.stopServiceDiscovery(ecoute) }
    }

    /** Un port déjà pris sur ce téléphone : c’est bien lui qui l’annonce. */
    private fun occupeIci(port: Int) =
        try {
            ServerSocket().use { it.bind(InetSocketAddress(LOCAL, port), 1) }
            false
        } catch (_: IOException) { true }

    companion object {
        const val ASSOCIATION = "_adb-tls-pairing._tcp"
        const val CONNEXION = "_adb-tls-connect._tcp"
    }
}
