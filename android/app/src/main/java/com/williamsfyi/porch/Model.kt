package com.williamsfyi.porch

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One scan along a package's way: when, what status it meant, and what was said (often "what · where"). */
data class Event(val at: Long, val status: String?, val text: String, val place: String = "") {
    /** The description without the place. */
    val what: String get() = if (place.isNotEmpty()) text.removeSuffix(" · $place").trim() else text.substringBefore(" · ").trim()
    /** Where, when the scan said: an explicit place, or the part after " · ". */
    val where: String get() = place.ifEmpty { text.substringAfter(" · ", "").trim() }
}

/**
 * A package in Post's Package Tracking (the same list as the web app, Post for Windows and Porch on Pebble).
 * Status is one of ordered, in_transit, out_for_delivery, delivered, exception.
 */
data class Pkg(
    val id: String, val carrier: String, val carrierName: String, val number: String, val title: String,
    val store: String, val status: String, val statusText: String, val eta: Long?, val updated: Long,
    val deliveredAt: Long?, val archived: Boolean, val url: String, val events: List<Event>,
) {
    val delivered get() = status == "delivered"
    val problem get() = status == "exception"
    /** "To be shipped": ordered, label made, nothing scanned yet. */
    val toBeShipped get() = !delivered && status == "ordered"
    /** On its way (including out for delivery and delays). */
    val shipping get() = !delivered && !toBeShipped
    val arrivingToday get() = !delivered && !archived && (status == "out_for_delivery" || eta?.let { etaDay(it) == LocalDate.now() } == true)
    /** How far along, for the progress bar. */
    val progress get() = when (status) { "ordered" -> 0.12f; "in_transit" -> 0.5f; "exception" -> 0.5f; "out_for_delivery" -> 0.82f; "delivered" -> 1f; else -> 0.3f }
    /** "Amazon · FedEx", or just the carrier. */
    val byLine get() = listOf(store, carrierName).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    /** The newest scan first. */
    val timeline get() = events.sortedByDescending { it.at }
    /** When the carrier first scanned it (the journey's start), if it has. */
    val firstScan get() = events.filter { it.status != "ordered" }.minOfOrNull { it.at }
    /** Days on the way so far, or how many it took once delivered (Parcel's day counter); null before the first scan. */
    fun days(now: Long = System.currentTimeMillis()): Int? {
        val start = firstScan ?: return null
        val end = if (delivered) (deliveredAt ?: updated) else now
        val zone = ZoneId.systemDefault()
        val d = java.time.temporal.ChronoUnit.DAYS.between(Instant.ofEpochMilli(start).atZone(zone).toLocalDate(), Instant.ofEpochMilli(end).atZone(zone).toLocalDate())
        return maxOf(0, d.toInt()) + if (delivered) 0 else 1
    }
}

/** "Day 3", or "Took 4 days". */
fun dayLabel(p: Pkg, now: Long = System.currentTimeMillis()): String? {
    val d = p.days(now) ?: return null
    return if (p.delivered) (if (d == 0) "Same day" else "Took $d day" + (if (d == 1) "" else "s")) else "Day $d"
}

/** An ETA is a calendar day, sent as UTC midnight of that day. */
fun etaDay(eta: Long): LocalDate = Instant.ofEpochMilli(eta).atOffset(ZoneOffset.UTC).toLocalDate()

private val dayFmt = DateTimeFormatter.ofPattern("MMM d, EEE.", Locale.US)
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/** The coloured line under a package's name, AfterShip-style: "Delivered on Nov 17, Fri. 12:28 PM", "Arriving tomorrow"… */
fun statusLine(p: Pkg, today: LocalDate = LocalDate.now()): String {
    val zone = ZoneId.systemDefault()
    if (p.delivered) {
        val at = Instant.ofEpochMilli(p.deliveredAt ?: p.updated).atZone(zone)
        return "Delivered on " + at.format(dayFmt) + " " + at.format(timeFmt)
    }
    if (p.problem) return "Exception" + (p.timeline.firstOrNull()?.what?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    if (p.status == "out_for_delivery") return "Out for delivery"
    val eta = p.eta?.let { etaDay(it) }
    return when {
        eta == null -> if (p.toBeShipped) "Info received" else "In transit"
        eta == today -> "Arriving today"
        eta == today.plusDays(1) -> "Arriving tomorrow"
        eta.isBefore(today) -> "In transit · was due " + eta.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        else -> "Arriving " + eta.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    }
}

/** The big headline on a package's page. */
fun headline(p: Pkg) = when (p.status) {
    "delivered" -> "Delivered"
    "out_for_delivery" -> "Out for delivery"
    "exception" -> "Exception"
    "ordered" -> "Info received"
    else -> "In transit"
}

/** When, for the timeline: "Nov 16, 2023  1:24 PM". */
fun eventTime(at: Long): String {
    val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return t.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)) + "  " + t.format(timeFmt)
}

/** Reads /packages/api's answer. */
fun parsePackages(text: String): List<Pkg> {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
    val arr = o.optJSONArray("packages") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val p = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = p.optString("id").ifEmpty { return@mapNotNull null }
        val evs = p.optJSONArray("events")
        Pkg(
            id = id, carrier = p.optString("carrier"), carrierName = p.optString("carrierName").ifEmpty { Carriers.name(p.optString("carrier")) },
            number = p.optString("number"), title = p.optString("title").ifBlank { "Package" }, store = p.optString("store"),
            status = p.optString("status"), statusText = p.optString("statusText"),
            eta = p.optLong("eta", 0).takeIf { it > 0 }, updated = p.optLong("updated", 0),
            deliveredAt = p.optLong("deliveredAt", 0).takeIf { it > 0 }, archived = p.optBoolean("archived", false), url = p.optString("url"),
            events = if (evs == null) emptyList() else (0 until evs.length()).mapNotNull { j ->
                val e = evs.optJSONObject(j) ?: return@mapNotNull null
                Event(e.optLong("at", 0), e.optString("status").ifEmpty { null }, e.optString("text"), e.optString("place"))
            },
        )
    }
}
