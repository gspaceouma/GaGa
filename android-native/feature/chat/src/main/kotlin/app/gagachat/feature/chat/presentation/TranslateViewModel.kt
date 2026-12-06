package app.gagachat.feature.chat.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gagachat.core.model.TranslateResult
import app.gagachat.core.network.rest.TranslateApi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * GaGa Language Bridge (Signature Features 2.4).
 *
 * Backs the per-message "Translate" action. The original message is never
 * modified; the translated text is shown alongside it. Every request goes
 * through the authenticated `translate-message` Edge Function, so the provider
 * credentials stay server-side.
 */
data class TranslateUiState(
    val target: String = "en",
    val source: String = "auto",
    val loading: Boolean = false,
    val result: TranslateResult? = null,
    val error: String? = null,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
)

@HiltViewModel
class TranslateViewModel @Inject constructor(
    private val translateApi: TranslateApi,
) : ViewModel() {

    private val _state = MutableStateFlow(TranslateUiState())
    val state: StateFlow<TranslateUiState> = _state.asStateFlow()
    private var activeJob: Job? = null
    private var requestSequence: Long = 0L

    fun setTarget(code: String) {
        if (code == _state.value.target) return
        activeJob?.cancel()
        requestSequence += 1
        _state.value = _state.value.copy(target = code, loading = false, result = null, error = null)
    }

    fun translate(text: String) {
        val snapshot = _state.value
        val body = text.trim()
        if (body.isEmpty()) {
            _state.value = snapshot.copy(error = "Nothing to translate")
            return
        }
        if (body.length > 80_000) {
            _state.value = snapshot.copy(error = "This document is too large to translate in one operation.")
            return
        }
        if (snapshot.loading) return
        activeJob?.cancel()
        val requestId = ++requestSequence
        val chunks = splitForTranslation(body, 4_500)
        _state.value = snapshot.copy(
            loading = true, error = null, result = null,
            progressCurrent = 0, progressTotal = chunks.size,
        )
        activeJob = viewModelScope.launch {
            try {
                val translated = StringBuilder()
                var detectedSource: String? = null
                var providerName: String? = null
                chunks.forEachIndexed { index, chunk ->
                    val part = withTimeout(25_000L) {
                        translateApi.translate(chunk, snapshot.target, snapshot.source)
                    }
                    if (requestId != requestSequence) return@launch
                    if (part.translated.isBlank()) {
                        throw IllegalStateException("Translation provider returned an empty result")
                    }
                    detectedSource = detectedSource ?: part.sourceLang
                    providerName = providerName ?: part.provider
                    translated.append(part.translated)
                    _state.value = _state.value.copy(
                        loading = true,
                        progressCurrent = index + 1,
                        progressTotal = chunks.size,
                    )
                }
                if (requestId == requestSequence) {
                    _state.value = _state.value.copy(
                        loading = false,
                        result = TranslateResult(
                            translated = translated.toString(),
                            sourceLang = detectedSource,
                            targetLang = snapshot.target,
                            provider = providerName ?: "gaga-translate",
                        ),
                        error = null,
                        progressCurrent = chunks.size,
                        progressTotal = chunks.size,
                    )
                }
            } catch (_: TimeoutCancellationException) {
                if (requestId == requestSequence) {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = "Translation timed out. Please try again.",
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                if (requestId == requestSequence) {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = friendly(throwable),
                    )
                }
            }
        }
    }

    private fun splitForTranslation(text: String, maxLength: Int): List<String> {
        if (text.length <= maxLength) return listOf(text)
        val chunks = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxLength) {
            val newline = remaining.lastIndexOf('\n', maxLength)
            val space = remaining.lastIndexOf(' ', maxLength)
            val boundary = when {
                newline > maxLength / 2 -> newline + 1
                space > maxLength / 2 -> space + 1
                else -> maxLength
            }
            chunks += remaining.substring(0, boundary)
            remaining = remaining.substring(boundary)
        }
        if (remaining.isNotEmpty()) chunks += remaining
        return chunks
    }

    fun reset() {
        activeJob?.cancel()
        activeJob = null
        requestSequence += 1
        _state.value = TranslateUiState()
    }

    private fun friendly(throwable: Throwable): String = when {
        throwable is java.io.IOException ||
            throwable is java.net.UnknownHostException ||
            throwable.cause is java.io.IOException -> 
            "You appear to be offline. Reconnect and try again."
        throwable.message?.contains("not_configured", ignoreCase = true) == true ->
            "Translation is not enabled on this server yet."
        throwable.message?.contains("unauthorized", ignoreCase = true) == true ->
            "Please sign in again to translate."
        throwable.message?.contains("timeout", ignoreCase = true) == true ->
            "Translation timed out. Please try again."
        throwable.message?.contains("text_too_long", ignoreCase = true) == true ->
            "This text is too long. Translate up to 5,000 characters at a time."
        else -> "Couldn't translate right now. Please try again."
    }
}
