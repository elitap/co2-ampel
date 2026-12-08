package io.github.elitap.co2ampel.domain

import java.time.Instant
import java.time.ZoneId

/** Day-Ahead-Börsenpreis einer Gebotszone (Energy-Charts), Preise in EUR/MWh. */
data class PricePoint(val start: Instant, val eurPerMwh: Double)

data class DayAheadPrices(val bzn: String, val points: List<PricePoint>) {
    /** Index des Intervalls, das [now] enthält, sonst -1. Ende = Beginn des nächsten, beim letzten 15 min. */
    fun indexAt(now: Instant): Int {
        for (i in points.indices) {
            val end = points.getOrNull(i + 1)?.start ?: points[i].start.plusSeconds(900)
            if (!now.isBefore(points[i].start) && now.isBefore(end)) return i
        }
        return -1
    }

    /**
     * Günstigstes zusammenhängendes Fenster von [seconds] Sekunden in den geladenen Preisen (Mittelwert),
     * bei Gleichstand das frühere. Dieselbe Rechnung macht die WostAnzeige (strompreisGuenstigstePhase)
     * und schaltet in diesem Fenster die Ampel auf grün.
     * Fenster, die in die Nachtruhe [night] reichen, zählen nicht: dann sind LED und Display aus.
     */
    fun cheapestWindow(
        seconds: Long = 2 * 3600,
        night: NightRest? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        notBefore: Instant? = null,
    ): PriceWindow? {
        var best: PriceWindow? = null
        for (i in points.indices) {
            val end = points[i].start.plusSeconds(seconds)
            var j = i
            var sum = 0.0
            var inNight = false
            while (j < points.size && points[j].start.isBefore(end)) {
                sum += points[j].eurPerMwh
                if (night != null && night.contains(points[j].start, zone)) inNight = true
                j++
            }
            val lastEnd = points.getOrNull(j)?.start ?: points.last().start.plusSeconds(900)
            if (lastEnd.isBefore(end)) break
            if (inNight) continue
            if (notBefore != null && points[i].start.isBefore(notBefore)) continue
            val avg = sum / (j - i)
            if (best == null || avg < best.avgEurPerMwh - 1e-4) best = PriceWindow(points[i].start, end, avg)
        }
        return best
    }
}

/**
 * Handlungsempfehlung wie auf der WostAnzeige: grün = jetzt einschalten, orange = lieber warten,
 * rot = nur das Nötigste. [savingsCt] ist, wie viel ct/kWh man spart, wenn man bis zum günstigsten
 * Fenster ab jetzt wartet (der Aufschlag kürzt sich heraus). [window] null = heute kein Fenster mehr.
 */
data class Advice(val level: Level, val window: PriceWindow?, val savingsCt: Double, val now: Boolean)

/** Ab [waitCt] ct/kWh Ersparnis orange, ab [redCt] rot; im günstigsten Fenster immer grün. */
fun DayAheadPrices.advice(
    now: Instant,
    night: NightRest? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    waitCt: Double = 2.0,
    redCt: Double = 5.0,
): Advice? {
    val i = indexAt(now)
    if (i < 0) return null
    val quarter = Instant.ofEpochSecond(now.epochSecond - Math.floorMod(now.epochSecond, 900L))
    val w = cheapestWindow(night = night, zone = zone, notBefore = quarter) ?: return Advice(Level.GREEN, null, 0.0, false)
    val savings = ctPerKwh(points[i].eurPerMwh - w.avgEurPerMwh)
    if (w.contains(now)) return Advice(Level.GREEN, w, savings, true)
    val level = when {
        savings >= redCt -> Level.RED
        savings >= waitCt -> Level.YELLOW
        else -> Level.GREEN
    }
    return Advice(level, w, savings, false)
}

/** Nachtruhe der WostAnzeige in Minuten ab Mitternacht (Ortszeit), [from] bis ausschließlich [to]. */
data class NightRest(val from: Int, val to: Int) {
    fun contains(t: Instant, zone: ZoneId): Boolean {
        if (from == to) return false
        val lt = t.atZone(zone)
        val m = lt.hour * 60 + lt.minute
        return if (from > to) m >= from || m < to else m >= from && m < to
    }
}

data class PriceWindow(val start: Instant, val end: Instant, val avgEurPerMwh: Double) {
    fun contains(t: Instant) = !t.isBefore(start) && t.isBefore(end)
}

/** EUR/MWh in ct/kWh (Faktor 1/10). */
fun ctPerKwh(eurPerMwh: Double): Double = eurPerMwh / 10.0

/**
 * Gebotszone bei Energy-Charts zur Zone der App. Länder mit mehreren Gebotszonen (IT, DK, NO, SE)
 * haben keinen einheitlichen Preis: dafür null, die App bittet dann um Wahl der Teilzone.
 */
fun biddingZoneFor(zone: String): String? = when (zone) {
    "DE", "LU" -> "DE-LU"
    "IT", "DK", "NO", "SE" -> null
    "IT-NORD" -> "IT-North"
    "IT-CNOR" -> "IT-Centre-North"
    "IT-CSUD" -> "IT-Centre-South"
    "IT-SUD" -> "IT-South"
    "IT-CALA" -> "IT-Calabria"
    "IT-SICI" -> "IT-Sicily"
    "IT-SARD" -> "IT-Sardinia"
    else -> when {
        zone.startsWith("NO-") || zone.startsWith("SE-") || zone.startsWith("DK-") -> zone.substring(3)
        Regex("^[A-Z]{2}$").matches(zone) -> zone
        else -> null
    }
}
