package io.github.elitap.co2ampel

import io.github.elitap.co2ampel.data.PriceRepository
import io.github.elitap.co2ampel.domain.biddingZoneFor
import io.github.elitap.co2ampel.domain.ctPerKwh
import io.github.elitap.co2ampel.domain.DayAheadPrices
import io.github.elitap.co2ampel.domain.NightRest
import io.github.elitap.co2ampel.domain.PricePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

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

    @Test
    fun cheapestTwoHours() {
        // 12 Viertelstunden ab t=0; billig von Slot 3 bis 10
        val prices = listOf(50.0, 40.0, 30.0, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 60.0)
        val p = DayAheadPrices("AT", prices.mapIndexed { i, v -> PricePoint(Instant.ofEpochSecond(i * 900L), v) })
        val w = p.cheapestWindow(7200)!!
        assertEquals(Instant.ofEpochSecond(3 * 900L), w.start)
        assertEquals(Instant.ofEpochSecond(3 * 900L + 7200), w.end)
        assertEquals(5.0, w.avgEurPerMwh, 1e-9)
        // zu wenige Daten für 2 Stunden
        assertNull(DayAheadPrices("AT", p.points.take(4)).cheapestWindow(7200))
    }

    @Test
    fun cheapestSkipsNightRest() {
        // 96 Viertelstunden ab Mitternacht UTC; 22-24 Uhr am billigsten, 12-14 Uhr am zweitbilligsten
        val prices = (0 until 96).map { q -> val h = q / 4; if (h >= 22) 1.0 else if (h == 12 || h == 13) 10.0 else 50.0 }
        val p = DayAheadPrices("AT", prices.mapIndexed { q, v -> PricePoint(Instant.ofEpochSecond(q * 900L), v) })
        assertEquals(Instant.ofEpochSecond(22 * 3600L), p.cheapestWindow(7200, null, ZoneOffset.UTC)!!.start)
        val w = p.cheapestWindow(7200, NightRest(22 * 60, 6 * 60), ZoneOffset.UTC)!!
        assertEquals(Instant.ofEpochSecond(12 * 3600L), w.start)
        assertEquals(10.0, w.avgEurPerMwh, 1e-9)
    }

    @Test
    fun cheapestNotBeforeSkipsEarlierWindows() {
        // 12-14 Uhr am billigsten, 18-20 Uhr am zweitbilligsten; ab 15 Uhr zählt nur noch 18 Uhr
        val prices = (0 until 96).map { q -> val h = q / 4; if (h == 12 || h == 13) 5.0 else if (h == 18 || h == 19) 20.0 else 50.0 }
        val p = DayAheadPrices("AT", prices.mapIndexed { q, v -> PricePoint(Instant.ofEpochSecond(q * 900L), v) })
        val w = p.cheapestWindow(7200, null, ZoneOffset.UTC, Instant.ofEpochSecond(15 * 3600L))!!
        assertEquals(Instant.ofEpochSecond(18 * 3600L), w.start)
    }
}
