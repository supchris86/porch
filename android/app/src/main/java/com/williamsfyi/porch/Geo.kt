package com.williamsfyi.porch

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Where a package's scans happened, for the map: each place named in its timeline ("Columbus, OH, US") looked up
 * with Android's geocoder and remembered, so a place is only looked up once.
 */
object Geo {
    data class Point(val lat: Double, val lon: Double, val place: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("places", Context.MODE_PRIVATE)

    /** The scans' places in the order they happened (oldest first), with repeats in a row dropped. */
    suspend fun route(ctx: Context, p: Pkg): List<Point> = withContext(Dispatchers.IO) {
        val places = p.events.sortedBy { it.at }.map { it.where }.filter { it.isNotBlank() }
        val out = mutableListOf<Point>()
        for (place in places) {
            val pt = lookup(ctx, place) ?: continue
            if (out.lastOrNull()?.let { it.lat == pt.lat && it.lon == pt.lon } == true) continue
            out += pt
        }
        out
    }

    private fun lookup(ctx: Context, place: String): Point? {
        val key = place.lowercase(Locale.ROOT)
        val prefs = prefs(ctx)
        prefs.getString(key, null)?.let { s ->
            if (s == "-") return null
            val (a, b) = s.split(',').map { it.toDouble() }
            return Point(a, b, place)
        }
        if (!Geocoder.isPresent()) return null
        val found = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(ctx, Locale.US).getFromLocationName(place, 1)?.firstOrNull()
        }.getOrNull()
        prefs.edit().putString(key, found?.let { "${it.latitude},${it.longitude}" } ?: "-").apply()
        return found?.let { Point(it.latitude, it.longitude, place) }
    }
}
