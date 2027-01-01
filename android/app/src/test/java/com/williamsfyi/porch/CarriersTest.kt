package com.williamsfyi.porch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarriersTest {
    @Test fun shapes() {
        assertEquals("ups", Carriers.forNumber("1Z999AA10123456784"))
        assertEquals("usps", Carriers.forNumber("9400 1000 0000 0000 0000 00"))
        assertEquals("usps", Carriers.forNumber("LZ123456789US"))
        assertEquals("royalmail", Carriers.forNumber("AB123456789GB"))
        assertEquals("chinapost", Carriers.forNumber("LX123456789CN"))
        assertEquals("other", Carriers.forNumber("RR123456789FR"))
        assertEquals("amazon", Carriers.forNumber("TBA123456789012"))
        assertEquals("amazon", Carriers.forNumber("112-1234567-1234567"))
        assertEquals("cainiao", Carriers.forNumber("LP00123456789012"))
        assertEquals("fedex", Carriers.forNumber("123456789012"))
        assertNull(Carriers.forNumber("hello"))
        assertEquals("other", Carriers.get("royalmail").worker)
    }

    @Test fun candidates() {
        assertEquals("ups", Carriers.candidates("1Z999AA10123456784").first().code)
        val digits = Carriers.candidates("123456789012").map { it.code }
        assertEquals("fedex", digits.first()); assertTrue("usps" in digits); assertEquals("other", digits.last())
        assertTrue(Carriers.candidates("12").isEmpty())
    }

    @Test fun recognizeText() {
        val email = "Good news! Your order has shipped.\nTracking number: 1Z999AA10123456784\nThanks for shopping."
        assertEquals(listOf(Carriers.Found("1Z999AA10123456784", "ups")), Carriers.recognize(email))
        val grouped = Carriers.recognize("USPS 9400 1000 0000 0000 0000 00 arriving Friday")
        assertEquals("9400100000000000000000", grouped.first().number)
        assertEquals("usps", grouped.first().carrier)
        assertTrue(Carriers.recognize("call me at 555 1234 tomorrow").isEmpty())
    }

    @Test fun barcodes() {
        assertEquals("9400100000000000000000", Carriers.fromBarcode("420902109400100000000000000000"))
    }
}
