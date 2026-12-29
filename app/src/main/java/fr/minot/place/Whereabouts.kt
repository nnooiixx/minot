package fr.minot.place

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/** [lat] et [lon] sont ceux de la ville, jamais ceux de l’utilisateur. */
data class Place(val name: String, val country: String, val lat: Double, val lon: Double) {
    val label get() = if (country.isEmpty()) name else "$name, $country"
}

/** La ville la plus vraisemblable, lue dans le fichier de l’application : aucune position ne quitte le téléphone. */
internal fun nearestTown(file: InputStream, lat: Double, lon: Double): Place? {
    var best: List<String>? = null
    var least = Double.MAX_VALUE
    val shrink = cos(Math.toRadians(lat))
    GZIPInputStream(file).bufferedReader().useLines { lines -> lines.forEach { line ->
        val b = line.indexOf('\t', 3); val c = line.indexOf('\t', b + 1)
        val y = line.substring(b + 1, c).toInt() / 100.0
        if (y < lat - .7 || y > lat + .7) return@forEach
        val d = line.indexOf('\t', c + 1)
        var east = Math.abs(line.substring(c + 1, d).toInt() / 100.0 - lon); if (east > 180) east = 360 - east
        val far = hypot((y - lat) * 111.2, east * 111.2 * shrink)
        if (far > 60) return@forEach
        // Une grande ville s’étend plus loin de son centre qu’un village.
        val score = far / max(2.0, 10.0.pow(line.substring(d + 1).toInt() / 20.0) / 150)
        if (score < least) { least = score; best = line.split('\t') }
    } }
    return best?.let { Place(it[1], Locale("", it[0]).getDisplayCountry(Locale.FRENCH), it[2].toInt() / 100.0, it[3].toInt() / 100.0) }
}

/** Sait dans quelle ville est le téléphone, si l’utilisateur l’a permis. Rien n’est écrit sur le disque. */
class Whereabouts(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var last: Pair<Long, Place>? = null
    private val manager get() = context.getSystemService(LocationManager::class.java)
    val allowed get() = ContextCompat.checkSelfPermission(context, NEED) == PackageManager.PERMISSION_GRANTED
    /** La localisation est coupée dans Android. */
    val off get() = manager?.let { !LocationManagerCompat.isLocationEnabled(it) } ?: true
    /** Dernière ville connue, sans attendre. */
    val known: Place? get() = last?.takeIf { allowed && SystemClock.elapsedRealtime() - it.first < FRESH }?.second
    fun forget() { last = null }

    suspend fun find(): Place? = lock.withLock {
        known?.let { return it }
        if (!allowed || off) return null
        withContext(Dispatchers.IO) {
            val spot = try { locate() } catch (_: SecurityException) { null } ?: return@withContext null
            runCatching { nearestTown(context.assets.open("villes.dat"), spot.latitude, spot.longitude) }.getOrNull()?.also { last = SystemClock.elapsedRealtime() to it }
        }
    }
    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun locate(): Location? {
        val manager = manager ?: return null
        val all = manager.getProviders(true)
        fun age(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        val old = all.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.minByOrNull(::age)
        if (old != null && age(old) < FRESH) return old
        for (provider in listOfNotNull(if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in all }) {
            val now = withTimeoutOrNull(6000) { suspendCancellableCoroutine { wait ->
                val stop = CancellationSignal()
                wait.invokeOnCancellation { stop.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, stop, { it.run() }) { if (wait.isActive) wait.resume(it) }
            } }
            if (now != null) return now
        }
        // Une position de la dernière heure vaut mieux que rien : seule la ville compte.
        return old?.takeIf { age(it) < 3_600_000 }
    }
    companion object {
        const val NEED = Manifest.permission.ACCESS_COARSE_LOCATION
        private const val FRESH = 900_000L
    }
}
