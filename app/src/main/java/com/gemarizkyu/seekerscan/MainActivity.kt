package com.gemarizkyu.seekerscan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gemarizkyu.seekerscan.data.Check
import com.gemarizkyu.seekerscan.data.ScanEngine
import com.gemarizkyu.seekerscan.data.TokenScan
import com.gemarizkyu.seekerscan.ui.CameraScreen
import com.gemarizkyu.seekerscan.ui.theme.SeekerScanTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

/** Well-known Solana mints for one-tap demo scans. */
private val EXAMPLE_TOKENS = listOf(
    "BONK" to "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
    "SOL" to "So11111111111111111111111111111111111111112",
    "USDC" to "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
)

private enum class Screen { HOME, CAMERA, RESULT }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            SeekerScanTheme {
                val walletViewModel: MainViewModel = viewModel()
                val scanViewModel: ScanViewModel = viewModel()
                val walletState by walletViewModel.uiState.collectAsStateWithLifecycle()
                val scanState by scanViewModel.state.collectAsStateWithLifecycle()
                val context = LocalContext.current

                var screen by remember { mutableStateOf(Screen.HOME) }
                var cameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    cameraPermission = granted
                    if (granted) screen = Screen.CAMERA
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    when (screen) {
                        Screen.HOME -> HomeScreen(
                            scanState = scanState,
                            walletAddress = walletState.address,
                            onInputChange = scanViewModel::onInputChange,
                            onScan = {
                                scanViewModel.scan(scanState.input)
                                screen = Screen.RESULT
                            },
                            onScanQr = {
                                if (cameraPermission) {
                                    screen = Screen.CAMERA
                                } else {
                                    permissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onExample = { mint ->
                                scanViewModel.scanExample(mint)
                                screen = Screen.RESULT
                            },
                            onConnect = { walletViewModel.connect(this) },
                            modifier = Modifier.padding(innerPadding),
                        )

                        Screen.CAMERA -> CameraScreen(
                            onQrFound = { raw ->
                                scanViewModel.onInputChange(raw)
                                scanViewModel.scan(raw)
                                screen = Screen.RESULT
                            },
                            onClose = { screen = Screen.HOME },
                            modifier = Modifier.padding(innerPadding),
                        )

                        Screen.RESULT -> ResultScreen(
                            scanState = scanState,
                            walletAddress = walletState.address,
                            walletMessage = walletState.message,
                            walletLoading = walletState.isLoading,
                            onConnect = { walletViewModel.connect(this) },
                            onDisconnect = { walletViewModel.disconnect() },
                            onBuy = { scan ->
                                val symbol = scan.facts.symbol ?: "token"
                                walletViewModel.signMessage(
                                    this,
                                    "Seeker Scan buy intent: $symbol " +
                                        "(${scan.facts.mint}) — demo only, no funds moved.",
                                )
                            },
                            onScanAnother = {
                                scanViewModel.reset()
                                screen = Screen.HOME
                            },
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
                SeekerConnectDialogs(walletViewModel.dialogs)
            }
        }
    }
}

@Composable
private fun HomeScreen(
    scanState: ScanScreenState,
    walletAddress: String?,
    onInputChange: (String) -> Unit,
    onScan: () -> Unit,
    onScanQr: () -> Unit,
    onExample: (String) -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Seeker Scan",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Scan before you buy. Point the camera at a token QR code or paste a mint address, and get a plain-language safety check — liquidity, pool age, mint & freeze authority, holders and sell pressure.",
            style = MaterialTheme.typography.bodyMedium,
        )

        if (walletAddress == null) {
            OutlinedButton(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
                Text("Connect wallet")
            }
        } else {
            Text(
                text = "Wallet: ${walletAddress.take(4)}…${walletAddress.takeLast(4)}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        OutlinedTextField(
            value = scanState.input,
            onValueChange = onInputChange,
            label = { Text("Mint address, link, or ticker") },
            placeholder = { Text("e.g. DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onScan,
                enabled = scanState.input.isNotBlank() &&
                    scanState.scanState !is ScanUiState.Loading,
                modifier = Modifier.weight(1f),
            ) {
                Text("Scan token")
            }
            OutlinedButton(
                onClick = {
                    clipboard.getText()?.text?.let { onInputChange(it) }
                },
            ) {
                Text("Paste")
            }
            OutlinedButton(onClick = onScanQr) {
                Text("Scan QR")
            }
        }

        Text(
            text = "Try an example:",
            style = MaterialTheme.typography.labelLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, mint) in EXAMPLE_TOKENS) {
                AssistChip(
                    onClick = { onExample(mint) },
                    label = { Text(label) },
                )
            }
        }

        Text(
            text = "How it works: token data, pools, OHLCV, holders and trades come from CoinGecko through our own server proxy — the API key never ships in the app. Mint and freeze authority are read onchain from Solana. Market data by CoinGecko.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResultScreen(
    scanState: ScanScreenState,
    walletAddress: String?,
    walletMessage: String?,
    walletLoading: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onBuy: (TokenScan) -> Unit,
    onScanAnother: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (val s = scanState.scanState) {
            ScanUiState.Idle -> {
                Text("Nothing scanned yet.")
                OutlinedButton(onClick = onScanAnother) { Text("Back") }
            }

            ScanUiState.Loading -> {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                Text(
                    text = "Checking token info, pools, holders and trades…",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            is ScanUiState.Error -> {
                Text(
                    text = s.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onScanAnother) { Text("Try again") }
            }

            is ScanUiState.Result -> {
                val scan = s.scan
                val facts = scan.facts
                VerdictCard(scan)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${facts.symbol ?: "Unknown token"}${facts.name?.let { " — $it" } ?: ""}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text("Price: ${ScanEngine.formatPrice(facts.priceUsd)}")
                        facts.priceChange24hPct?.let {
                            Text("24h: ${if (it >= 0) "+" else ""}${"%.2f".format(it)}%")
                        }
                        facts.volume24hUsd?.let { Text("Volume 24h: ${ScanEngine.formatUsd(it)}") }
                        facts.marketCapUsd?.let { Text("Market cap: ${ScanEngine.formatUsd(it)}") }
                        facts.topPool?.let { pool ->
                            Text("Top pool: ${pool.dex} ${pool.pair}")
                            pool.liquidityUsd?.let { Text("Pool liquidity: ${ScanEngine.formatUsd(it)}") }
                        }
                        Text(
                            text = facts.mint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "Safety checks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                for (check in scan.checks) {
                    CheckCard(check)
                }

                if (scan.notes.isNotEmpty()) {
                    Text(
                        text = scan.notes.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Wallet flow: connect + sign a buy intent (demo — no funds move).
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Buy through your wallet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (walletAddress == null) {
                            Text("Connect your wallet to enable buying after the safety check.")
                            SeekerConnectButton(onClick = onConnect, enabled = !walletLoading)
                        } else {
                            Text("Wallet: ${walletAddress.take(4)}…${walletAddress.takeLast(4)}")
                            Button(
                                onClick = { onBuy(scan) },
                                enabled = !walletLoading,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Sign buy intent")
                            }
                            OutlinedButton(onClick = onDisconnect, enabled = !walletLoading) {
                                Text("Disconnect")
                            }
                            Text(
                                text = "Demo flow: signing a buy intent proves the wallet flow works. " +
                                    "No funds move in this demo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        walletMessage?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                Text(
                    text = "Market data by CoinGecko.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onScanAnother, modifier = Modifier.fillMaxWidth()) {
                    Text("Scan another token")
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun VerdictCard(scan: TokenScan) {
    val containerColor = when (scan.verdict) {
        TokenScan.Verdict.HEALTHY -> MaterialTheme.colorScheme.primaryContainer
        TokenScan.Verdict.CAUTION -> MaterialTheme.colorScheme.tertiaryContainer
        TokenScan.Verdict.HIGH_RISK -> MaterialTheme.colorScheme.errorContainer
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${scan.score} / 100",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = scan.verdictText,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CheckCard(check: Check) {
    val mark = when (check.status) {
        Check.Status.GOOD -> "✓"
        Check.Status.WARN -> "!"
        Check.Status.BAD -> "✕"
        Check.Status.UNKNOWN -> "?"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(mark, fontWeight = FontWeight.Bold)
                Text(
                    text = check.label,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text("${check.points}/${check.maxPoints}")
            }
            Text(
                text = check.detail,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
