package com.gemarizkyu.seekerscan.data

import com.gemarizkyu.seekerscan.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * CoinGecko data through our own server-side proxy — the Analyst API key
 * lives ONLY as a server env var, so no key ever ships in the APK.
 * Calls look like: GET {PROXY_BASE_URL}?path=/onchain/networks/solana/tokens/{mint}
 * Every fetch is best-effort: a failed endpoint returns null and the scan
 * scores that check neutral instead of inventing data.
 */
class CoinGeckoClient(
    private val proxyBaseUrl: String = BuildConfig.PROXY_BASE_URL,
    private val http: OkHttpClient = defaultHttp(),
) {
    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun getJson(path: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = "$proxyBaseUrl?path=${java.net.URLEncoder.encode(path, "UTF-8")}"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                JSONObject(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun getJsonArray(path: String): JSONArray? = withContext(Dispatchers.IO) {
        try {
            val url = "$proxyBaseUrl?path=${java.net.URLEncoder.encode(path, "UTF-8")}"
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                JSONArray(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** GET /onchain/networks/solana/tokens/{mint} — token + top pools in one call. */
    suspend fun tokenWithPools(mint: String): JSONObject? =
        getJson("/onchain/networks/solana/tokens/$mint")

    /** GET /onchain/networks/solana/tokens/{mint}/pools — top pools for the token. */
    suspend fun tokenPools(mint: String): JSONObject? =
        getJson("/onchain/networks/solana/tokens/$mint/pools")

    /** GET /onchain/networks/solana/tokens/{mint}/ohlcv/day — daily OHLCV (token-level). */
    suspend fun tokenOhlcvDay(mint: String, days: Int = 30): JSONObject? =
        getJson("/onchain/networks/solana/tokens/$mint/ohlcv/day?aggregate=1&limit=$days")

    /** GET /onchain/networks/solana/tokens/{mint}/top_holders — may be unavailable. */
    suspend fun topHolders(mint: String): JSONObject? =
        getJson("/onchain/networks/solana/tokens/$mint/top_holders")

    /** GET /onchain/networks/solana/pools/{pool}/trades — recent trades, may be unavailable. */
    suspend fun poolTrades(poolAddress: String): JSONObject? =
        getJson("/onchain/networks/solana/pools/$poolAddress/trades")

    /** GET /search — resolve a ticker/symbol to a Solana mint. */
    suspend fun search(query: String): JSONObject? =
        getJson("/search?query=${java.net.URLEncoder.encode(query, "UTF-8")}")

    /** Parse the token+pools response into facts (best-effort, nulls where absent). */
    fun parseTokenResponse(mint: String, json: JSONObject?): ParsedToken? {
        if (json == null) return null
        val data = json.optJSONObject("data") ?: return null
        val attrs = data.optJSONObject("attributes") ?: JSONObject()
        val relationships = data.optJSONObject("relationships") ?: JSONObject()
        val topPool = relationships.optJSONObject("top_pools")?.optJSONArray("data")
            ?.optJSONObject(0)?.optJSONObject("attributes")
        val pool = topPool?.let {
            PoolInfo(
                dex = it.optString("dex", "—").ifBlank { "—" },
                pair = it.optString("name", "—").ifBlank { "—" },
                liquidityUsd = it.optDoubleOrNull("reserve_in_usd"),
                volume24hUsd = it.optJSONObject("volume_usd")?.optDoubleOrNull("h24"),
                priceUsd = it.optDoubleOrNull("base_token_price_usd"),
                poolCreatedAt = it.optString("pool_created_at").takeIf { s -> s.isNotBlank() },
                poolAddress = it.optString("address").takeIf { s -> s.isNotBlank() },
            )
        }
        return ParsedToken(
            name = attrs.optString("name").takeIf { it.isNotBlank() },
            symbol = attrs.optString("symbol").takeIf { it.isNotBlank() },
            priceUsd = attrs.optDoubleOrNull("price_usd"),
            priceChange24hPct = attrs.optJSONObject("price_change_percentage")
                ?.optDoubleOrNull("h24"),
            volume24hUsd = attrs.optJSONObject("volume_usd")?.optDoubleOrNull("h24"),
            marketCapUsd = attrs.optDoubleOrNull("market_cap_usd"),
            topPool = pool,
        )
    }

    /** Parse a token-level OHLCV response into the 7-day close change in percent. */
    fun parseOhlcvChange7d(json: JSONObject?): Double? {
        val rows = json?.optJSONObject("data")?.optJSONObject("attributes")
            ?.optJSONArray("ohlcv_list") ?: return null
        if (rows.length() < 8) return null
        // Each row: [timestamp, open, high, low, close, volume].
        val lastClose = rows.optJSONArray(rows.length() - 1)?.optDouble(4, Double.NaN) ?: return null
        if (lastClose.isNaN() || lastClose <= 0) return null
        // Use the close 7 days ago vs the latest close.
        val idx7dAgo = maxOf(0, rows.length() - 8)
        val close7dAgo = rows.optJSONArray(idx7dAgo)?.optDouble(4, Double.NaN) ?: return null
        if (close7dAgo.isNaN() || close7dAgo <= 0) return null
        return (lastClose - close7dAgo) / close7dAgo * 100.0
    }

    /** Parse top-holders response into the top-10 share of supply (percent). */
    fun parseTop10Share(json: JSONObject?): Double? {
        val holders = json?.optJSONArray("data") ?: return null
        var sum = 0.0
        var count = 0
        for (i in 0 until minOf(10, holders.length())) {
            val item = holders.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: item
            val pct = attrs.optDoubleOrNull("percentage") ?: attrs.optDoubleOrNull("share") ?: continue
            sum += pct
            count++
        }
        return if (count > 0) sum else null
    }

    /** Parse a pool trades response into the share of sell volume (percent). */
    fun parseSellShare(json: JSONObject?): Double? {
        val trades = json?.optJSONArray("data") ?: return null
        var buyVol = 0.0
        var sellVol = 0.0
        for (i in 0 until trades.length()) {
            val item = trades.optJSONObject(i) ?: continue
            val t = item.optJSONObject("attributes") ?: item
            val kind = t.optString("kind").lowercase()
            val vol = t.optDoubleOrNull("volume_in_usd")
                ?: t.optDoubleOrNull("volume_in_token")?.let { v ->
                    t.optDoubleOrNull("price_in_usd")?.times(v)
                } ?: continue
            if (kind == "sell") sellVol += vol else buyVol += vol
        }
        val total = buyVol + sellVol
        return if (total > 0) sellVol / total * 100.0 else null
    }

    data class ParsedToken(
        val name: String?,
        val symbol: String?,
        val priceUsd: Double?,
        val priceChange24hPct: Double?,
        val volume24hUsd: Double?,
        val marketCapUsd: Double?,
        val topPool: PoolInfo?,
    )
}

internal fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val v = optDouble(key, Double.NaN)
    return if (v.isNaN()) null else v
}
