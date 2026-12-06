package io.github.elitap.co2ampel

import io.github.elitap.co2ampel.domain.DeviceControl
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import io.github.elitap.co2ampel.domain.DeviceMode
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceControlTest {
    @Test
    fun parsesCurrentFile() {
        val text = """
            # Steuerung fuer alle WostAnzeigen
            # modus: preis, co2 oder aus
            modus: preis
            # nachricht: Text unten am Display, leer lassen = keine
            nachricht:
        """.trimIndent()
        assertEquals(DeviceControl(DeviceMode.PRICE, ""), DeviceControlFormat.parse(text))
    }

    @Test
    fun parsesModeWithCommentAndQuotes() {
        assertEquals(DeviceMode.OFF, DeviceControlFormat.parse("modus: \"aus\"  # nachts\n").mode)
        assertEquals(DeviceMode.CO2, DeviceControlFormat.parse("Modus: CO2").mode)
    }

    @Test
    fun unknownModeKeepsDefault() {
        assertEquals(DeviceMode.PRICE, DeviceControlFormat.parse("modus: blau").mode)
    }

    @Test
    fun cleansMessageForDisplay() {
        assertEquals("Gruesse aus Wien", DeviceControlFormat.cleanMessage("Grüße aus\nWien"))
        assertEquals("5 EUR", DeviceControlFormat.cleanMessage("5 €"))
        assertEquals(DeviceControlFormat.MAX_MESSAGE, DeviceControlFormat.cleanMessage("x".repeat(80)).length)
    }

    @Test
    fun renderRoundTrips() {
        val c = DeviceControl(DeviceMode.CO2, "Hallo")
        val text = DeviceControlFormat.render(c)
        assertEquals(c, DeviceControlFormat.parse(text))
        assertEquals(true, text.endsWith("nachricht: Hallo\n"))
    }

    @Test
    fun renderEmptyMessage() {
        val text = DeviceControlFormat.render(DeviceControl(DeviceMode.PRICE, "  "))
        assertEquals(true, text.endsWith("nachricht:\n"))
    }
}
