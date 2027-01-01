package com.williamsfyi.porch

import android.net.Uri
import java.util.Locale

/**
 * Carriers, and recognising tracking numbers: in what's being typed (the carrier fills itself in as you type),
 * in a pasted or shared text, and in carriers' tracking links. Post's Package Tracking follows UPS, USPS, FedEx,
 * DHL, Amazon, OnTrac and LaserShip by their own rules; anything else goes to 17TRACK as "other", which works
 * out the carrier itself (so a Royal Mail or China Post number still shows its carrier here while adding).
 */
object Carriers {
    /** [code]: what Porch calls it; [worker]: what Post's Package Tracking is told; [color]: its colour (ARGB). */
    data class Carrier(val code: String, val name: String, val worker: String, val color: Long)

    val all = listOf(
        Carrier("ups", "UPS", "ups", 0xFF5C3A1B),
        Carrier("usps", "USPS", "usps", 0xFF2B4C8C),
        Carrier("fedex", "FedEx", "fedex", 0xFF4D148C),
        Carrier("dhl", "DHL", "dhl", 0xFFFFCC00),
        Carrier("amazon", "Amazon", "amazon", 0xFF232F3E),
        Carrier("ontrac", "OnTrac", "ontrac", 0xFF1A73C8),
        Carrier("lasership", "LaserShip", "lasership", 0xFF1A73C8),
        Carrier("royalmail", "Royal Mail", "other", 0xFFE1251B),
        Carrier("canadapost", "Canada Post", "other", 0xFFD52B1E),
        Carrier("chinapost", "China Post", "other", 0xFF007F3D),
        Carrier("cainiao", "Cainiao", "other", 0xFFFF6A00),
        Carrier("yunexpress", "YunExpress", "other", 0xFF0060A9),
        Carrier("auspost", "Australia Post", "other", 0xFFDC1928),
        Carrier("deutschepost", "Deutsche Post", "other", 0xFFFFCC00),
        Carrier("postnl", "PostNL", "other", 0xFFFF6200),
        Carrier("dpd", "DPD", "other", 0xFFDC0032),
        Carrier("gls", "GLS", "other", 0xFF061AB1),
        Carrier("other", "Another carrier (17TRACK works it out)", "other", 0xFFE8743B),
    )

    fun get(code: String) = all.firstOrNull { it.code == code } ?: all.last()
    fun name(code: String) = all.firstOrNull { it.code == code }?.name ?: code
    /** A package's colour by the carrier Post's list names. */
    fun color(workerCode: String) = all.firstOrNull { it.code == workerCode }?.color ?: all.last().color

    private fun clean(raw: String) = raw.uppercase(Locale.ROOT).replace(Regex("[\\s-]"), "")

    /** UPU S10 international numbers (two letters, 9 digits, country): the post office of the country at the end. */
    private val s10Country = mapOf("US" to "usps", "GB" to "royalmail", "CA" to "canadapost", "CN" to "chinapost",
        "AU" to "auspost", "DE" to "deutschepost", "NL" to "postnl")

    /** The carrier a number's shape points to, or null. The same rules as Post's Package Tracking, plus a few more. */
    fun forNumber(raw: String): String? {
        val n = clean(raw)
        return when {
            Regex("^1Z[0-9A-Z]{16}$").matches(n) -> "ups"
            Regex("^TBA\\d{12}$").matches(n) -> "amazon"
            Regex("^\\d{3}\\d{7}\\d{7}$").matches(n) && raw.contains('-') -> "amazon"
            Regex("^1LS[0-9A-Z]{12,15}$").matches(n) -> "lasership"
            Regex("^(9[1-5]\\d{20}|9[1-5]\\d{24}|82\\d{8})$").matches(n) -> "usps"
            Regex("^[A-Z]{2}\\d{9}[A-Z]{2}$").matches(n) -> s10Country[n.takeLast(2)] ?: "other"
            Regex("^[CD]\\d{14}$").matches(n) -> "ontrac"
            Regex("^LP\\d{14}$").matches(n) -> "cainiao"
            Regex("^YT\\d{16}$").matches(n) -> "yunexpress"
            Regex("^(JJD|JVGL)\\d{10,20}$").matches(n) -> "dhl"
            Regex("^(\\d{12}|\\d{15}|\\d{20})$").matches(n) -> "fedex"
            Regex("^\\d{10,11}$").matches(n) -> "dhl"
            Regex("^0\\d{13}$").matches(n) -> "dpd"
            else -> null
        }
    }

    /**
     * The carriers a number could be, likeliest first (for the carrier that fills itself in as you type, and its
     * alternatives): numbers made only of digits could be several carriers.
     */
    fun candidates(raw: String): List<Carrier> {
        val n = clean(raw)
        if (n.length < 4) return emptyList()
        val codes = buildList {
            forNumber(n)?.let { add(it) }
            if (n.startsWith("1Z")) add("ups")
            if (n.startsWith("TBA")) add("amazon")
            if (n.startsWith("9") && n.all { it.isDigit() }) add("usps")
            if (n.all { it.isDigit() }) { add("fedex"); add("usps"); add("dhl"); add("dpd"); add("gls") }
            add("other")
        }.distinct()
        return codes.map { get(it) }
    }

    /** A tracking number found in text, with its likely carrier. */
    data class Found(val number: String, val carrier: String)

    /** Tracking-link parameters that carry the number (UPS, USPS, FedEx, DHL, Amazon, 17TRACK, Royal Mail…). */
    private val linkParams = listOf("tracknum", "tracknums", "tLabels", "trknbr", "tracking-id", "trackingnumber", "trackingNumber",
        "tracking_number", "number", "nums", "id", "parcelNumber", "piececode", "barcode", "InquiryNumber1")

    /**
     * Tracking numbers in a text (a pasted line, a shared email, a carrier's tracking link): links first, then any
     * run of letters and digits (spaces allowed, as numbers are often printed in groups) that has a known shape.
     */
    fun recognize(text: String): List<Found> {
        val out = LinkedHashMap<String, Found>()
        fun consider(s: String) {
            val n = clean(s)
            if (n.length < 8 || n.length > 34 || out.containsKey(n)) return
            val c = forNumber(s) ?: return
            out.putIfAbsent(n, Found(n, c))
        }
        // Links: the number is usually a query parameter, or the last part of the path.
        Regex("https?://\\S+").findAll(text).forEach { m ->
            val uri = runCatching { Uri.parse(m.value.trimEnd('.', ',', ')', '>')) }.getOrNull() ?: return@forEach
            linkParams.forEach { p -> uri.getQueryParameter(p)?.split(',')?.forEach { consider(it) } }
            uri.fragment?.substringAfter("nums=", "")?.split(',')?.forEach { consider(it) }
            uri.lastPathSegment?.let { consider(it) }
        }
        // Plain text: whole words that look like tracking numbers…
        Regex("[A-Za-z0-9][A-Za-z0-9-]{6,40}[A-Za-z0-9]").findAll(text).forEach { consider(it.value) }
        // …and numbers printed in groups on labels ("9400 1000 0000 0000 0000 00").
        Regex("(?<![0-9])[0-9]{2,5}(?: [0-9]{2,5}){2,8}(?![0-9])").findAll(text).forEach { m ->
            val groups = m.value.split(' ')
            for (i in groups.indices) for (j in groups.size downTo i + 2) consider(groups.subList(i, j).joinToString(""))
        }
        return out.values.toList()
    }

    /** Barcodes on labels carry more than the number: USPS's "420" + ZIP routing, FedEx's long ground codes, QR links. */
    fun fromBarcode(raw: String): String {
        val s = raw.trim()
        recognize(s).firstOrNull()?.let { return it.number }
        val n = s.replace(Regex("[^A-Za-z0-9]"), "")
        Regex("^420\\d{5}(\\d{4})?(9[1-5]\\d{20,24})$").find(n)?.let { return it.groupValues[2] }
        if (n.length in 32..34 && n.all { it.isDigit() }) return n.takeLast(12)
        return n
    }
}
