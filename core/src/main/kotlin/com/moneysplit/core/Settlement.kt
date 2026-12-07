package com.moneysplit.core

import kotlin.math.min

/** Trasferimento suggerito per pareggiare i conti: [fromId] deve [amountCents] a [toId]. */
data class Transfer(
    val fromId: String,
    val toId: String,
    val amountCents: Long
)

/**
 * Divisione delle spese e conguaglio, indipendenti dal modello dati dell'evento.
 * Derivato da BilancioFamiglia `Settlement`: tutti i risultati sono deterministici, così ogni
 * telefono ottiene le stesse quote e gli stessi trasferimenti a partire dagli stessi dati.
 */
object Settlement {
    /**
     * Da chi parte l'assegnazione dei centesimi di resto: con un [seed] (l'id della spesa) il resto
     * ruota fra i partecipanti in modo deterministico invece di andare sempre al primo.
     * `String.hashCode` è definito dalla specifica Java, quindi è stabile tra dispositivi.
     */
    private fun remainderStart(seed: String, size: Int): Int =
        if (seed.isEmpty() || size == 0) 0 else Math.floorMod(seed.hashCode(), size)

    /** Divide [amountCents] in parti uguali tra [ids]; la somma delle quote è sempre esatta. */
    fun splitEqualCents(amountCents: Long, ids: List<String>, seed: String = ""): Map<String, Long> {
        if (ids.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Long>(ids.size)
        val base = amountCents / ids.size
        val remainder = amountCents - base * ids.size
        val start = remainderStart(seed, ids.size)
        ids.forEachIndexed { index, id ->
            val position = Math.floorMod(index - start, ids.size)
            result[id] = base + if (position < remainder) 1L else 0L
        }
        return result
    }

    /**
     * Numero ridotto di trasferimenti (greedy: debitore maggiore verso creditore maggiore) che
     * azzera i saldi netti [netCents] (positivo = deve ricevere, negativo = deve dare).
     * A parità di importo si ordina per id, per avere lo stesso risultato su ogni telefono.
     * La somma dei saldi deve essere zero; un eventuale scarto non viene assegnato.
     */
    fun minimalTransfers(netCents: Map<String, Long>): List<Transfer> {
        class Bucket(val id: String, var remaining: Long)

        val order = compareByDescending<Bucket> { it.remaining }.thenBy { it.id }
        val debtors = netCents.filterValues { it < 0L }.map { Bucket(it.key, -it.value) }.sortedWith(order)
        val creditors = netCents.filterValues { it > 0L }.map { Bucket(it.key, it.value) }.sortedWith(order)

        val transfers = mutableListOf<Transfer>()
        var di = 0
        var ci = 0
        while (di < debtors.size && ci < creditors.size) {
            val d = debtors[di]
            val c = creditors[ci]
            val amount = min(d.remaining, c.remaining)
            if (amount > 0L) transfers.add(Transfer(d.id, c.id, amount))
            d.remaining -= amount
            c.remaining -= amount
            if (d.remaining == 0L) di += 1
            if (c.remaining == 0L) ci += 1
        }
        return transfers
    }
}
