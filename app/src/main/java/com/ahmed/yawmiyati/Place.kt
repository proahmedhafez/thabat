package com.ahmed.yawmiyati

import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import java.util.Locale

fun placeOn(c: Context) = prefs(c).getBoolean("place_on", true)

fun lastCoarse(c: Context): Location? = try {
    val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    listOf("network", "passive", "gps").mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null } }.maxByOrNull { it.time }
} catch (e: Throwable) { null }

var placeWhy = ""   // "offline" | "nolocation" | "failed" | "" after the last resolvePlace
private val nomLock = Any(); private var nomLast = 0L

fun isOnline(c: Context): Boolean = try {
    val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
} catch (e: Throwable) { true }

/** City-level name via OpenStreetMap Nominatim (HTTPS, identifying User-Agent, max 1 request/second). Coordinates are already rounded to ~1 km. */
private fun nominatim(lat: Double, lon: Double, en: Boolean): String? {
    synchronized(nomLock) {
        val wait = 1100 - (System.currentTimeMillis() - nomLast); if (wait > 0) Thread.sleep(wait)
        nomLast = System.currentTimeMillis()
        val u = java.net.URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=10&addressdetails=1&accept-language=" + (if (en) "en" else "ar") + "&lat=" + "%.2f".format(Locale.US, lat) + "&lon=" + "%.2f".format(Locale.US, lon))
        val cn = u.openConnection() as java.net.HttpURLConnection
        cn.connectTimeout = 15000; cn.readTimeout = 15000; cn.setRequestProperty("User-Agent", "Thabat/1.7.8 (com.ahmed.yawmiyati)")
        if (cn.responseCode != 200) return null
        val a = org.json.JSONObject(String(cn.inputStream.readBytes())).optJSONObject("address") ?: return null
        val city = listOf("city", "town", "village", "municipality", "county", "city_district").firstNotNullOfOrNull { k -> a.optString(k).ifBlank { null } }
        val region = a.optString("state").ifBlank { null }
        return listOfNotNull(city, region).distinct().joinToString(if (en) ", " else "، ").ifBlank { null }
    }
}

private fun nameOf(c: Context, lat: Double, lon: Double, en: Boolean): String? {
    // City-level only: round coordinates to ~1 km before asking any geocoder.
    val la = Math.round(lat * 100) / 100.0; val lo = Math.round(lon * 100) / 100.0
    try {
        if (Geocoder.isPresent()) {
            val g = Geocoder(c, if (en) Locale.ENGLISH else Locale("ar"))
            @Suppress("DEPRECATION") val a = g.getFromLocation(la, lo, 1)?.firstOrNull()
            if (a != null) {
                val city = a.locality ?: a.subAdminArea ?: a.subLocality
                val n = listOfNotNull(city, a.adminArea).distinct().joinToString(if (en) ", " else "، ")
                if (n.isNotBlank()) return n
            }
        }
    } catch (e: Throwable) {}
    // The system Geocoder is missing or empty on many phones without Google backend services: fall back to OpenStreetMap.
    return try { nominatim(la, lo, en) } catch (e: Throwable) { null }
}

@android.annotation.SuppressLint("MissingPermission")
private fun freshLocation(c: Context): Location? = try {
    val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val latch = java.util.concurrent.CountDownLatch(1); var out: Location? = null
    val prov = listOf("network", "gps").firstOrNull { try { lm.isProviderEnabled(it) } catch (e: Throwable) { false } }
    if (prov != null && android.os.Build.VERSION.SDK_INT >= 30) {
        lm.getCurrentLocation(prov, null, c.mainExecutor) { l -> out = l; latch.countDown() }
        latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
    }
    out
} catch (e: Throwable) { null }

/** Resolves the place for an entry on a background thread. If it can't, keeps rounded coordinates and retries later (retryPlaces). placeWhy says why. */
fun resolvePlace(c: Context, entryId: Long, en: Boolean, done: (String?) -> Unit = {}) {
    Thread {
        val loc = lastCoarse(c) ?: freshLocation(c)
        if (loc == null) { placeWhy = "nolocation"; android.os.Handler(android.os.Looper.getMainLooper()).post { done(null) }; return@Thread }
        val n = try { nameOf(c, loc.latitude, loc.longitude, en) } catch (e: Throwable) { null }
        if (pinsOn(c)) prefs(c).edit().putString("pc_$entryId", "%.2f,%.2f".format(Locale.US, loc.latitude, loc.longitude)).apply()
        if (n != null) { store.setPlace(entryId, n); prefs(c).edit().remove("pend_$entryId").apply(); placeWhy = "" }
        else { prefs(c).edit().putString("pend_$entryId", "%.2f,%.2f".format(Locale.US, loc.latitude, loc.longitude)).apply(); placeWhy = if (isOnline(c)) "failed" else "offline" }
        android.os.Handler(android.os.Looper.getMainLooper()).post { if (n != null) dataRev++; done(n) }
    }.start()
}
fun placeFailMsg(en: Boolean) = when (placeWhy) {
    "offline" -> if (en) "Offline: place will be saved when online" else "مفيش نت: هيتحفظ اسم المكان لما النت يرجع"
    "nolocation" -> if (en) "Couldn't get your location. Turn on location and try again" else "مقدرتش أحدد موقعك. شغّل الموقع وجرّب تاني"
    else -> if (en) "Couldn't find the place name now, will retry later" else "مقدرتش أجيب اسم المكان دلوقتي، هحاول تاني بعدين"
}
fun retryPlaces(c: Context, en: Boolean) {
    val p = prefs(c)
    val keys = p.all.keys.filter { it.startsWith("pend_") }
    if (keys.isEmpty()) return
    Thread {
        for (k in keys) {
            val id = k.removePrefix("pend_").toLongOrNull() ?: continue
            val v = p.getString(k, null)?.split(",") ?: continue
            val n = try { nameOf(c, v[0].toDouble(), v[1].toDouble(), en) } catch (e: Throwable) { null }
            if (n != null) { store.setPlace(id, n); p.edit().remove(k).apply() }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post { dataRev++ }
    }.start()
}
