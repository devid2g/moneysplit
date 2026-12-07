package com.moneysplit.core

import java.math.BigDecimal
import java.math.RoundingMode

data class CurrencyInfo(val code: String, val name: String, val symbol: String)

/** Valute proposte: EUR + quelle pubblicate dalla BCE (nomi in italiano). */
object CurrencyCatalog {
    val all: List<CurrencyInfo> = listOf(
        CurrencyInfo("EUR", "Euro", "€"),
        CurrencyInfo("USD", "Dollaro USA", "$"),
        CurrencyInfo("GBP", "Sterlina britannica", "£"),
        CurrencyInfo("CHF", "Franco svizzero", "CHF"),
        CurrencyInfo("JPY", "Yen giapponese", "¥"),
        CurrencyInfo("CZK", "Corona ceca", "Kč"),
        CurrencyInfo("DKK", "Corona danese", "kr"),
        CurrencyInfo("HUF", "Fiorino ungherese", "Ft"),
        CurrencyInfo("PLN", "Zloty polacco", "zł"),
        CurrencyInfo("RON", "Leu rumeno", "lei"),
        CurrencyInfo("SEK", "Corona svedese", "kr"),
        CurrencyInfo("NOK", "Corona norvegese", "kr"),
        CurrencyInfo("ISK", "Corona islandese", "kr"),
        CurrencyInfo("TRY", "Lira turca", "₺"),
        CurrencyInfo("AUD", "Dollaro australiano", "A$"),
        CurrencyInfo("BRL", "Real brasiliano", "R$"),
        CurrencyInfo("CAD", "Dollaro canadese", "C$"),
        CurrencyInfo("CNY", "Renminbi cinese", "¥"),
        CurrencyInfo("HKD", "Dollaro di Hong Kong", "HK$"),
        CurrencyInfo("IDR", "Rupia indonesiana", "Rp"),
        CurrencyInfo("ILS", "Shekel israeliano", "₪"),
        CurrencyInfo("INR", "Rupia indiana", "₹"),
        CurrencyInfo("KRW", "Won sudcoreano", "₩"),
        CurrencyInfo("MXN", "Peso messicano", "MX$"),
        CurrencyInfo("MYR", "Ringgit malese", "RM"),
        CurrencyInfo("NZD", "Dollaro neozelandese", "NZ$"),
        CurrencyInfo("PHP", "Peso filippino", "₱"),
        CurrencyInfo("SGD", "Dollaro di Singapore", "S$"),
        CurrencyInfo("THB", "Baht thailandese", "฿"),
        CurrencyInfo("ZAR", "Rand sudafricano", "R")
    )

    private val byCode = all.associateBy { it.code }

    fun info(code: String): CurrencyInfo = byCode[code] ?: CurrencyInfo(code, code, code)

    fun symbol(code: String): String = info(code).symbol

    /** Elenco per la scelta: prima le valute recenti (e la base), poi tutte le altre nell'ordine del catalogo. */
    fun ordered(recent: List<String>, base: String? = null): List<CurrencyInfo> {
        val head = (listOfNotNull(base) + recent).distinct().map { info(it) }
        return head + all.filter { c -> head.none { it.code == c.code } }
    }
}

/** Conversioni e formattazione di importi in valuta. Nessun Double: solo Long e BigDecimal. */
object Money {
    /** Arrotondamento half-even al centesimo di [cents] × [rateNanos] / [RATE_SCALE]. */
    fun convert(cents: Long, rateNanos: Long): Long {
        if (rateNanos == RATE_SCALE) return cents
        return BigDecimal.valueOf(cents)
            .multiply(BigDecimal.valueOf(rateNanos))
            .divide(BigDecimal.valueOf(RATE_SCALE), 0, RoundingMode.HALF_EVEN)
            .longValueExact()
    }

    /**
     * Cambio "1 [from] = x [to]" dai cambi BCE (base EUR), anche incrociato.
     * null se una delle due valute non è nella tabella.
     */
    fun rateNanos(cache: RateCache?, from: String, to: String): Long? {
        if (from == to) return RATE_SCALE
        fun perEur(code: String): Long? = if (code == "EUR") RATE_SCALE else cache?.perEurNanos?.get(code)
        val fromPerEur = perEur(from) ?: return null
        val toPerEur = perEur(to) ?: return null
        if (fromPerEur <= 0L) return null
        return BigDecimal.valueOf(toPerEur)
            .multiply(BigDecimal.valueOf(RATE_SCALE))
            .divide(BigDecimal.valueOf(fromPerEur), 0, RoundingMode.HALF_EVEN)
            .longValueExact()
    }

    /** "1,0812" / "1.0812" -> nanos; null se non valido o <= 0. */
    fun parseRate(raw: String): Long? {
        val clean = raw.trim().replace(" ", "").replace(',', '.')
        if (clean.isEmpty() || clean.count { it == '.' } > 1) return null
        val value = clean.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        return try {
            value.multiply(BigDecimal.valueOf(RATE_SCALE)).setScale(0, RoundingMode.HALF_EVEN).longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    /** nanos -> "1,0812" (senza zeri finali, virgola decimale). */
    fun formatRate(rateNanos: Long): String =
        BigDecimal.valueOf(rateNanos).divide(BigDecimal.valueOf(RATE_SCALE))
            .stripTrailingZeros().toPlainString().replace('.', ',')

    /** "1.234,56 €", "12,00 $", "-3,50 CHF". */
    fun format(cents: Long, currency: String, showSign: Boolean = false): String =
        Format.formatCurrency(cents, showSign).removeSuffix(" €") + " " + CurrencyCatalog.symbol(currency)
}

/** Lettura del file giornaliero BCE `eurofxref-daily.xml`. */
object EcbRates {
    const val URL = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"

    private val TIME = Regex("""time=['"](\d{4}-\d{2}-\d{2})['"]""")
    private val RATE = Regex("""currency=['"]([A-Z]{3})['"]\s+rate=['"]([0-9.]+)['"]""")

    /** null se il contenuto non è un file BCE valido. */
    fun parse(xml: String, fetchedAt: String = ""): RateCache? {
        val date = TIME.find(xml)?.groupValues?.get(1) ?: return null
        val rates = LinkedHashMap<String, Long>()
        for (m in RATE.findAll(xml)) {
            val nanos = Money.parseRate(m.groupValues[2]) ?: continue
            rates[m.groupValues[1]] = nanos
        }
        if (rates.isEmpty()) return null
        return RateCache(date = date, perEurNanos = rates, fetchedAt = fetchedAt)
    }
}
