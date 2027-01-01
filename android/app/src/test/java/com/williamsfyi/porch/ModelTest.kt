package com.williamsfyi.porch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ModelTest {
    private fun pkg(status: String, eta: LocalDate? = null) = Pkg(
        "ups:1", "ups", "UPS", "1Z999AA10123456784", "Boots", "Amazon", status, "", eta?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
        1_700_000_000_000, if (status == "delivered") 1_700_000_000_000 else null, false, "",
        listOf(Event(1_699_000_000_000, "in_transit", "Departed facility · Columbus, OH"), Event(1_700_000_000_000, status, "Arrived")),
    )

    @Test fun carriers() {
        assertEquals("ups", Carriers.forNumber("1Z999AA10123456784"))
        assertEquals("usps", Carriers.forNumber("9400 1000 0000 0000 0000 00"))
        assertEquals("amazon", Carriers.forNumber("TBA123456789012"))
        assertEquals("fedex", Carriers.forNumber("123456789012"))
        assertNull(Carriers.forNumber("hello"))
        assertEquals("ups", Carriers.recommend("1Z999AA10123456784").first().code)
        assertEquals("other", Carriers.recommend("LX123456789CN").last().code)
        assertTrue(Carriers.recommend("12").isEmpty())
    }

    @Test fun lines() {
        val today = LocalDate.of(2027, 1, 1)
        assertEquals("Arriving tomorrow", statusLine(pkg("in_transit", today.plusDays(1)), today))
        assertEquals("Arriving today", statusLine(pkg("in_transit", today), today))
        assertEquals("Out for delivery", statusLine(pkg("out_for_delivery"), today))
        assertTrue(statusLine(pkg("delivered"), today).startsWith("Delivered on "))
        assertEquals("Info received", statusLine(pkg("ordered"), today))
        assertEquals("Amazon · UPS", pkg("in_transit").byLine)
    }

    @Test fun events() {
        val e = Event(0, null, "Departed facility · Columbus, OH")
        assertEquals("Departed facility", e.what); assertEquals("Columbus, OH", e.where)
        val f = Event(0, null, "Arrived", place = "Lockbourne, OH")
        assertEquals("Arrived", f.what); assertEquals("Lockbourne, OH", f.where)
        assertEquals("Arrived", pkg("in_transit").timeline.first().text)
    }

    @Test fun parse() {
        val list = parsePackages("""{"packages":[{"id":"ups:1Z","carrier":"ups","carrierName":"UPS","number":"1Z","title":"","status":"delivered","eta":null,"updated":5,"deliveredAt":5,"events":[{"at":1,"status":"in_transit","text":"Hi · There"}]}]}""")
        assertEquals(1, list.size); assertEquals("Package", list[0].title); assertTrue(list[0].delivered)
        assertEquals("There", list[0].events[0].where)
    }
}
