package io.github.elitap.co2ampel.domain

import java.time.Instant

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
