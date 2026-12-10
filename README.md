# Seeker Scan — Scan Before You Buy

A native Android app for Seeker that only makes sense on a phone: point the
camera at a token QR code (or paste a mint address) and get a plain-language
safety check before you buy — liquidity, pool age, mint & freeze authority,
holder concentration and recent sell pressure — then buy through your wallet.

Built for the **Long Tail: Seeker Mobile Apps with CoinGecko Data** track
(CoinGecko × Superteam). One project, one track.

> **Screenshots:** captured on a real Android device — see
> `screenshots/` (to be added after on-device testing; this repo is built and
> verified on a headless VM where no emulator is available).

## Links

- **APK (installable):** [GitHub Releases](https://github.com/gemarizkyu/solana-seeker-scan/releases)
  — download the debug APK from the latest release and install it on any
  Android device.
- **Demo video:** _(link added after recording)_
- **Proxy (CoinGecko):** https://solana-seeker-scan.vercel.app/api/coingecko

## What it does

1. **Scan or paste** — scan a token QR code with the camera, paste a mint
   address / solscan link, or type a ticker (e.g. `BONK`).
2. **Safety check** — the app fetches live data and scores the token 0–100
   with a plain-language verdict:
   - **70+ — Looks healthy** (still DYOR)
   - **45–69 — Proceed with caution**
   - **<45 — High risk**
3. **Five checks, every point explained:**
   - Liquidity (25) — top-pool liquidity in USD.
   - Pool age (15) — days since the top pool was created.
   - Mint & freeze authority (25) — read onchain; renounced is good.
   - Holder concentration (20) — top-10 share of supply.
   - Sell pressure (15) — 7-day price trend + recent sell share of trades.
   - When a figure is unavailable the check scores neutral and says so —
     nothing is invented.
4. **Buy through your wallet** — connect via Mobile Wallet Adapter /
   Seeker Connect and sign a buy intent. The demo signs an intent message
   only; **no funds move in the demo**.

## Setup

Requirements: JDK 17, Android SDK (API 37, build-tools 37.0.0).

```bash
git clone https://github.com/gemarizkyu/solana-seeker-scan.git
cd solana-seeker-scan
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Run the unit tests (scoring engine — no device needed):

```bash
./gradlew testDebugUnitTest
```

### Environment

Copy `.env.example` to `.env` for local tooling if needed. The app itself
needs **no API key**: it calls CoinGecko only through the server-side proxy
below, so no key ever ships in the APK.

```
PROXY_BASE_URL=https://solana-seeker-scan.vercel.app/api/coingecko
SOLANA_RPC_URL=https://api.mainnet-beta.solana.com
```

> The proxy URL is baked in as a `BuildConfig` field. To point the app at
> your own proxy, change `PROXY_BASE_URL` in `app/build.gradle.kts`.

### Testing the wallet flow

Install the APK on any Android device or emulator and install the
[Fake Wallet](https://github.com/solana-mobile/fakewallet) to test connect +
sign without a real wallet. The app connects on **devnet** for the wallet
flow; token data is mainnet CoinGecko data.

## How CoinGecko API is used

CoinGecko is the core data source, fetched **only through our own
server-side proxy** (`api/coingecko.js` on Vercel, allowlisted paths,
`x-cg-pro-api-key` from a server env var). The Analyst API key never ships
in the APK and is never committed to the repo.

Endpoints used:

- `GET /onchain/networks/solana/tokens/{mint}` — token price, market cap,
  volume and top pools.
- `GET /onchain/networks/solana/tokens/{mint}/pools` — top pools
  (liquidity, volume, pool age).
- `GET /onchain/networks/solana/tokens/{mint}/ohlcv/day` — daily OHLCV for
  the 7-day trend.
- `GET /onchain/networks/solana/tokens/{mint}/top_holders` — holder
  concentration (falls back to onchain largest accounts).
- `GET /onchain/networks/solana/pools/{pool}/trades` — recent trades for
  sell pressure.
- `GET /search` — resolve a ticker to a Solana mint.

Market data by CoinGecko — attributed wherever it is shown in the app.

## How Solana Mobile is used

- **Scaffold:** built from the official template
  (`npx solana-mobile@latest create -t kotlin-compose-minimal`) — native
  Kotlin + Jetpack Compose.
- **Wallet:** Mobile Wallet Adapter / Seeker Connect (`seeker-connect`
  0.2.0) for connect, sign and disconnect. Judges can install the APK and
  run the connect + sign flow themselves (Fake Wallet works on any Android
  device or emulator).
- **Onchain reads:** mint and freeze authority are read directly from the
  mint account via Solana JSON-RPC (`getAccountInfo`), and holder
  concentration falls back to `getTokenLargestAccounts` + `getTokenSupply`
  when CoinGecko top-holder data is unavailable.
- **Phone-only feature:** the camera QR scanner (CameraX + ML Kit barcode
  scanning) is the core input — scanning a token QR code only makes sense
  on a phone.

## Project structure

- `app/src/main/java/com/gemarizkyu/seekerscan/` — Compose UI, view models.
- `app/src/main/java/com/gemarizkyu/seekerscan/data/` — `ScanEngine`
  (pure scoring), `CoinGeckoClient`, `SolanaRpcClient`, `ScanRepository`.
- `app/src/test/` — unit tests for the scoring engine.
- `api/coingecko.js` — Vercel serverless proxy (allowlisted CoinGecko paths).
- `docs/` — demo script and submission text.

## Known limitations

- The buy button signs a buy-intent message (proving the wallet flow) and
  does not execute an onchain swap — swap execution is intentionally out of
  scope for the demo; no funds move.
- Holder data falls back to onchain largest accounts when CoinGecko
  top-holder data is unavailable; public RPCs rate-limit
  `getTokenLargestAccounts` occasionally, in which case the check scores
  neutral and says so.
- Screenshots in this README are captured on a real device (see note at the
  top) — the build VM has no emulator.
