package io.github.elitap.co2ampel

import io.github.elitap.co2ampel.domain.DeviceControl
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import io.github.elitap.co2ampel.domain.LedMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlTest {
    @Test
    fun parsesOldModeFile() {
        val text = """
            # Steuerung fuer alle WostAnzeigen
            modus: co2
            nachricht: Hallo
            led: rot
            zone: AT
        """.trimIndent()
        val c = DeviceControlFormat.parse(text)
        assertFalse(c.showPrice)
        assertTrue(c.showCo2)
        assertEquals("Hallo", c.message)
        assertEquals(LedMode.RED, c.led)
        assertEquals("AT", c.zone)
    }

    @Test
    fun anzeigeWinsOverModus() {
        val c = DeviceControlFormat.parse("modus: aus\nanzeige: preis, co2  # beides\n")
        assertTrue(c.showPrice)
        assertTrue(c.showCo2)
        val off = DeviceControlFormat.parse("anzeige:\n")
        assertFalse(off.showPrice)
        assertFalse(off.showCo2)
    }

    @Test
    fun parsesAllKeys() {
        val text = """
            anzeige: co2
            takt: 5
            zone: it-nord
            nachricht: "Frohe # Weihnachten"
            nachricht_bis: 2026-12-24T18:00
            led: Gruen
            led_helligkeit: 42.6
            nachtruhe: 23:30-6
            preis_guenstig: 12,5
            preis_teuer: 30
            aufschlag: 15
        """.trimIndent()
        val c = DeviceControlFormat.parse(text)
        assertEquals(5, c.interval)
        assertEquals("IT-NORD", c.zone)
        assertEquals("Frohe # Weihnachten", c.message)
        assertEquals("2026-12-24 18:00", c.messageUntil)
        assertEquals(LedMode.GREEN, c.led)
        assertEquals(43, c.ledBrightness)
        assertTrue(c.nightEnabled)
        assertEquals(23 * 60 + 30, c.nightFrom)
        assertEquals(6 * 60, c.nightTo)
        assertEquals(12.5, c.priceCheap!!, 0.0)
        assertEquals(30.0, c.priceExpensive!!, 0.0)
        assertEquals(15.0, c.surcharge, 0.0)
    }

    @Test
    fun badValuesKeepDefaults() {
        val c = DeviceControlFormat.parse("takt: 0\nled: blau\nnachtruhe: spaet\nzone: auto\nnachricht_bis: morgen\n")
        assertEquals(DeviceControl(), c)
    }

    @Test
    fun forecastPage() {
        assertTrue(DeviceControlFormat.parse("anzeige: co2, prognose").showForecast)
        assertFalse(DeviceControlFormat.parse("anzeige: preis, co2").showForecast)
        assertFalse(DeviceControlFormat.parse("modus: co2").showForecast)
    }

    @Test
    fun nightOff() {
        assertFalse(DeviceControlFormat.parse("nachtruhe: aus").nightEnabled)
        assertTrue(DeviceControlFormat.render(DeviceControl(nightEnabled = false)).contains("\nnachtruhe: aus\n"))
    }

    @Test
    fun cleansMessageForDisplay() {
        assertEquals("Grüße aus Wien", DeviceControlFormat.cleanMessage("Grüße aus\nWien 🎄"))
        assertEquals("5 EUR", DeviceControlFormat.cleanMessage("5 €"))
        assertEquals(DeviceControlFormat.MAX_MESSAGE, DeviceControlFormat.cleanMessage("x".repeat(80)).length)
        val umlauts = DeviceControlFormat.cleanMessage("ä".repeat(40))
        assertEquals(30, umlauts.length)
        assertTrue(DeviceControlFormat.byteLength(umlauts) <= DeviceControlFormat.MAX_MESSAGE)
    }

    @Test
    fun renderRoundTrips() {
        val c = DeviceControl(
            showPrice = true,
            showCo2 = true,
            showForecast = true,
            interval = 4,
            zone = "AT",
            message = "Hallo Österreich",
            messageUntil = "2026-12-24 18:00",
            led = LedMode.OFF,
            ledBrightness = 55,
            nightEnabled = true,
            nightFrom = 21 * 60 + 15,
            nightTo = 7 * 60,
            priceCheap = 12.5,
            priceExpensive = 28.0,
            surcharge = 14.25,
            waitFrom = 1.5,
            redFrom = 6.0,
        )
        val text = DeviceControlFormat.render(c)
        assertEquals(c, DeviceControlFormat.parse(text))
        assertTrue(text.contains("\nanzeige: preis, co2, prognose\n"))
        assertTrue(text.contains("\nnachtruhe: 21:15-7\n"))
        assertTrue(text.contains("\npreis_guenstig: 12.5\n"))
        assertTrue(text.contains("\nwarten_ab: 1.5\n"))
        assertTrue(text.contains("\nrot_ab: 6\n"))
    }

    @Test
    fun renderDefaults() {
        val text = DeviceControlFormat.render(DeviceControl(message = "  "))
        assertTrue(text.contains("\nnachricht:\n"))
        assertTrue(text.contains("\nnachricht_bis:\n"))
        assertTrue(text.contains("\nzone: auto\n"))
        assertTrue(text.contains("\npreis_guenstig:\n"))
        val back = DeviceControlFormat.parse(text)
        assertNull(back.priceCheap)
        assertEquals(DeviceControl(), back)
    }

    @Test
    fun untilWithoutMessageIsDropped() {
        val text = DeviceControlFormat.render(DeviceControl(messageUntil = "2026-12-24 18:00"))
        assertTrue(text.contains("\nnachricht_bis:\n"))
    }

    @Test
    fun quotedMessageSurvives() {
        val c = DeviceControl(message = "\"Zitat\" am Anfang")
        assertEquals(c.message, DeviceControlFormat.parse(DeviceControlFormat.render(c)).message)
    }
}
