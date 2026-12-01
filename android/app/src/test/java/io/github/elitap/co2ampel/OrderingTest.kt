package io.github.elitap.co2ampel

import io.github.elitap.co2ampel.domain.Zone
import io.github.elitap.co2ampel.domain.nearestIndex
import io.github.elitap.co2ampel.domain.orderZones
import io.github.elitap.co2ampel.domain.parentOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class OrderingTest {
    private fun z(code: String, de: String) = Zone(code, de, de)

    @Test
    fun parentOnlyIfCountryExists() {
        val codes = setOf("NO", "NO-NO1", "XK-A")
        assertEquals("NO", parentOf("NO-NO1", codes))
        assertNull(parentOf("XK-A", codes))
        assertNull(parentOf("NO", codes))
    }

    @Test
    fun countriesByNameWithSubZonesBelow() {
        val zones = listOf(z("NO-NO2", "Norwegen Südwest"), z("AT", "Österreich"), z("NO", "Norwegen"),
            z("NO-NO1", "Norwegen Südost"), z("DE", "Deutschland"))
        val ordered = orderZones(zones, "de")
        assertEquals(listOf("DE", "NO", "NO-NO1", "NO-NO2", "AT"), ordered.map { it.zone.code })
        assertEquals(listOf(false, false, true, true, false), ordered.map { it.isSubZone })
    }

    @Test
    fun nearestPoint() {
        val t0 = Instant.parse("2026-12-01T00:00:00Z")
        val times = (0L..4L).map { t0.plusSeconds(it * 900) }
        assertEquals(0, nearestIndex(times, t0.minusSeconds(100)))
        assertEquals(1, nearestIndex(times, t0.plusSeconds(1000)))
        assertEquals(2, nearestIndex(times, t0.plusSeconds(1400)))
        assertEquals(4, nearestIndex(times, t0.plusSeconds(99_999)))
    }
}
