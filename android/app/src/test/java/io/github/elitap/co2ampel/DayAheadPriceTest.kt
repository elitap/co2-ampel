package io.github.elitap.co2ampel

import io.github.elitap.co2ampel.data.PriceRepository
import io.github.elitap.co2ampel.domain.biddingZoneFor
import io.github.elitap.co2ampel.domain.ctPerKwh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class DayAheadPriceTest {
    @Test
    fun biddingZones() {
        assertEquals("AT", biddingZoneFor("AT"))
        assertEquals("DE-LU", biddingZoneFor("DE"))
        assertEquals("DE-LU", biddingZoneFor("LU"))
        assertEquals("IT-North", biddingZoneFor("IT-NORD"))
        assertEquals("IT-Sicily", biddingZoneFor("IT-SICI"))
        assertEquals("NO2", biddingZoneFor("NO-NO2"))
        assertEquals("SE4", biddingZoneFor("SE-SE4"))
        assertEquals("DK1", biddingZoneFor("DK-DK1"))
        assertNull(biddingZoneFor("IT"))
        assertNull(biddingZoneFor("SE"))
    }

    @Test
    fun parseAndCurrentSlot() {
        val text = """{"license_info":"x","unix_seconds":[1000,1900,2800],"price":[80.5,null,-3.0],"unit":"EUR / MWh"}"""
        val p = PriceRepository.parse("AT", text)!!
        assertEquals(2, p.points.size)
        assertEquals(0, p.indexAt(Instant.ofEpochSecond(1000)))
        assertEquals(0, p.indexAt(Instant.ofEpochSecond(2799)))
        assertEquals(1, p.indexAt(Instant.ofEpochSecond(3000)))
        assertEquals(-1, p.indexAt(Instant.ofEpochSecond(999)))
        assertEquals(8.05, ctPerKwh(80.5), 1e-9)
    }

    @Test
    fun parseGarbage() {
        assertNull(PriceRepository.parse("AT", "nope"))
        assertNull(PriceRepository.parse("AT", """{"unix_seconds":[],"price":[]}"""))
    }
}
