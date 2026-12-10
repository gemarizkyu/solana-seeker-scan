package com.gemarizkyu.seekerscan.data

import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Pure, deterministic scoring for a token safety scan.
 *
 * Every point is explained by the figure it was computed from — nothing is
 * invented. When a figure is unavailable the check scores neutral and the
 * gap is reported in [TokenScan.notes] instead of guessing.
 *
 * Bands: >= 70 HEALTHY, 45–69 CAUTION, < 45 HIGH_RISK.
 */
object ScanEngine {

    /** Extract a Solana mint address (32–44 base58 chars) from raw text, a URL or a QR payload. */
    fun parseMint(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        // Bare mint address.
        if (trimmed.matches(Regex("[1-9A-HJ-NP-Za-km-z]{32,44}"))) return trimmed
        // Find a base58 token inside a URL or any other text (e.g. solscan / dex links).
        val found = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}").findAll(trimmed)
            .map { it.value }
            .firstOrNull { it.length >= 32 }
        return found
    }

    fun poolAgeDays(poolCreatedAt: String?, now: Instant = Instant.now()): Long? {
        if (poolCreatedAt.isNullOrBlank()) return null
        return try {
            ChronoUnit.DAYS.between(Instant.parse(poolCreatedAt), now)
        } catch (_: Exception) {
            null
        }
    }

    fun score(facts: TokenFacts, now: Instant = Instant.now()): TokenScan {
        val checks = mutableListOf<Check>()
        val notes = mutableListOf<String>()

        // 1) Liquidity — 25 pts.
        val liq = facts.topPool?.liquidityUsd
        val liqPts = when {
            liq == null -> {
                notes += "Pool liquidity unavailable — scored neutral."
                12
            }
            liq >= 1_000_000 -> 25
            liq >= 250_000 -> 20
            liq >= 50_000 -> 12
            liq >= 10_000 -> 6
            else -> 0
        }
        checks += Check(
            label = "Liquidity",
            status = when {
                liq == null -> Check.Status.UNKNOWN
                liq >= 250_000 -> Check.Status.GOOD
                liq >= 50_000 -> Check.Status.WARN
                else -> Check.Status.BAD
            },
            detail = liq?.let { "Top pool holds ${formatUsd(it)} in liquidity." }
                ?: "No pool liquidity data from CoinGecko.",
            points = liqPts,
            maxPoints = 25,
        )

        // 2) Pool age — 15 pts.
        val ageDays = poolAgeDays(facts.topPool?.poolCreatedAt, now)
        val agePts = when {
            ageDays == null -> {
                notes += "Pool creation date unavailable — scored neutral."
                7
            }
            ageDays >= 180 -> 15
            ageDays >= 90 -> 12
            ageDays >= 30 -> 8
            ageDays >= 7 -> 4
            else -> 0
        }
        checks += Check(
            label = "Pool age",
            status = when {
                ageDays == null -> Check.Status.UNKNOWN
                ageDays >= 90 -> Check.Status.GOOD
                ageDays >= 30 -> Check.Status.WARN
                else -> Check.Status.BAD
            },
            detail = ageDays?.let { "Top pool is $it days old." }
                ?: "No pool creation date from CoinGecko.",
            points = agePts,
            maxPoints = 15,
        )

        // 3) Mint & freeze authority — 25 pts (15 mint + 10 freeze).
        var authPts = 0
        val authLines = mutableListOf<String>()
        when (facts.mintAuthorityRenounced) {
            true -> {
                authPts += 15
                authLines += "Mint authority renounced — no new tokens can be minted."
            }
            false -> authLines += "Mint authority still active — new tokens can be minted."
            null -> {
                authPts += 7
                authLines += "Mint authority unknown — scored neutral."
                notes += "Mint authority could not be read onchain — scored neutral."
            }
        }
        when (facts.freezeAuthorityRenounced) {
            true -> {
                authPts += 10
                authLines += "Freeze authority renounced — holdings cannot be frozen."
            }
            false -> authLines += "Freeze authority still active — holdings can be frozen."
            null -> {
                authPts += 5
                authLines += "Freeze authority unknown — scored neutral."
                notes += "Freeze authority could not be read onchain — scored neutral."
            }
        }
        val authStatus = when {
            facts.mintAuthorityRenounced == true && facts.freezeAuthorityRenounced == true -> Check.Status.GOOD
            facts.mintAuthorityRenounced == false || facts.freezeAuthorityRenounced == false -> Check.Status.BAD
            else -> Check.Status.UNKNOWN
        }
        checks += Check(
            label = "Mint & freeze authority",
            status = authStatus,
            detail = authLines.joinToString(" "),
            points = authPts,
            maxPoints = 25,
        )

        // 4) Holder concentration — 20 pts.
        val top10 = facts.top10HolderPct
        val holderPts = when {
            top10 == null -> {
                notes += "Top-holder data unavailable — scored neutral."
                10
            }
            top10 <= 20 -> 20
            top10 <= 35 -> 14
            top10 <= 50 -> 8
            else -> 0
        }
        checks += Check(
            label = "Holder concentration",
            status = when {
                top10 == null -> Check.Status.UNKNOWN
                top10 <= 20 -> Check.Status.GOOD
                top10 <= 35 -> Check.Status.WARN
                else -> Check.Status.BAD
            },
            detail = top10?.let { "Top 10 holders own ${"%.1f".format(it)}% of supply." }
                ?: "Top-holder data unavailable.",
            points = holderPts,
            maxPoints = 20,
        )

        // 5) Sell pressure — 15 pts (7d trend + recent sell share).
        val change7d = facts.priceChange7dPct
        val sellPct = facts.recentSellPct
        val sellPts = when {
            change7d == null && sellPct == null -> {
                notes += "Recent price/trade trend unavailable — scored neutral."
                8
            }
            else -> {
                var pts = 8
                if (change7d != null) {
                    pts = when {
                        change7d >= 0 -> 12
                        change7d >= -20 -> 8
                        else -> 3
                    }
                }
                if (sellPct != null) {
                    pts = when {
                        sellPct <= 55 -> minOf(pts + 3, 15)
                        sellPct <= 70 -> pts
                        else -> maxOf(pts - 5, 0)
                    }
                }
                pts
            }
        }
        val trendDetail = buildString {
            if (change7d != null) append("7-day price ${if (change7d >= 0) "+" else ""}${"%.1f".format(change7d)}%. ")
            if (sellPct != null) append("Recent trades: ${"%.0f".format(sellPct)}% sells.")
            if (isEmpty()) append("No recent price/trade trend data.")
        }.trim()
        checks += Check(
            label = "Sell pressure",
            status = when {
                change7d == null && sellPct == null -> Check.Status.UNKNOWN
                (change7d ?: 0.0) < -20 || (sellPct ?: 0.0) > 70 -> Check.Status.BAD
                (change7d ?: 0.0) < 0 || (sellPct ?: 0.0) > 55 -> Check.Status.WARN
                else -> Check.Status.GOOD
            },
            detail = trendDetail,
            points = sellPts,
            maxPoints = 15,
        )

        val score = checks.sumOf { it.points }.coerceIn(0, 100)
        val verdict = when {
            score >= 70 -> TokenScan.Verdict.HEALTHY
            score >= 45 -> TokenScan.Verdict.CAUTION
            else -> TokenScan.Verdict.HIGH_RISK
        }
        return TokenScan(facts = facts, score = score, verdict = verdict, checks = checks, notes = notes)
    }

    fun formatUsd(value: Double): String = when {
        value >= 1_000_000_000 -> "$${"%.2f".format(value / 1_000_000_000)}B"
        value >= 1_000_000 -> "$${"%.2f".format(value / 1_000_000)}M"
        value >= 1_000 -> "$${"%.1f".format(value / 1_000)}K"
        value >= 1 -> "$${"%.2f".format(value)}"
        else -> "$${"%.4f".format(value)}"
    }

    fun formatPrice(value: Double?): String = value?.let {
        when {
            it >= 1 -> "$${"%.2f".format(it)}"
            it >= 0.01 -> "$${"%.4f".format(it)}"
            else -> "$${"%.6f".format(it)}"
        }
    } ?: "—"
}
