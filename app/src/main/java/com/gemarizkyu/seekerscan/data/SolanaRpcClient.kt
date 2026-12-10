package com.gemarizkyu.seekerscan.data

import com.gemarizkyu.seekerscan.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Minimal Solana JSON-RPC client (mainnet, read-only, no signing).
 * Used to verify mint/freeze authority directly onchain and to fall back to
 * onchain holder data when CoinGecko top-holder data is unavailable.
 *
 * Mint account layout (82 bytes): mintAuthority option (u32 0/1 + 32-byte
 * pubkey), supply u64 LE, decimals u8, isInitialized u8, freezeAuthority
 * option (u32 0/1 + 32-byte pubkey).
 */
class SolanaRpcClient(
    private val rpcUrl: String = BuildConfig.SOLANA_RPC_URL,
    private val http: OkHttpClient = CoinGeckoClient.defaultHttp(),
) {
    data class Authorities(
        val mintAuthorityRenounced: Boolean?,
        val freezeAuthorityRenounced: Boolean?,
    )

    private suspend fun rpc(method: String, params: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}"""
            val req = Request.Builder()
                .url(rpcUrl)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = resp.body?.string() ?: return@withContext null
                val json = JSONObject(text)
                if (json.has("error")) return@withContext null
                json.optJSONObject("result")
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Read mint + freeze authority from the mint account. Null fields when unreadable. */
    suspend fun getAuthorities(mint: String): Authorities {
        val result = rpc(
            "getAccountInfo",
            """["$mint",{"encoding":"base64"}]""",
        ) ?: return Authorities(null, null)
        val dataArr = result.optJSONObject("value")?.optJSONArray("data") ?: return Authorities(null, null)
        val b64 = dataArr.optString(0, "")
        if (b64.isBlank()) return Authorities(null, null)
        val bytes = try {
            Base64.getDecoder().decode(b64)
        } catch (_: Exception) {
            return Authorities(null, null)
        }
        if (bytes.size < 82) return Authorities(null, null)
        // u32 little-endian option flag at offset 0 (mint authority), 46 (freeze authority).
        fun optionPresent(offset: Int): Boolean {
            val v = (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
            return v != 0
        }
        return Authorities(
            mintAuthorityRenounced = !optionPresent(0),
            freezeAuthorityRenounced = !optionPresent(46),
        )
    }

    /** Top-10 share of supply from onchain largest accounts. Null when unavailable. */
    suspend fun getTop10Share(mint: String): Double? {
        val largest = rpc("getTokenLargestAccounts", """["$mint"]""")
            ?.optJSONArray("value") ?: return null
        var top10 = 0.0
        for (i in 0 until minOf(10, largest.length())) {
            val item = largest.optJSONObject(i) ?: continue
            val amount = item.optDoubleOrNull("uiAmount") ?: continue
            top10 += amount
        }
        val supply = rpc("getTokenSupply", """["$mint"]""")
            ?.optJSONObject("value")?.optDoubleOrNull("uiAmount") ?: return null
        if (supply <= 0) return null
        return top10 / supply * 100.0
    }
}
