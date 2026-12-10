package app.enervue.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.enervue.data.SiteStore
import app.enervue.data.TelemetryApi
import app.enervue.domain.GenSummary
import app.enervue.domain.GeoconLinkParser
import app.enervue.domain.SiteConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SetupViewModel(
    private val api: TelemetryApi,
    private val store: SiteStore,
    initialLink: String?,
) : ViewModel() {

    sealed interface Phase {
        data object Editing : Phase
        data object Verifying : Phase
        data class Verified(val site: SiteConfig, val gen: GenSummary) : Phase
        data class Failed(val message: String) : Phase
    }

    data class UiState(
        val input: String = "",
        val draft: SiteConfig? = null,
        val inputError: String? = null,
        val name: String = "",
        val dcKw: String = "",
        val acKw: String = "",
        val lat: String = "",
        val lon: String = "",
        val phase: Phase = Phase.Editing,
    ) {
        val canVerify: Boolean get() = draft != null && phase !is Phase.Verifying && phase !is Phase.Verified
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var verifyJob: Job? = null

    init {
        if (!initialLink.isNullOrBlank()) onInput(initialLink)
    }

    fun onInput(text: String) {
        verifyJob?.cancel()
        val result = GeoconLinkParser.parse(text)
        _state.update { s ->
            when (result) {
                is GeoconLinkParser.Result.Success -> {
                    val d = result.draft
                    s.copy(
                        input = text,
                        draft = d,
                        inputError = null,
                        name = d.name,
                        dcKw = d.dcKw?.toString().orEmpty(),
                        acKw = d.acKw?.toString().orEmpty(),
                        lat = d.lat?.toString().orEmpty(),
                        lon = d.lon?.toString().orEmpty(),
                        phase = Phase.Editing,
                    )
                }
                is GeoconLinkParser.Result.Failure ->
                    s.copy(input = text, draft = null, inputError = if (text.isBlank()) null else result.reason, phase = Phase.Editing)
            }
        }
    }

    fun onName(v: String) = _state.update { it.copy(name = v, phase = Phase.Editing) }
    fun onDc(v: String) = _state.update { it.copy(dcKw = v.filterNumeric(), phase = Phase.Editing) }
    fun onAc(v: String) = _state.update { it.copy(acKw = v.filterNumeric(), phase = Phase.Editing) }
    fun onLat(v: String) = _state.update { it.copy(lat = v.filterNumeric(signed = true), phase = Phase.Editing) }
    fun onLon(v: String) = _state.update { it.copy(lon = v.filterNumeric(signed = true), phase = Phase.Editing) }

    /** Confirms the logger answers, stores the site with the resolved API origin and reports completion. */
    fun verifyAndSave(onDone: () -> Unit) {
        val s = _state.value
        val draft = s.draft ?: return
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            _state.update { it.copy(phase = Phase.Verifying) }
            runCatching { api.verify(draft.apiOrigin, draft.sno) }
                .onSuccess { v ->
                    val site = draft.copy(
                        name = s.name.trim().ifEmpty { draft.sno },
                        dcKw = s.dcKw.toDoubleOrNull()?.takeIf { it > 0 },
                        acKw = s.acKw.toDoubleOrNull()?.takeIf { it > 0 },
                        lat = s.lat.toDoubleOrNull()?.takeIf { it in -90.0..90.0 },
                        lon = s.lon.toDoubleOrNull()?.takeIf { it in -180.0..180.0 },
                        apiOrigin = v.origin,
                        addedAt = System.currentTimeMillis(),
                    )
                    _state.update { it.copy(phase = Phase.Verified(site, v.gen)) }
                    store.upsert(site)
                    // Let the success state register before moving on.
                    delay(900)
                    onDone()
                }
                .onFailure { e ->
                    _state.update { it.copy(phase = Phase.Failed(e.message ?: "Couldn't reach the logger")) }
                }
        }
    }

    private fun String.filterNumeric(signed: Boolean = false): String {
        val allowed = filterIndexed { i, c -> c.isDigit() || c == '.' || (signed && c == '-' && i == 0) }
        val firstDot = allowed.indexOf('.')
        return if (firstDot < 0) allowed else allowed.substring(0, firstDot + 1) + allowed.substring(firstDot + 1).replace(".", "")
    }
}
