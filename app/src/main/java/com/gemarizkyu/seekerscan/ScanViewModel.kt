package com.gemarizkyu.seekerscan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gemarizkyu.seekerscan.data.ScanEngine
import com.gemarizkyu.seekerscan.data.ScanRepository
import com.gemarizkyu.seekerscan.data.TokenScan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data object Loading : ScanUiState
    data class Result(val scan: TokenScan) : ScanUiState
    data class Error(val message: String) : ScanUiState
}

data class ScanScreenState(
    val input: String = "",
    val scanState: ScanUiState = ScanUiState.Idle,
    val lastMint: String? = null,
)

class ScanViewModel(
    private val repository: ScanRepository = ScanRepository(),
) : ViewModel() {

    private val _state = MutableStateFlow(ScanScreenState())
    val state: StateFlow<ScanScreenState> = _state.asStateFlow()

    fun onInputChange(text: String) {
        _state.update { it.copy(input = text) }
    }

    fun scan(rawInput: String) {
        val text = rawInput.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(scanState = ScanUiState.Loading) }
            // A bare mint address, a QR payload, or a solscan/dex link.
            var mint = ScanEngine.parseMint(text)
            if (mint == null) {
                // Maybe a ticker like BONK — resolve via CoinGecko search.
                mint = repository.resolveTicker(text)
            }
            if (mint == null) {
                _state.update {
                    it.copy(
                        scanState = ScanUiState.Error(
                            "Could not find a Solana token address in that text. " +
                                "Paste a mint address, scan a token QR code, or type a ticker like BONK.",
                        ),
                    )
                }
                return@launch
            }
            try {
                val scan = repository.scan(mint)
                _state.update {
                    it.copy(scanState = ScanUiState.Result(scan), lastMint = mint)
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        scanState = ScanUiState.Error(
                            "Scan failed: ${e.message ?: "network error"}. Check your connection and try again.",
                        ),
                    )
                }
            }
        }
    }

    fun scanExample(mint: String) {
        _state.update { it.copy(input = mint) }
        scan(mint)
    }

    fun reset() {
        _state.update { it.copy(scanState = ScanUiState.Idle, input = "") }
    }
}
