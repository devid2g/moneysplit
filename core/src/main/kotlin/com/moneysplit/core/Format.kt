package com.moneysplit.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

object Format {
    private val ITALIAN_MONTHS = listOf(
        "Gennaio", "Febbraio", "Marzo", "Aprile", "Maggio", "Giugno",
        "Luglio", "Agosto", "Settembre", "Ottobre", "Novembre", "Dicembre"
    )

    private val ITALIAN_MONTHS_SHORT = listOf(
        "Gen", "Feb", "Mar", "Apr", "Mag", "Giu",
        "Lug", "Ago", "Set", "Ott", "Nov", "Dic"
    )

    fun formatCurrency(cents: Long, showSign: Boolean = false): String {
        val absEuros = abs(cents) / 100.0
        val raw = String.format(Locale.US, "%.2f", absEuros)
        val parts = raw.split(".")
        val intPart = parts[0]
        val decPart = parts[1]
        val sb = StringBuilder()
        var count = 0
        for (i in intPart.length - 1 downTo 0) {
            sb.append(intPart[i])
            count += 1
            if (count % 3 == 0 && i > 0) sb.append('.')
        }
        val formattedInt = sb.reverse().toString()
        val sign = when {
            cents < 0 -> "-"
            showSign && cents > 0 -> "+"
            else -> ""
        }
        return "$sign$formattedInt,$decPart €"
    }

    fun formatEur(amountEur: Double, showSign: Boolean = false): String =
        formatCurrency((amountEur * 100.0).roundToLong(), showSign)

    /** Limite di sicurezza per un singolo importo (10 milioni di euro). */
    private const val MAX_AMOUNT_CENTS = 1_000_000_000L

    /**
     * Converte un importo scritto dall'utente in centesimi, senza passare da Double.
     * Accetta il formato italiano con punto delle migliaia ("1.234,56", "1.234"), la sola virgola
     * ("12,5") e il punto decimale ("12.50"); spazi e simbolo € vengono ignorati.
     * Restituisce null per importi non validi, <= 0, con più di 2 decimali o oltre il limite.
     */
    fun parseAmountToCents(raw: String): Long? {
        val cleaned = raw.trim().replace(Regex("[\\s\u00A0€]"), "")
        if (cleaned.isEmpty()) return null
        val thousands = Regex("^\\d{1,3}(\\.\\d{3})+$")
        val normalized = when {
            // "1.234,56": punto = migliaia, virgola = decimali
            cleaned.contains(',') -> {
                if (cleaned.count { it == ',' } > 1) return null
                val intPart = cleaned.substringBefore(',')
                if (intPart.contains('.') && !thousands.matches(intPart)) return null
                intPart.replace(".", "") + "." + cleaned.substringAfter(',')
            }
            // "1.234" o "12.345.678": solo punti a gruppi di 3 = migliaia
            thousands.matches(cleaned) -> cleaned.replace(".", "")
            // "12.5" / "12.50": punto decimale
            else -> cleaned
        }
        if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(normalized)) return null
        val cents = try {
            java.math.BigDecimal(normalized).movePointRight(2).longValueExact()
        } catch (_: ArithmeticException) {
            return null
        } catch (_: NumberFormatException) {
            return null
        }
        if (cents <= 0L || cents > MAX_AMOUNT_CENTS) return null
        return cents
    }

    /**
     * Filtro per i campi importo mentre si scrive: solo cifre e un separatore decimale, al massimo
     * 2 decimali (il terzo viene ignorato). La virgola è il separatore decimale; con la virgola i
     * punti prima valgono come migliaia ("1.234,56"); senza virgola un solo punto è decimale
     * ("12.50"), più punti sono migliaia ("1.234.567"). Così un importo digitato è sempre valido
     * al centesimo e le quote si ricalcolano subito.
     */
    fun sanitizeAmountInput(raw: String): String {
        val cleaned = raw.filter { it.isDigit() || it == ',' || it == '.' }
        val comma = cleaned.indexOf(',')
        if (comma >= 0) {
            val intPart = cleaned.substring(0, comma)
            val decimals = cleaned.substring(comma + 1).filter { it.isDigit() }.take(2)
            return "$intPart,$decimals"
        }
        if (cleaned.count { it == '.' } == 1) {
            val dot = cleaned.indexOf('.')
            return cleaned.substring(0, dot) + "." + cleaned.substring(dot + 1).take(2)
        }
        return cleaned
    }

    fun centsToInputString(cents: Long): String =
        String.format(Locale.US, "%.2f", cents / 100.0).replace(".", ",")

    fun toMonthKey(calendar: Calendar = Calendar.getInstance()): String {
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        return String.format(Locale.US, "%04d-%02d", year, month)
    }

    /** "2026-11-05" -> "05/11/2026" (data mostrata all'utente). */
    fun isoDateToDisplay(iso: String): String {
        if (!isValidIsoDate(iso)) return iso
        val (y, m, d) = iso.split("-")
        return "$d/$m/$y"
    }

    /** Data ISO -> mezzanotte UTC in millisecondi (formato del DatePicker Material 3). */
    fun isoDateToUtcMillis(iso: String): Long? {
        if (!isValidIsoDate(iso)) return null
        val (y, m, d) = iso.split("-").map { it.toInt() }
        return Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(y, m - 1, d)
        }.timeInMillis
    }

    /** Millisecondi UTC del DatePicker -> data ISO, senza slittamenti di fuso orario. */
    fun utcMillisToIsoDate(millis: Long): String =
        toIsoDate(Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis })

    fun toIsoDate(calendar: Calendar = Calendar.getInstance()): String {
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    fun parseMonthKey(monthKey: String): Pair<Int, Int> {
        val parts = monthKey.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
        return y to m
    }

    fun shiftMonthKey(monthKey: String, deltaMonths: Int): String {
        val (year, month) = parseMonthKey(monthKey)
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return toMonthKey(cal)
    }

    fun formatMonthLabel(monthKey: String): String {
        val (year, month) = parseMonthKey(monthKey)
        val name = ITALIAN_MONTHS.getOrNull(month - 1) ?: ""
        return "$name $year".trim()
    }

    fun formatShortMonthLabel(monthKey: String): String {
        val (_, month) = parseMonthKey(monthKey)
        return ITALIAN_MONTHS_SHORT.getOrNull(month - 1) ?: monthKey
    }

    fun formatItalianDate(isoDate: String): String {
        val parts = isoDate.split("-")
        if (parts.size != 3) return isoDate
        val year = parts[0].toIntOrNull() ?: return isoDate
        val month = parts[1].toIntOrNull() ?: return isoDate
        val day = parts[2].toIntOrNull() ?: return isoDate
        val monthLabel = ITALIAN_MONTHS_SHORT.getOrNull(month - 1) ?: return isoDate
        return String.format(Locale.US, "%02d %s %04d", day, monthLabel, year)
    }

    fun formatDayGroupLabel(isoDate: String, todayIso: String = toIsoDate()): String {
        if (isoDate == todayIso) return "Oggi"
        val parts = todayIso.split("-")
        if (parts.size == 3) {
            val y = parts[0].toIntOrNull()
            val m = parts[1].toIntOrNull()
            val d = parts[2].toIntOrNull()
            if (y != null && m != null && d != null) {
                val cal = Calendar.getInstance().apply {
                    clear()
                    set(y, m - 1, d)
                    add(Calendar.DAY_OF_MONTH, -1)
                }
                if (isoDate == toIsoDate(cal)) return "Ieri"
            }
        }
        return formatItalianDate(isoDate)
    }

    fun isValidIsoDate(value: String): Boolean {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(value)) return false
        val parts = value.split("-")
        val y = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false
        val d = parts[2].toIntOrNull() ?: return false
        if (m !in 1..12 || d !in 1..31) return false
        val cal = Calendar.getInstance().apply {
            isLenient = false
            clear()
            set(y, m - 1, d)
        }
        return try {
            cal.get(Calendar.YEAR) == y &&
                cal.get(Calendar.MONTH) == m - 1 &&
                cal.get(Calendar.DAY_OF_MONTH) == d
        } catch (_: Exception) {
            false
        }
    }

    fun getInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "?"
        if (parts.size == 1) return parts[0].take(2).uppercase(Locale.ITALIAN)
        return "${parts[0][0]}${parts[1][0]}".uppercase(Locale.ITALIAN)
    }

    fun formatIsoToLocalDateTime(
        isoUtc: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val raw = isoUtc.trim()
        if (raw.isBlank()) return ""
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX"
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    this.timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed: Date = parser.parse(raw) ?: continue
                val out = SimpleDateFormat("dd/MM HH:mm", Locale.ITALY).apply {
                    this.timeZone = timeZone
                }
                return out.format(parsed)
            } catch (_: Exception) {
            }
        }
        return raw.take(16).replace('T', ' ')
    }
}
