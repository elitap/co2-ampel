package io.github.elitap.co2ampel.domain

import java.text.Collator
import java.time.Instant
import java.util.Locale

/** Land einer Gebotszone ("NO-NO2" -> "NO"), sofern das Land selbst in der Liste ist; sonst null. */
fun parentOf(code: String, codes: Set<String>): String? {
    val i = code.indexOf('-')
    if (i <= 0) return null
    val parent = code.substring(0, i)
    return parent.takeIf { it in codes }
}

data class OrderedZone(val zone: Zone, val isSubZone: Boolean)

/** Wie auf der Webseite: Länder alphabetisch nach Namen, ihre Gebotszonen direkt darunter (nach Code). */
fun orderZones(zones: List<Zone>, language: String): List<OrderedZone> {
    val codes = zones.map { it.code }.toSet()
    val collator = Collator.getInstance(Locale.forLanguageTag(language))
    val countries = zones.filter { parentOf(it.code, codes) == null }
        .sortedWith { a, b -> collator.compare(a.displayName(language), b.displayName(language)) }
    return countries.flatMap { c ->
        listOf(OrderedZone(c, false)) +
            zones.filter { parentOf(it.code, codes) == c.code }.sortedBy { it.code }.map { OrderedZone(it, true) }
    }
}

/** Index des Punkts, dessen Zeit am nächsten an [t] liegt ([times] aufsteigend, nicht leer). */
fun nearestIndex(times: List<Instant>, t: Instant): Int {
    var lo = 0
    var hi = times.size - 1
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (times[mid].isBefore(t)) lo = mid + 1 else hi = mid
    }
    if (lo > 0 && java.time.Duration.between(times[lo - 1], t) < java.time.Duration.between(t, times[lo])) {
        return lo - 1
    }
    return lo
}
