package io.github.mirageyep.personalagent.data.web

import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.tools.web.AddressClass
import io.github.mirageyep.personalagent.domain.tools.web.WebUrlRules
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import javax.net.SocketFactory
import okhttp3.Dns

/**
 * A connection to an address `web_fetch` may not reach; [lan] when only Android's local network permission is
 * missing.
 */
class BlockedAddressException(what: String, val lan: Boolean) : IOException("blocked: $what")

/** The checks of [WebUrlRules] on resolved addresses (PLAN §9.3.4). */
object AddressGuard {
    fun classify(address: InetAddress): AddressClass = WebUrlRules.classifyBytes(address.address)

    /** Throws when [address] may not be reached. */
    fun check(address: InetAddress, allowLocal: Boolean, lan: LanAccess, what: String) {
        when (classify(address)) {
            AddressClass.PUBLIC -> Unit

            AddressClass.NEVER -> throw BlockedAddressException(what, lan = false)

            AddressClass.LOCAL -> {
                if (!allowLocal) throw BlockedAddressException(what, lan = false)
                if (lan.isBlocked(address.hostAddress.orEmpty())) throw BlockedAddressException(what, lan = true)
            }
        }
    }
}

/**
 * Remembers which proxies Android chose, so the guards let Cupcake reach them (a proxy on this phone is common). With a
 * proxy, the proxy resolves names, so only the address rules on the URL apply: a documented limitation.
 */
class ProxyTracker(private val system: () -> ProxySelector? = { ProxySelector.getDefault() }) : ProxySelector() {
    val hosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val addresses: MutableSet<InetAddress> = ConcurrentHashMap.newKeySet()

    override fun select(uri: URI): List<Proxy> {
        val chosen = system()?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
        chosen.forEach { proxy ->
            val address = proxy.address() as? InetSocketAddress ?: return@forEach
            hosts += address.hostString
            address.address?.let { addresses += it }
        }
        return chosen
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        if (uri != null && sa != null && ioe != null) system()?.connectFailed(uri, sa, ioe)
    }
}

/**
 * Resolves names and keeps only the addresses `web_fetch` may reach. When a name has public and local addresses, the
 * public ones are kept. OkHttp does not ask [Dns] for IP literals; [GuardedSocketFactory] checks those.
 */
class GuardedDns(
    private val allowLocal: Boolean,
    private val lan: LanAccess,
    private val proxies: ProxyTracker,
    private val system: Dns = Dns.SYSTEM
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = system.lookup(hostname)
        if (hostname in proxies.hosts) {
            proxies.addresses += all
            return all
        }
        val public = all.filter { AddressGuard.classify(it) == AddressClass.PUBLIC }
        if (public.isNotEmpty()) return public
        if (!allowLocal) throw BlockedAddressException(hostname, lan = false)
        val local = all.filter { AddressGuard.classify(it) == AddressClass.LOCAL }
        if (local.isEmpty()) throw BlockedAddressException(hostname, lan = false)
        return local.filter { !lan.isBlocked(it.hostAddress.orEmpty()) }.ifEmpty {
            throw BlockedAddressException(hostname, lan = true)
        }
    }
}

/** Sockets that check the address again when they connect: redirects, IP literals and DNS rebinding included. */
class GuardedSocketFactory(
    private val allowLocal: Boolean,
    private val lan: LanAccess,
    private val proxies: ProxyTracker
) : SocketFactory() {
    private fun guard(endpoint: SocketAddress?) {
        val address = endpoint as? InetSocketAddress ?: return
        val resolved = address.address
        if (resolved == null) {
            if (address.hostString in proxies.hosts) return
            throw BlockedAddressException(address.hostString, lan = false)
        }
        if (resolved in proxies.addresses || address.hostString in proxies.hosts) return
        AddressGuard.check(resolved, allowLocal, lan, resolved.hostAddress.orEmpty())
    }

    override fun createSocket(): Socket = object : Socket() {
        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            guard(endpoint)
            super.connect(endpoint, timeout)
        }
    }

    override fun createSocket(host: String?, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress?, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}
