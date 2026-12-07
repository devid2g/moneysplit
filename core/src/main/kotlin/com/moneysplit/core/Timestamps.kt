package com.moneysplit.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Confronto degli orari ISO come istanti (M9): il confronto fra stringhe sbaglia appena i formati
 * differiscono ("10:00:00Z" > "10:00:00.500Z" perché 'Z' > '.') o c'è un fuso esplicito.
 */
object Timestamps {
    private val ISO = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d{1,9}))?(Z|[+-]\d{2}:?\d{2})?$""")

    /** Millisecondi epoch, o null se vuoto o non riconosciuto. */
    fun toMillis(iso: String): Long? {
        val m = ISO.matchEntire(iso.trim()) ?: return null
        val (y, mo, d, h, mi, s) = m.destructured
        val fraction = m.groupValues[7]
        val zone = m.groupValues[8]
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y.toInt(), mo.toInt() - 1, d.toInt(), h.toInt(), mi.toInt(), s.toInt())
        }
        var millis = cal.timeInMillis + (fraction.padEnd(3, '0').take(3).toIntOrNull() ?: 0)
        if (zone.isNotEmpty() && zone != "Z") {
            val sign = if (zone[0] == '-') -1 else 1
            val digits = zone.substring(1).replace(":", "")
            val offsetMin = digits.take(2).toInt() * 60 + digits.drop(2).toInt()
            millis -= sign * offsetMin * 60_000L
        }
        return millis
    }

    /** <0 se [a] è prima di [b]. Un orario vuoto o illeggibile è il più vecchio. */
    fun compare(a: String, b: String): Int {
        val ma = toMillis(a)
        val mb = toMillis(b)
        return when {
            ma != null && mb != null -> ma.compareTo(mb)
            ma == null && mb == null -> a.compareTo(b)
            ma == null -> -1
            else -> 1
        }
    }

    fun fromMillis(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(millis))

    /** Orario di modifica che non torna mai indietro rispetto a [previous], anche con l'orologio sbagliato. */
    fun monotonic(proposed: String, previous: String): String {
        val prev = toMillis(previous) ?: return proposed
        val next = toMillis(proposed)
        return if (next == null || next <= prev) fromMillis(prev + 1) else proposed
    }
}
