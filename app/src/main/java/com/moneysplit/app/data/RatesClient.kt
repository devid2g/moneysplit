package com.moneysplit.app.data

import com.moneysplit.core.EcbRates
import com.moneysplit.core.RateCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Scarica i cambi del giorno dalla BCE. Unica chiamata di rete esterna dell'app; non invia dati. */
object RatesClient {
    /** null se offline o risposta non valida. */
    suspend fun fetch(now: String): RateCache? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(EcbRates.URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/xml")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                EcbRates.parse(body, fetchedAt = now)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
