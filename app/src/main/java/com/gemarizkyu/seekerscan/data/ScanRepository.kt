package com.gemarizkyu.seekerscan.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Runs a full token safety scan: CoinGecko (through the server proxy) for
 * price, pools, OHLCV, holders and trades, plus Solana RPC for mint/freeze
 * authority and an onchain holder fallback. Every failed source degrades to
 * "unknown" and a neutral score — never to invented data.
 */
class ScanRepository(
    private val coinGecko: CoinGeckoClient = CoinGeckoClient(),
    private val solanaRpc: SolanaRpcClient = SolanaRpcClient(),
) {
    suspend fun scan(mint: String): TokenScan = coroutineScope {
        val tokenJson = async { coinGecko.tokenWithPools(mint) }
        val ohlcvJson = async { coinGecko.tokenOhlcvDay(mint, 30) }
        val holdersJson = async { coinGecko.topHolders(mint) }
        val authorities = async { solanaRpc.getAuthorities(mint) }

        val parsed = coinGecko.parseTokenResponse(mint, tokenJson.await())
        val change7d = coinGecko.parseOhlcvChange7d(ohlcvJson.await())

        // Top holders: CoinGecko first, onchain largest accounts as fallback.
        var top10 = coinGecko.parseTop10Share(holdersJson.await())
        if (top10 == null) {
            top10 = solanaRpc.getTop10Share(mint)
        }

        // Recent sell share from the top pool's trades (best-effort).
        val poolAddress = parsed?.topPool?.poolAddress
        val sellPct = if (poolAddress != null) {
            coinGecko.parseSellShare(coinGecko.poolTrades(poolAddress))
        } else {
            null
        }

        val auth = authorities.await()
        val facts = TokenFacts(
            mint = mint,
            name = parsed?.name,
            symbol = parsed?.symbol,
            priceUsd = parsed?.priceUsd ?: parsed?.topPool?.priceUsd,
            priceChange24hPct = parsed?.priceChange24hPct,
            volume24hUsd = parsed?.volume24hUsd ?: parsed?.topPool?.volume24hUsd,
            marketCapUsd = parsed?.marketCapUsd,
            topPool = parsed?.topPool,
            top10HolderPct = top10,
            mintAuthorityRenounced = auth.mintAuthorityRenounced,
            freezeAuthorityRenounced = auth.freezeAuthorityRenounced,
            priceChange7dPct = change7d,
            recentSellPct = sellPct,
        )
        ScanEngine.score(facts)
    }

    /** Resolve a ticker/symbol to a Solana mint via CoinGecko search (best-effort). */
    suspend fun resolveTicker(query: String): String? {
        val json = coinGecko.search(query) ?: return null
        val coins = json.optJSONArray("coins") ?: return null
        for (i in 0 until coins.length()) {
            val coin = coins.optJSONObject(i) ?: continue
            val platforms = coin.optJSONObject("platforms") ?: continue
            val mint = platforms.optString("solana", "")
            if (mint.isNotBlank() && ScanEngine.parseMint(mint) != null) return mint
        }
        return null
    }
}
