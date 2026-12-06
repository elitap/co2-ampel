package io.github.elitap.co2ampel.domain

/** Was alle WostAnzeigen zeigen sollen. Die Geräte lesen dafür `geraete.yaml` aus diesem Repo. */
enum class DeviceMode(val key: String) { PRICE("preis"), CO2("co2"), OFF("aus") }

data class DeviceControl(val mode: DeviceMode = DeviceMode.PRICE, val message: String = "")

/**
 * Lesen und Schreiben von `geraete.yaml`. Das Format ist bewusst einfach (Zeilen `schluessel: wert`),
 * weil die Firmware es ohne YAML-Bibliothek liest. Die Regeln hier entsprechen denen der Firmware.
 */
object DeviceControlFormat {
    /** Die Firmware zeigt höchstens 42 Zeichen (zwei Zeilen am Display). */
    const val MAX_MESSAGE = 42

    private val UMLAUTS = mapOf(
        'ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'Ä' to "Ae", 'Ö' to "Oe", 'Ü' to "Ue", 'ß' to "ss",
        '€' to "EUR",
    )

    fun parse(text: String): DeviceControl {
        var mode = DeviceMode.PRICE
        var message = ""
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = unquote(line.substring(colon + 1))
            when (key) {
                "modus" -> modeOf(unquote(value.substringBefore('#')))?.let { mode = it }
                "nachricht" -> message = value.take(MAX_MESSAGE)
            }
        }
        return DeviceControl(mode, message)
    }

    fun modeOf(value: String): DeviceMode? = when (value.trim().lowercase()) {
        "preis", "strompreis" -> DeviceMode.PRICE
        "co2" -> DeviceMode.CO2
        "aus", "off" -> DeviceMode.OFF
        else -> null
    }

    /**
     * Macht eine Eingabe displaytauglich: das Display kann nur ASCII, deshalb werden Umlaute
     * umschrieben und andere Sonderzeichen entfernt. Zeilenumbrüche werden zu Leerzeichen.
     */
    fun cleanMessage(input: String): String {
        val sb = StringBuilder()
        for (ch in input) {
            when {
                ch in UMLAUTS -> sb.append(UMLAUTS.getValue(ch))
                ch == '\n' || ch == '\r' || ch == '\t' -> sb.append(' ')
                ch.code in 0x20..0x7E -> sb.append(ch)
            }
        }
        return sb.toString().replace(Regex(" {2,}"), " ").trim().take(MAX_MESSAGE)
    }

    fun render(control: DeviceControl): String = buildString {
        append("# Steuerung fuer alle WostAnzeigen\n")
        append("# modus: preis, co2 oder aus\n")
        append("modus: ").append(control.mode.key).append('\n')
        append("# nachricht: Text unten am Display, leer lassen = keine\n")
        append("nachricht:")
        val msg = cleanMessage(control.message)
        if (msg.isNotEmpty()) append(' ').append(msg)
        append('\n')
    }

    private fun unquote(s: String): String {
        val t = s.trim()
        return if (t.length >= 2 && (t[0] == '"' || t[0] == '\'') && t.last() == t[0]) t.substring(1, t.length - 1) else t
    }
}
