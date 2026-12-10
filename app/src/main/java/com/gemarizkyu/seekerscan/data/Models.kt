package com.gemarizkyu.seekerscan.data

/** One plain-language check shown on the result screen. */
data class Check(
    val label: String,
    val status: Status,
    val detail: String,
    val points: Int,
    val maxPoints: Int,
) {
    enum class Status { GOOD, WARN, BAD, UNKNOWN }
}

data class PoolInfo(
    val dex: String,
    val pair: String,
    val liquidityUsd: Double?,
    val volume24hUsd: Double?,
    val priceUsd: Double?,
    val poolCreatedAt: String?,
    val poolAddress: String?,
)

data class TokenFacts(
    val mint: String,
    val name: String?,
    val symbol: String?,
    val priceUsd: Double?,
    val priceChange24hPct: Double?,
    val volume24hUsd: Double?,
    val marketCapUsd: Double?,
    val topPool: PoolInfo?,
    /** Share of supply held by the top 10 holders, 0..100. Null when unknown. */
    val top10HolderPct: Double?,
    val mintAuthorityRenounced: Boolean?,
    val freezeAuthorityRenounced: Boolean?,
    /** 7-day price change in percent from daily OHLCV closes. Null when unknown. */
    val priceChange7dPct: Double?,
    /** Share of recent trade volume that was sells, 0..100. Null when unknown. */
    val recentSellPct: Double?,
)

data class TokenScan(
    val facts: TokenFacts,
    val score: Int,
    val verdict: Verdict,
    val checks: List<Check>,
    /** Human notes about data that was unavailable (never invented). */
    val notes: List<String>,
) {
    enum class Verdict { HEALTHY, CAUTION, HIGH_RISK }

    val verdictText: String
        get() = when (verdict) {
            Verdict.HEALTHY -> "Looks healthy — still DYOR"
            Verdict.CAUTION -> "Proceed with caution"
            Verdict.HIGH_RISK -> "High risk"
        }
}
