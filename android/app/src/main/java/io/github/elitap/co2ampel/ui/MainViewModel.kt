package io.github.elitap.co2ampel.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.elitap.co2ampel.data.Co2Repository
import io.github.elitap.co2ampel.data.ControlResult
import io.github.elitap.co2ampel.data.DeviceControlRepository
import io.github.elitap.co2ampel.data.LatestResult
import io.github.elitap.co2ampel.data.PriceRepository
import io.github.elitap.co2ampel.data.SettingsStore
import io.github.elitap.co2ampel.domain.DayAheadPrices
import io.github.elitap.co2ampel.domain.History
import io.github.elitap.co2ampel.domain.NightRest
import io.github.elitap.co2ampel.domain.Zone
import io.github.elitap.co2ampel.domain.biddingZoneFor
import io.github.elitap.co2ampel.widget.updateAllWidgets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val zone: String = SettingsStore.DEFAULT_ZONE,
    val latest: LatestResult? = null,
    val history: History? = null,
    /** Day-Ahead-Preise der gewählten Zone; null solange nicht geladen oder nicht verfügbar. */
    val prices: DayAheadPrices? = null,
    val pricesLoading: Boolean = false,
    val pricesAt: java.time.Instant? = null,
    /** Nachtruhe aus geraete.yaml; null = keine oder (noch) nicht geladen. */
    val nightRest: NightRest? = null,
    /** Schwellen der Empfehlung aus geraete.yaml (ct/kWh Ersparnis durchs Warten). */
    val waitCt: Double = 2.0,
    val redCt: Double = 5.0,
    val zones: List<Zone> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Co2Repository(app)
    private val settings = SettingsStore(app)
    private val priceRepo = PriceRepository()
    private val controlRepo = DeviceControlRepository()
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.selectedZone.distinctUntilChanged().collect { zone ->
                _state.update { it.copy(zone = zone, history = null, prices = null, pricesAt = null) }
                loadHistory(zone)
                loadPrices(zone)
            }
        }
        viewModelScope.launch {
            val cached = runCatching { repo.cachedLatest() }.getOrNull()
            _state.update { it.copy(latest = it.latest ?: cached) }
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val result = runCatching { repo.latest() }.getOrNull()
            _state.update {
                it.copy(latest = result ?: it.latest, loading = false, error = result?.fromNetwork != true)
            }
            loadHistory(_state.value.zone)
            loadPrices(_state.value.zone)
            loadNightRest()
            runCatching { updateAllWidgets(getApplication()) }
        }
    }

    fun loadZones() {
        viewModelScope.launch {
            val zones = runCatching { repo.zones() }.getOrDefault(emptyList())
            _state.update { it.copy(zones = zones) }
        }
    }

    fun selectZone(zone: String) {
        viewModelScope.launch { settings.setSelectedZone(zone) }
    }

    private suspend fun loadHistory(zone: String) {
        val history = runCatching { repo.history(zone) }.getOrNull()
        _state.update { if (it.zone == zone) it.copy(history = history) else it }
    }

    private suspend fun loadNightRest() {
        val c = (runCatching { controlRepo.load(null) }.getOrNull() as? ControlResult.Loaded)?.control ?: return
        _state.update {
            it.copy(
                nightRest = if (c.nightEnabled) NightRest(c.nightFrom, c.nightTo) else null,
                waitCt = c.waitFrom,
                redCt = c.redFrom,
            )
        }
    }

    private suspend fun loadPrices(zone: String) {
        val bzn = biddingZoneFor(zone) ?: return
        // Energy-Charts begrenzt die Abrufe: denselben Stand höchstens alle 5 Minuten neu holen.
        val s = _state.value
        val at = s.pricesAt
        if (s.prices?.bzn == bzn && at != null && at.isAfter(java.time.Instant.now().minusSeconds(300))) return
        _state.update { it.copy(pricesLoading = true) }
        val prices = runCatching { priceRepo.dayAhead(bzn) }.getOrNull()
        _state.update {
            if (it.zone != zone) it
            else it.copy(
                prices = prices ?: it.prices?.takeIf { p -> p.bzn == bzn },
                pricesLoading = false,
                pricesAt = if (prices != null) java.time.Instant.now() else it.pricesAt,
            )
        }
    }
}
