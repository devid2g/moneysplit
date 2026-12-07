package com.moneysplit.core

import java.util.Locale

data class ParsedReceipt(
    val amountCents: Long?,
    val dateIso: String?,
    val merchant: String?,
    val confidence: String,
    val rawText: String
)

object ReceiptParser {
    private data class CatRule(val categoryNames: List<String>, val keywords: List<String>)
    private data class TotalRule(val regex: Regex, val weight: Int, val allowWithIva: Boolean = true)

    /** Parole chiave per tipo di esercizio: usate solo per riconoscere il nome del negozio. */
    private val CATEGORY_RULES = listOf(
        CatRule(
            listOf("Spesa"),
            listOf(
                "esselunga", "coop", "ipercoop", "conad", "lidl", "eurospin", "carrefour", "pam",
                "despar", "interspar", "eurospar", "aldi", "penny", "tigros", "bennet", "iperal",
                "il gigante", "famila", "sigma", "crai", "todis", "tuodì", "tuodi", "md ", "in's",
                "decò", "deco ", "dok ", "sole365", "naturasi", "natura sì", "iper", "supermercato",
                "alimentari", "panificio", "forno", "macelleria", "salumeria", "pescheria",
                "gastronomia", "ortofrutta", "fruttivendolo", "frutta", "latte", "pane", "pasta", "detersiv"
            )
        ),
        CatRule(
            listOf("Ristoranti"),
            listOf(
                "pizzeria", "pizza", "ristorante", "trattoria", "osteria", "bistrot", "locanda",
                "pasticceria", "gelateria", "rosticceria", "piadineria", "paninoteca", "focacceria",
                "birreria", "enoteca", "sushi", "poke", "mcdonald", "burger", "kfc", "kebab",
                "autogrill", "starbucks", "tavola calda", "coperto", "caffè", "caffe", "espresso",
                "cappuccino", "cornetto", "brioche", "spritz", "bar ", "pub "
            )
        ),
        CatRule(
            listOf("Salute"),
            listOf(
                "farmacia", "parafarmacia", "sanitaria", "farmaco", "medicinale", "ticket sanitario",
                "dentista", "oculista", "ottica", "clinica", "poliambulatorio", "laboratorio",
                "fisioterap", "analisi", "ospedale", "asl ", "dott."
            )
        ),
        CatRule(
            listOf("Trasporti"),
            listOf(
                "eni station", "eni ", "agip", "q8", "tamoil", "esso", "ip matic", "totalerg",
                "beyfin", "carburante", "benzina", "gasolio", "diesel", "gpl", "metano",
                "self service", "autostrade", "telepass", "pedaggio", "trenitalia", "trenord",
                "italo", "flixbus", "parcheggio", "parking", "sosta", "autolavaggio", "officina",
                "gommista", "revisione", "taxi", "uber", "biglietto bus", "metro"
            )
        ),
        CatRule(
            listOf("Bollette"),
            listOf("enel", "plenitude", "a2a", "iren", "hera", "acea", "sorgenia", "luce", "gas", "bolletta", "tari", "fornitura")
        ),
        CatRule(
            listOf("Abbonamenti"),
            listOf("fastweb", "vodafone", "windtre", "iliad", "tim ", "netflix", "spotify", "sky ", "dazn", "amazon prime")
        ),
        CatRule(
            listOf("Casa e Mutuo"),
            listOf(
                "ikea", "leroy merlin", "tecnomat", "bricoman", "bricocenter", "bricofer", "brico",
                "obi ", "kasanova", "mondo convenienza", "maisons du monde", "acqua & sapone",
                "acqua e sapone", "tigotà", "tigota", "ferramenta", "casalinghi", "arredamento",
                "condominio", "affitto"
            )
        ),
        CatRule(
            listOf("Tempo Libero"),
            listOf(
                "cinema", "uci cinema", "the space", "teatro", "feltrinelli", "mondadori", "libreria",
                "decathlon", "palestra", "virgin active", "mcfit", "piscina", "terme", "museo", "concerto"
            )
        )
    )

    private val KNOWN_MERCHANT_HINTS = CATEGORY_RULES.flatMap { it.keywords }.filter { it.trim().length >= 4 }

    private val IGNORE_MERCHANT_PATTERNS = listOf(
        Regex("documento\\s+commerciale", RegexOption.IGNORE_CASE),
        Regex("vendita\\s+o\\s+prestazione", RegexOption.IGNORE_CASE),
        Regex("scontrino", RegexOption.IGNORE_CASE),
        Regex("ricevuta\\s+fiscale", RegexOption.IGNORE_CASE),
        Regex("copia\\s+cliente", RegexOption.IGNORE_CASE),
        Regex("non\\s+fiscale", RegexOption.IGNORE_CASE),
        Regex("p\\.?\\s*iva", RegexOption.IGNORE_CASE),
        Regex("partita\\s+iva", RegexOption.IGNORE_CASE),
        Regex("\\bp\\.?\\s*i\\.?\\s*[:\\d]", RegexOption.IGNORE_CASE),
        Regex("\\bc\\.?\\s*f\\.?\\s*[:\\s\\d]", RegexOption.IGNORE_CASE),
        Regex("cod\\.?\\s*fisc", RegexOption.IGNORE_CASE),
        Regex("codice\\s+fiscale", RegexOption.IGNORE_CASE),
        Regex("\\brea\\b", RegexOption.IGNORE_CASE),
        Regex("reg\\.?\\s*imp", RegexOption.IGNORE_CASE),
        Regex("cap\\.?\\s*soc", RegexOption.IGNORE_CASE),
        Regex("sede\\s+(legale|operativa|amm)", RegexOption.IGNORE_CASE),
        Regex("^(via|v\\.?\\s*le|viale|piazza|p\\.?\\s*zza|p\\.?\\s*za|corso|c\\.?\\s*so|largo|strada|loc\\.?|fraz\\.?|s\\.?\\s*s\\.?|s\\.?\\s*p\\.?)\\s+", RegexOption.IGNORE_CASE),
        Regex("^(tel|fax|cell)\\.?\\s*[:\\d]", RegexOption.IGNORE_CASE),
        Regex("(www\\.|https?://|@|\\.(it|com|eu|net)\\b)", RegexOption.IGNORE_CASE),
        Regex("^\\d{5}\\s+"),
        Regex("^(rt|mf|doc\\.?\\s*n|cassa|operatore|num\\.?)\\s*[:#\\d]", RegexOption.IGNORE_CASE),
        Regex("^(data|ora|del)\\s*[:\\s]", RegexOption.IGNORE_CASE),
        Regex("^(descrizione|prezzo|quantit[aà]?|importo|iva|euro|totale|subtotale)\\b", RegexOption.IGNORE_CASE),
        Regex("^(benvenut|grazie|arrivederci)", RegexOption.IGNORE_CASE),
        Regex("^\\d{1,2}\\s*[/.\\-]\\s*\\d{1,2}\\s*[/.\\-]\\s*\\d{2,4}"),
        Regex("^[\\d\\s\\W]+$")
    )

    private val EXCLUDED_NON_TOTAL = Regex(
        "\\b(resto|di\\s+cui\\s+iva|totale\\s+iva|aliquota|imponibile|sconto|sconti|punti|risparmio|arrotondamento|omaggio|buono\\s+sconto|totale\\s+pezzi|totale\\s+articoli)\\b",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUDED_FALLBACK = Regex(
        "\\b(sub[\\s-]?totale|resto|iva|aliquota|imponibile|sconto|sconti|punti|risparmio|contant[ie]|arrotondamento|pezzi|articoli)\\b",
        RegexOption.IGNORE_CASE
    )
    private val PURE_IVA_SUFFIX = Regex(
        "\\b(di\\s+cui\\s+iva|iva\\s+\\d|imponibile|resto\\b|scont[oi]\\b|punti\\b).*$",
        RegexOption.IGNORE_CASE
    )

    private val TOTAL_RULES = listOf(
        TotalRule(Regex("t[o0]t(?:al[ef]|\\.)\\s+c[o0]mpl(?:essivo|\\.?)", RegexOption.IGNORE_CASE), 100, true),
        TotalRule(Regex("t[o0]t(?:al[ef]|\\.)\\s*(euro|eur|€|\\be\\b)", RegexOption.IGNORE_CASE), 98, true),
        TotalRule(Regex("importo\\s+(pagato|dovuto|totale)", RegexOption.IGNORE_CASE), 95, true),
        TotalRule(Regex("t[o0]t(?:al[ef]|\\.)\\s*(pagato|dovuto|[ad]a?\\s+pagare)", RegexOption.IGNORE_CASE), 95, true),
        TotalRule(Regex("(netto\\s+)?[ad]a?\\s+pagare\\b", RegexOption.IGNORE_CASE), 92, true),
        TotalRule(Regex("pag(?:amento|\\.)?\\s*elettronic[oa]", RegexOption.IGNORE_CASE), 88, true),
        TotalRule(
            Regex("\\b(pagobancomat|bancomat|carta\\s+di\\s+(credito|debito)|contactless|mastercard|visa|satispay|apple\\s+pay|google\\s+pay|pagato\\s+(carta|bancomat|pos))\\b", RegexOption.IGNORE_CASE),
            84, true
        ),
        TotalRule(Regex("\\bt[o0]tal[ef]\\b", RegexOption.IGNORE_CASE), 78, true),
        TotalRule(Regex("\\btot\\.?(?:\\s|$|€|eur|\\d)", RegexOption.IGNORE_CASE), 74, true),
        TotalRule(Regex("\\bsub[\\s-]?t[o0]tal[ef]\\b", RegexOption.IGNORE_CASE), 45, false)
    )

    private val CONTANTI_REGEX = Regex("\\bcontant[ie]\\b", RegexOption.IGNORE_CASE)
    private val RESTO_REGEX = Regex("\\bresto\\b", RegexOption.IGNORE_CASE)

    private val ITALIAN_MONTHS = mapOf(
        "gen" to 1, "gennaio" to 1, "feb" to 2, "febbraio" to 2, "mar" to 3, "marzo" to 3,
        "apr" to 4, "aprile" to 4, "mag" to 5, "maggio" to 5, "giu" to 6, "giugno" to 6,
        "lug" to 7, "luglio" to 7, "ago" to 8, "agosto" to 8, "set" to 9, "sett" to 9,
        "settembre" to 9, "ott" to 10, "ottobre" to 10, "nov" to 11, "novembre" to 11,
        "dic" to 12, "dicembre" to 12
    )

    private fun sanitizeLineForMoney(line: String): String {
        var s = line
        s = s.replace(Regex("\\b\\d{1,2}\\s*[/.\\-]\\s*\\d{1,2}\\s*[/.\\-]\\s*\\d{2,4}\\b"), " ")
        s = s.replace(Regex("\\b\\d{4}\\s*[/.\\-]\\s*\\d{1,2}\\s*[/.\\-]\\s*\\d{1,2}\\b"), " ")
        s = s.replace(Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b"), " ")
        s = s.replace(Regex("\\b\\d{1,2}\\.\\d{2}\\.\\d{2}\\b"), " ")
        s = s.replace(Regex("\\b(?:ore|ora|h\\.?)\\s*\\d{1,2}[.:]\\d{2}\\b", RegexOption.IGNORE_CASE), " ")
        s = s.replace(Regex("\\d+(?:[,.]\\s*\\d+)?\\s*%"), " ")
        s = s.replace(Regex("\\b\\d+[,.]\\s*\\d+\\s*(?:kg|gr|g|mg|ml|cl|lt|l|pz|pezzi|un|conf|x)\\b", RegexOption.IGNORE_CASE), " ")
        s = s.replace(Regex("(?:^|[\\s(])-\\s*(?:€|eur)?\\s*\\d+(?:[.,]\\d{3})*\\s*[,.]\\s*\\d{2}\\b", RegexOption.IGNORE_CASE), " ")

        s = s.replace(Regex("(\\d\\s*[,.]\\s*[0-9])[Oo]\\b"), "$10")
        s = s.replace(Regex("(\\d\\s*[,.]\\s*)[Oo]([0-9])\\b"), "$10$2")
        s = s.replace(Regex("\\b[Oo](\\s*[,.]\\s*\\d{2})\\b"), "0$1")
        s = s.replace(Regex("(\\d)[Oo](\\s*[,.]\\s*\\d{2})\\b"), "$10$2")
        return s
    }

    private fun extractMoneyValuesFromLine(line: String, allowSemicolon: Boolean = false): List<Long> {
        val sanitized = sanitizeLineForMoney(line)
        val sep = if (allowSemicolon) "[,.;]" else "[,.]"
        val regex = Regex(
            "(?:€|eur|\\bE(?=\\s*\\d))?\\s*(?<!\\d)(\\d{1,3}(?:\\.\\d{3})+|\\d{1,3}(?:,\\d{3})+|\\d{1,5})\\s*$sep\\s*(\\d{2})(?!\\d)",
            RegexOption.IGNORE_CASE
        )
        val values = mutableListOf<Long>()
        for (m in regex.findAll(sanitized)) {
            val intPart = m.groupValues[1].replace(Regex("[.,]"), "").toLongOrNull() ?: continue
            val centsPart = m.groupValues[2].toLongOrNull() ?: continue
            val cents = intPart * 100L + centsPart
            if (cents in 1L..10_000_000L) values.add(cents)
        }
        return values
    }

    private fun isPureAmountLine(line: String): Boolean {
        val cleaned = line
            .replace(Regex("(?:€|eur|euro|\\b[a-z]\\b)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[\\d.,\\s*#+\\-]"), "")
            .trim()
        return cleaned.length <= 1 && extractMoneyValuesFromLine(line).isNotEmpty()
    }

    private fun extractTotalCents(lines: List<String>): Pair<Long?, Boolean> {
        data class Candidate(val cents: Long, val weight: Int, val lineIndex: Int)
        val candidates = mutableListOf<Candidate>()
        var contantiCents: Long? = null
        var contantiIdx = -1
        var restoCents: Long? = null

        for (i in lines.indices) {
            val line = lines[i]
            if (CONTANTI_REGEX.containsMatchIn(line) && !RESTO_REGEX.containsMatchIn(line)) {
                val value = extractMoneyValuesFromLine(line).lastOrNull()
                    ?: if (i + 1 < lines.size && isPureAmountLine(lines[i + 1])) {
                        extractMoneyValuesFromLine(lines[i + 1]).lastOrNull()
                    } else null
                if (value != null) {
                    contantiCents = value
                    contantiIdx = i
                }
            }
            if (RESTO_REGEX.containsMatchIn(line)) {
                val value = extractMoneyValuesFromLine(line).lastOrNull()
                    ?: if (i + 1 < lines.size && isPureAmountLine(lines[i + 1])) {
                        extractMoneyValuesFromLine(lines[i + 1]).lastOrNull()
                    } else null
                if (value != null) restoCents = value
            }

            val rule = TOTAL_RULES.firstOrNull { it.regex.containsMatchIn(line) } ?: continue
            if (EXCLUDED_NON_TOTAL.containsMatchIn(line)) {
                if (rule.weight < 88 || !rule.allowWithIva) continue
            }

            val lineForMoney = if (rule.allowWithIva) {
                line.replace(PURE_IVA_SUFFIX, "").trim()
            } else line

            val same = extractMoneyValuesFromLine(lineForMoney, allowSemicolon = true)
            if (same.isNotEmpty()) {
                candidates.add(Candidate(same.last(), rule.weight, i))
                continue
            }
            if (i + 1 < lines.size && !EXCLUDED_NON_TOTAL.containsMatchIn(lines[i + 1])) {
                val next = extractMoneyValuesFromLine(lines[i + 1], allowSemicolon = true)
                if (next.isNotEmpty()) {
                    candidates.add(Candidate(next.last(), rule.weight - 3, i))
                    continue
                }
            }
            if (i - 1 >= 0 && isPureAmountLine(lines[i - 1])) {
                val prev = extractMoneyValuesFromLine(lines[i - 1], allowSemicolon = true)
                if (prev.isNotEmpty()) {
                    candidates.add(Candidate(prev.last(), rule.weight - 6, i))
                    continue
                }
            }
            if (i + 2 < lines.size && isPureAmountLine(lines[i + 2])) {
                val next2 = extractMoneyValuesFromLine(lines[i + 2], allowSemicolon = true)
                if (next2.isNotEmpty()) {
                    candidates.add(Candidate(next2.last(), rule.weight - 8, i))
                }
            }
        }

        if (contantiCents != null && restoCents != null && contantiCents > restoCents) {
            candidates.add(Candidate(contantiCents - restoCents, 86, contantiIdx))
        } else if (contantiCents != null && restoCents == null) {
            candidates.add(Candidate(contantiCents, 60, contantiIdx))
        }

        if (candidates.isNotEmpty()) {
            val counts = candidates.groupingBy { it.cents }.eachCount()
            var best = candidates.first()
            var bestScore = -1.0
            for (c in candidates) {
                val corroboration = ((counts[c.cents] ?: 1) - 1) * 18.0
                val posBonus = (c.lineIndex.toDouble() / lines.size.coerceAtLeast(1)) * 4.0
                val score = c.weight + corroboration + posBonus
                if (score > bestScore) {
                    bestScore = score
                    best = c
                }
            }
            return best.cents to true
        }

        val startIdx = lines.size / 3
        var best = 0L
        for (i in startIdx until lines.size) {
            if (EXCLUDED_FALLBACK.containsMatchIn(lines[i])) continue
            for (v in extractMoneyValuesFromLine(lines[i])) if (v > best) best = v
        }
        if (best == 0L) {
            for (line in lines) {
                if (EXCLUDED_FALLBACK.containsMatchIn(line)) continue
                for (v in extractMoneyValuesFromLine(line)) if (v > best) best = v
            }
        }
        return (if (best > 0L) best else null) to false
    }

    private fun extractDateIso(lines: List<String>): String? {
        data class DateCand(val iso: String, val score: Int, val lineIndex: Int)
        val candidates = mutableListOf<DateCand>()
        val dmy = Regex("\\b(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{2,4})\\b")
        val ymd = Regex("\\b(20\\d{2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\b")
        val textMonth = Regex(
            "\\b(\\d{1,2})\\s+(gen(?:naio)?|feb(?:braio)?|mar(?:zo)?|apr(?:ile)?|mag(?:gio)?|giu(?:gno)?|lug(?:lio)?|ago(?:sto)?|sett?(?:embre)?|ott(?:obre)?|nov(?:embre)?|dic(?:embre)?)\\.?\\s+(\\d{2,4})\\b",
            RegexOption.IGNORE_CASE
        )

        fun push(year: Int, month: Int, day: Int, line: String, idx: Int) {
            val fy = if (year < 100) year + 2000 else year
            if (fy !in 2015..2099 || month !in 1..12 || day !in 1..31) return
            val iso = String.format(Locale.US, "%04d-%02d-%02d", fy, month, day)
            if (!Format.isValidIsoDate(iso)) return
            var score = 0
            if (Regex("\\b\\d{1,2}[:.]\\d{2}\\b").containsMatchIn(line)) score += 4
            if (Regex("\\b(data|del|rt|doc|emesso|ora|scontrino)\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) score += 2
            if (Regex("\\b(scad|valid|nasc|autorizz|reg\\.|promoz|fino\\s+al)\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) score -= 5
            if (idx >= lines.size / 2) score += 1
            candidates.add(DateCand(iso, score, idx))
        }

        for (i in lines.indices) {
            val line = lines[i]
            for (m in dmy.findAll(line)) {
                push(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt(), line, i)
            }
            for (m in ymd.findAll(line)) {
                push(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), line, i)
            }
            for (m in textMonth.findAll(line)) {
                val month = ITALIAN_MONTHS[m.groupValues[2].lowercase(Locale.ITALIAN)] ?: continue
                push(m.groupValues[3].toInt(), month, m.groupValues[1].toInt(), line, i)
            }
        }

        return candidates
            .sortedWith(compareByDescending<DateCand> { it.score }.thenByDescending { it.lineIndex })
            .firstOrNull()?.iso
    }

    private fun formatMerchantName(raw: String): String {
        val cleaned = raw
            .replace(Regex("\\b(s\\.?\\s*p\\.?\\s*a\\.?|s\\.?\\s*r\\.?\\s*l\\.?|s\\.?\\s*n\\.?\\s*c\\.?|s\\.?\\s*a\\.?\\s*s\\.?|soc\\.?\\s*coop\\.?)(?=\\s|$|[.,;])", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[*#_~=|]+"), " ")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[\\s.,;:-]+$"), "")
            .trim()
        if (cleaned.isEmpty()) return ""
        return cleaned.lowercase(Locale.ITALIAN)
            .replace(Regex("(^|\\s|')([a-zàèéìòù])")) { mr ->
                mr.groupValues[1] + mr.groupValues[2].uppercase(Locale.ITALIAN)
            }
            .take(48)
    }

    private fun extractMerchant(lines: List<String>): String? {
        var firstValid: String? = null
        for (rawLine in lines.take(12)) {
            val line = rawLine.trim()
            if (line.length < 3) continue
            if (IGNORE_MERCHANT_PATTERNS.any { it.containsMatchIn(line) }) continue
            if (extractMoneyValuesFromLine(line).isNotEmpty()) continue

            val letters = line.count { it.isLetter() }
            val digits = line.count { it.isDigit() }
            if (letters < 3 || digits > letters) continue

            val formatted = formatMerchantName(line)
            if (formatted.length < 3) continue
            if (firstValid == null) firstValid = formatted

            val lower = formatted.lowercase(Locale.ITALIAN)
            if (KNOWN_MERCHANT_HINTS.any { lower.contains(it.trim()) }) return formatted
        }
        return firstValid
    }

    fun parseItalianReceiptText(rawText: String): ParsedReceipt {
        val lines = rawText.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val (amountCents, fromKeyword) = extractTotalCents(lines)
        val dateIso = extractDateIso(lines)
        val merchant = extractMerchant(lines)
        val confidence = when {
            amountCents != null && fromKeyword && (merchant != null || dateIso != null) -> "high"
            amountCents != null -> "medium"
            else -> "low"
        }
        return ParsedReceipt(
            amountCents = amountCents,
            dateIso = dateIso,
            merchant = merchant,
            confidence = confidence,
            rawText = rawText.trim()
        )
    }

    fun getSampleReceiptTexts(): List<String> {
        val iso = Format.toIsoDate()
        val p = iso.split("-")
        val itDate = "${p[2]}/${p[1]}/${p[0]}"
        return listOf(
            """ESSELUNGA S.P.A.
VIA MILANO 42 - MONZA
P.IVA 04916380159
DOCUMENTO COMMERCIALE
LATTE FRESCO 1L          4%    1,65
PASTA BARILLA 500G       4%    1,39
FRUTTA E VERDURA         4%   12,80
POLLO PETTO A FETTE     10%    8,90
DETERSIVO LAVATRICE     22%    6,45
OLIO EXTRAVERGINE       4%    11,20
PANE INTEGRALE           4%    2,40
TOTALE COMPLESSIVO            44,79
Pagamento elettronico         44,79
$itDate 18:24  RT 9920184""",
            """FARMACIA SAN MARCO SRL
CORSO ITALIA 18
DOCUMENTO COMMERCIALE
PARACETAMOLO 1000       10%    8,50
INTEGRATORE VITAMINA D  10%   16,90
CEROTTI ASSORTITI       22%    4,20
TOTALE EURO                   29,60
PAGATO BANCOMAT               29,60
DATA $itDate 11:05""",
            """PIZZERIA DA LUIGI SNC
PIAZZA GARIBALDI 7
DOCUMENTO COMMERCIALE
COPERTO x2                    4,00
PIZZA MARGHERITA              8,50
PIZZA DIAVOLA                10,00
BIRRA MEDIA x2               11,00
ACQUA NATURALE                2,50
TIRAMISU                      6,00
IMPORTO PAGATO               42,00
$itDate 21:40"""
        )
    }
}
