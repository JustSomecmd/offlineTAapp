package io.github.justsomecmd.savedvideos.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.util.Log
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A TV on the home network, by whichever ways it can be reached. */
data class Tv(val name: String, val cast: CastTv?, val dlna: DlnaTv?) {
    val id: String
        get() = cast?.id ?: dlna?.id ?: name
}

sealed interface TvConnection {
    data object None : TvConnection

    data class Connecting(val tv: Tv) : TvConnection

    data class Failed(val tv: Tv) : TvConnection

    data class Connected(val link: TvLink) : TvConnection
}

/** Finds the TVs on the home network, and holds the connection to one. Used on the main thread. */
class Tvs(private val context: Context, private val scope: CoroutineScope) {
    private val cast = GoogleCast(context, scope)
    private val found = MutableStateFlow<List<DlnaTv>>(emptyList())
    private var looking: Job? = null

    private val _connection = MutableStateFlow<TvConnection>(TvConnection.None)
    val connection = _connection.asStateFlow()

    /** Every TV once: many can be reached both ways, and those say so by their address. */
    val all: StateFlow<List<Tv>> =
        combine(cast.tvs, found) { casts, others -> merge(casts, others) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        cast.onEnded = {
            // Ended by the TV, or by someone else's phone
            if (_connection.value is TvConnection.Connected) {
                _connection.value = TvConnection.None
            }
        }
    }

    /** The TVs answer only while they're on, so this goes on until [stopLooking]. */
    fun startLooking() {
        if (looking != null) return
        if (_connection.value is TvConnection.Failed) _connection.value = TvConnection.None
        cast.startLooking()
        looking = scope.launch(Dispatchers.IO) {
            val wifi = context.getSystemService(WifiManager::class.java)
            val lock = wifi.createMulticastLock("looking for TVs")
            lock.setReferenceCounted(false)
            lock.acquire()
            try {
                val described = ConcurrentHashMap.newKeySet<String>()
                while (true) {
                    try {
                        DlnaFinder.search(forMs = 3_000) { location ->
                            if (described.add(location)) {
                                launch {
                                    try {
                                        DlnaFinder.describe(location)?.let { tv ->
                                            found.update { all ->
                                                all.filter { it.id != tv.id } + tv
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.i(TAG, "$location can't be read: ${e.message}")
                                        // The next time it answers, it's asked again
                                        described.remove(location)
                                    }
                                }
                            }
                        }
                    } catch (e: java.io.IOException) {
                        // Without Wi-Fi there's nobody to ask
                        Log.i(TAG, "Can't look for TVs: ${e.message}")
                    }
                    delay(2_000)
                }
            } finally {
                lock.release()
            }
        }
    }

    fun stopLooking() {
        looking?.cancel()
        looking = null
        cast.stopLooking()
    }

    fun connect(tv: Tv) {
        _connection.value = TvConnection.Connecting(tv)
        scope.launch {
            // Google Cast first, as it's the better player. It needs the internet, so without it
            // the TV's own way comes in
            val link = tv.cast?.let { cast.connect(it) } ?: tv.dlna?.let { DlnaLink(it, scope) }
            if (_connection.value != TvConnection.Connecting(tv)) {
                link?.close()
                return@launch
            }
            _connection.value =
                if (link != null) TvConnection.Connected(link) else TvConnection.Failed(tv)
        }
    }

    fun disconnect() {
        val connected = _connection.value as? TvConnection.Connected
        _connection.value = TvConnection.None
        connected?.link?.close()
    }

    /** Whether the phone is on a network that TVs could be on. */
    fun onHomeNetwork(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return connectivity.allNetworks.any { network ->
            connectivity.getNetworkCapabilities(network)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        }
    }

    companion object {
        private const val TAG = "Tvs"

        internal fun merge(casts: List<CastTv>, others: List<DlnaTv>): List<Tv> {
            val left = others.toMutableList()
            val merged = casts.map { cast ->
                val same = left.firstOrNull { it.address == cast.address }
                if (same != null) left -= same
                Tv(cast.name, cast, same)
            }
            return (merged + left.map { Tv(it.name, null, it) }).sortedBy { it.name.lowercase() }
        }

        /** The phone's own address as [other] sees it. */
        fun addressTowards(other: InetAddress): InetAddress =
            java.net.DatagramSocket().use { socket ->
                // Sends nothing: it only has the phone pick the way it would go
                socket.connect(other, 9)
                socket.localAddress
            }
    }
}
