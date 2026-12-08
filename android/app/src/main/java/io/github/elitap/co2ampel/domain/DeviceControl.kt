package io.github.elitap.co2ampel.domain

/** Farbe der LED an den WostAnzeigen. AUTO = nach der Stromampel-Prognose, ohne Prognose nach dem Preis. */
enum class LedMode(val key: String) { AUTO("auto"), GREEN("gruen"), YELLOW("gelb"), RED("rot"), OFF("aus") }

/**
 * Was alle WostAnzeigen zeigen sollen. Die Geräte lesen dafür `geraete.yaml` aus diesem Repo und
 * zeigen die gewählten Seiten im Wechsel: Strompreis, CO2 und, solange sie gilt, die Nachricht.
 */
data class DeviceControl(
    val showPrice: Boolean = true,
    val showCo2: Boolean = false,
    /** Seite "Beste Zeit" mit der Prognose für Ökostrom. */
    val showForecast: Boolean = false,
    /** Sekunden je Seite. */
    val interval: Int = 3,
    /** Zone für Preis und CO2, z. B. AT oder IT-NORD. Leer = Vorgabe des Geräts. */
    val zone: String = "",
    val message: String = "",
    /** Bis wann die Nachricht gilt, als "JJJJ-MM-TT HH:MM" Ortszeit. Leer = unbegrenzt. */
    val messageUntil: String = "",
    val led: LedMode = LedMode.AUTO,
    /** LED-Helligkeit in Prozent. */
    val ledBrightness: Int = 30,
    val nightEnabled: Boolean = true,
    /** Nachtruhe von/bis in Minuten ab Mitternacht. */
    val nightFrom: Int = 22 * 60,
    val nightTo: Int = 6 * 60,
    /** Eigene Preisgrenzen in ct/kWh (Endpreis inkl. Aufschlag). null = Vergleich mit dem Tag. */
    val priceCheap: Double? = null,
    val priceExpensive: Double? = null,
    /** ct/kWh, die zum Börsenpreis dazukommen (Netz, Steuern). */
    val surcharge: Double = 0.0,
    /** Ohne eigene Grenzen: ab so viel ct/kWh Ersparnis durchs Warten orange ("lieber warten"). */
    val waitFrom: Double = 2.0,
    /** Ab so viel ct/kWh Ersparnis rot ("nur das Nötigste"). */
    val redFrom: Double = 5.0,
)

/**
 * Lesen und Schreiben von `geraete.yaml`. Das Format ist bewusst einfach (Zeilen `schluessel: wert`),
 * weil die Firmware es ohne YAML-Bibliothek liest. Die Regeln hier entsprechen denen der Firmware.
 */
object DeviceControlFormat {
    /** Die Firmware liest höchstens 60 Bytes Nachricht (UTF-8, Umlaute zählen doppelt). */
    const val MAX_MESSAGE = 60
    const val MIN_INTERVAL = 1
    const val MAX_INTERVAL = 60

    /** Zonen, für die es Preis und CO2 gibt. */
    val ZONES = listOf("AT", "DE", "CH", "IT-NORD")

    private val REPLACE = mapOf('€' to "EUR", 'ẞ' to "SS")
    private const val KEEP = "äöüÄÖÜß"

    fun parse(text: String): DeviceControl {
        var c = DeviceControl()
        var display: String? = null
        var mode: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val rest = line.substring(colon + 1)
            val v = value(rest)
            when (key) {
                "anzeige" -> display = v.lowercase()
                "modus" -> mode = v.lowercase()
                "takt" -> v.toIntOrNull()?.takeIf { it in MIN_INTERVAL..MAX_INTERVAL }?.let { c = c.copy(interval = it) }
                "zone" -> c = c.copy(zone = v.uppercase().let { if (it == "AUTO") "" else it.take(16) })
                "nachricht" -> c = c.copy(message = unquote(rest).take(MAX_MESSAGE))
                "nachricht_bis" -> c = c.copy(messageUntil = untilOf(v) ?: "")
                "led" -> ledOf(v)?.let { c = c.copy(led = it) }
                "led_helligkeit" -> number(v)?.let { c = c.copy(ledBrightness = Math.round(it).toInt().coerceIn(0, 100)) }
                "nachtruhe" -> c = nightOf(v, c)
                "preis_guenstig" -> c = c.copy(priceCheap = number(v))
                "preis_teuer" -> c = c.copy(priceExpensive = number(v))
                "aufschlag" -> c = c.copy(surcharge = number(v) ?: 0.0)
                "warten_ab" -> c = c.copy(waitFrom = number(v) ?: 2.0)
                "rot_ab" -> c = c.copy(redFrom = number(v) ?: 5.0)
            }
        }
        val d = display
        val m = mode
        c = when {
            d != null -> c.copy(showPrice = "preis" in d, showCo2 = "co2" in d, showForecast = "prognose" in d)
            m != null -> c.copy(showPrice = m == "preis" || m == "strompreis", showCo2 = m == "co2")
            else -> c
        }
        return c
    }

    fun ledOf(value: String): LedMode? = when (value.trim().lowercase()) {
        "auto", "" -> LedMode.AUTO
        "gruen", "grün", "green" -> LedMode.GREEN
        "gelb", "yellow" -> LedMode.YELLOW
        "rot", "red" -> LedMode.RED
        "aus", "off" -> LedMode.OFF
        else -> null
    }

    /**
     * Macht eine Eingabe displaytauglich: das Display kann ASCII und deutsche Umlaute, andere
     * Sonderzeichen werden entfernt. Zeilenumbrüche werden zu Leerzeichen. Höchstens 60 Bytes.
     */
    fun cleanMessage(input: String): String {
        val sb = StringBuilder()
        for (ch in input) {
            when {
                ch in REPLACE -> sb.append(REPLACE.getValue(ch))
                ch in KEEP -> sb.append(ch)
                ch == '\n' || ch == '\r' || ch == '\t' -> sb.append(' ')
                ch.code in 0x20..0x7E -> sb.append(ch)
            }
        }
        var s = sb.toString().replace(Regex(" {2,}"), " ").trim()
        while (byteLength(s) > MAX_MESSAGE) s = s.dropLast(1)
        return s.trimEnd()
    }

    fun byteLength(s: String): Int = s.toByteArray(Charsets.UTF_8).size

    fun render(control: DeviceControl): String = buildString {
        val c = control
        append("# Steuerung fuer alle WostAnzeigen (wird von der App geschrieben)\n")
        append("# anzeige: Seiten im Wechsel (preis, co2, prognose); leer = Display aus\n")
        append("anzeige:")
        val pages = listOfNotNull(
            "preis".takeIf { c.showPrice },
            "co2".takeIf { c.showCo2 },
            "prognose".takeIf { c.showForecast },
        )
        if (pages.isNotEmpty()) append(' ').append(pages.joinToString(", "))
        append('\n')
        append("# takt: Sekunden je Seite\n")
        append("takt: ").append(c.interval.coerceIn(MIN_INTERVAL, MAX_INTERVAL)).append('\n')
        append("# zone: Land fuer Preis und CO2 (AT, DE, CH, IT-NORD); auto = Vorgabe des Geraets\n")
        append("zone: ").append(c.zone.ifBlank { "auto" }).append('\n')
        append("# nachricht: eigene Seite im Wechsel, leer = keine\n")
        append("nachricht:")
        val msg = cleanMessage(c.message)
        if (msg.isNotEmpty()) append(' ').append(quoteIfNeeded(msg))
        append('\n')
        append("# nachricht_bis: JJJJ-MM-TT HH:MM, danach verschwindet sie; leer = nie\n")
        append("nachricht_bis:")
        val until = untilOf(c.messageUntil)
        if (msg.isNotEmpty() && until != null) append(' ').append(until)
        append('\n')
        append("# led: auto (nach Preis), gruen, gelb, rot oder aus\n")
        append("led: ").append(c.led.key).append('\n')
        append("led_helligkeit: ").append(c.ledBrightness.coerceIn(0, 100)).append('\n')
        append("# nachtruhe: von-bis, Display und LED aus; aus = keine\n")
        append("nachtruhe: ")
        if (c.nightEnabled && c.nightFrom != c.nightTo) {
            append(clock(c.nightFrom)).append('-').append(clock(c.nightTo))
        } else {
            append("aus")
        }
        append('\n')
        append("# preis_guenstig / preis_teuer: ct/kWh inkl. Aufschlag; leer = Vergleich mit dem Tag\n")
        append("preis_guenstig:")
        c.priceCheap?.let { append(' ').append(num(it)) }
        append('\n')
        append("preis_teuer:")
        c.priceExpensive?.let { append(' ').append(num(it)) }
        append('\n')
        append("# aufschlag: ct/kWh zum Boersenpreis dazu (Netz, Steuern)\n")
        append("aufschlag: ").append(num(c.surcharge)).append('\n')
        append("# warten_ab / rot_ab: ohne eigene Grenzen spart Warten so viele ct/kWh -> orange / rot\n")
        append("warten_ab: ").append(num(c.waitFrom)).append('\n')
        append("rot_ab: ").append(num(c.redFrom)).append('\n')
    }

    /** "22" oder "22:30" für Minuten ab Mitternacht. */
    fun clock(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        return if (m % 60 == 0) "${m / 60}" else "%d:%02d".format(java.util.Locale.ROOT, m / 60, m % 60)
    }

    /** Prüft "JJJJ-MM-TT HH:MM" (auch mit T) und gibt die Form mit Leerzeichen zurück. */
    fun untilOf(value: String): String? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[ T](\d{1,2}):(\d{2}))?$""").find(value.trim()) ?: return null
        val (y, mo, d, h, mi) = m.destructured
        if (mo.toInt() !in 1..12 || d.toInt() !in 1..31) return null
        val hour = h.ifEmpty { "23" }.toInt()
        val min = mi.ifEmpty { "59" }.toInt()
        if (hour !in 0..23 || min !in 0..59) return null
        return "%s-%s-%s %02d:%02d".format(java.util.Locale.ROOT, y, mo, d, hour, min)
    }

    private fun nightOf(v: String, c: DeviceControl): DeviceControl {
        val n = v.lowercase()
        if (n == "aus" || n == "keine" || n == "nein") return c.copy(nightEnabled = false)
        val dash = n.indexOf('-')
        if (dash <= 0) return c
        val from = minutesOf(n.substring(0, dash)) ?: return c
        val to = minutesOf(n.substring(dash + 1)) ?: return c
        return c.copy(nightEnabled = from != to, nightFrom = from, nightTo = to)
    }

    private fun minutesOf(s: String): Int? {
        val parts = s.trim().split(':')
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = if (parts.size > 1) parts[1].trim().toIntOrNull() ?: return null else 0
        if (h !in 0..24 || m !in 0..59) return null
        return (h % 24) * 60 + m
    }

    private fun number(v: String): Double? = v.replace(',', '.').toDoubleOrNull()

    private fun num(d: Double): String =
        if (d == Math.rint(d)) d.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, d).trimEnd('0')

    /** Wert ohne Kommentar (" #...") und ohne Anführungszeichen, wie in der Firmware. */
    private fun value(rest: String): String {
        val t = rest.trim()
        if (t.length >= 2 && (t[0] == '"' || t[0] == '\'')) {
            val close = t.indexOf(t[0], 1)
            if (close > 0) return t.substring(1, close)
        }
        var v = t
        val hash = v.indexOf(" #")
        if (hash >= 0) v = v.substring(0, hash)
        if (v.startsWith("#")) v = ""
        return v.trim()
    }

    private fun unquote(s: String): String {
        val t = s.trim()
        if (t.length >= 2 && (t[0] == '"' || t[0] == '\'')) {
            val close = t.indexOf(t[0], 1)
            if (close > 0) return t.substring(1, close)
        }
        return t
    }

    /** Nur wenn die Nachricht selbst mit einem Anführungszeichen beginnt, muss sie eingepackt werden. */
    private fun quoteIfNeeded(msg: String): String {
        if (msg[0] != '"' && msg[0] != '\'') return msg
        return if ('"' !in msg) "\"$msg\"" else if ('\'' !in msg) "'$msg'" else msg.trimStart('"', '\'')
    }
}
