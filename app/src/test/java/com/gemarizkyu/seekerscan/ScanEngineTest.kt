package com.gemarizkyu.seekerscan

import com.gemarizkyu.seekerscan.data.PoolInfo
import com.gemarizkyu.seekerscan.data.ScanEngine
import com.gemarizkyu.seekerscan.data.TokenFacts
import com.gemarizkyu.seekerscan.data.TokenScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ScanEngineTest {

    private fun healthyFacts(): TokenFacts = TokenFacts(
        mint = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
        name = "Bonk",
        symbol = "BONK",
        priceUsd = 0.00001,
        priceChange24hPct = 2.5,
        volume24hUsd = 50_000_000.0,
        marketCapUsd = 800_000_000.0,
        topPool = PoolInfo(
            dex = "Orca",
            pair = "BONK/SOL",
            liquidityUsd = 5_000_000.0,
            volume24hUsd = 10_000_000.0,
            priceUsd = 0.00001,
            poolCreatedAt = "2023-06-01T00:00:00.000Z",
            poolAddress = "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx",
        ),
        top10HolderPct = 15.0,
        mintAuthorityRenounced = true,
        freezeAuthorityRenounced = true,
        priceChange7dPct = 5.0,
        recentSellPct = 45.0,
    )

    @Test
    fun healthyTokenScoresHigh() {
        val scan = ScanEngine.score(healthyFacts(), Instant.parse("2026-12-11T00:00:00Z"))
        assertEquals(TokenScan.Verdict.HEALTHY, scan.verdict)
        assertTrue(scan.score >= 70)
        assertEquals(5, scan.checks.size)
        assertTrue(scan.notes.isEmpty())
    }

    @Test
    fun riskyTokenScoresLow() {
        val facts = healthyFacts().copy(
            topPool = healthyFacts().topPool?.copy(
                liquidityUsd = 500.0,
                poolCreatedAt = "2026-12-10T00:00:00.000Z",
            ),
            top10HolderPct = 80.0,
            mintAuthorityRenounced = false,
            freezeAuthorityRenounced = false,
            priceChange7dPct = -60.0,
            recentSellPct = 90.0,
        )
        val scan = ScanEngine.score(facts, Instant.parse("2026-12-11T00:00:00Z"))
        assertEquals(TokenScan.Verdict.HIGH_RISK, scan.verdict)
        assertTrue(scan.score < 45)
    }

    @Test
    fun missingDataScoresNeutralAndNotesIt() {
        val facts = healthyFacts().copy(
            topPool = null,
            top10HolderPct = null,
            mintAuthorityRenounced = null,
            freezeAuthorityRenounced = null,
            priceChange7dPct = null,
            recentSellPct = null,
        )
        val scan = ScanEngine.score(facts)
        assertTrue(scan.notes.isNotEmpty())
        // Neutral points: 12 + 7 + 7 + 5 + 10 + 8 = 49 -> CAUTION, never HIGH_RISK on missing data.
        assertEquals(TokenScan.Verdict.CAUTION, scan.verdict)
    }

    @Test
    fun parseMintBareAddress() {
        assertEquals(
            "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
            ScanEngine.parseMint("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"),
        )
    }

    @Test
    fun parseMintFromUrl() {
        assertEquals(
            "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
            ScanEngine.parseMint("https://solscan.io/token/DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"),
        )
    }

    @Test
    fun parseMintRejectsGarbage() {
        assertNull(ScanEngine.parseMint("hello world"))
        assertNull(ScanEngine.parseMint(""))
        assertNull(ScanEngine.parseMint("0x1234"))
    }

    @Test
    fun poolAgeDaysParsesIso() {
        val days = ScanEngine.poolAgeDays(
            "2026-12-01T00:00:00.000Z",
            Instant.parse("2026-12-11T00:00:00Z"),
        )
        assertEquals(10L, days)
        assertNull(ScanEngine.poolAgeDays("not-a-date"))
        assertNull(ScanEngine.poolAgeDays(null))
    }

    @Test
    fun formatUsdScales() {
        assertEquals("\$5.00M", ScanEngine.formatUsd(5_000_000.0))
        assertEquals("\$250.0K", ScanEngine.formatUsd(250_000.0))
        assertEquals("\$0.5000", ScanEngine.formatUsd(0.5))
    }
}
