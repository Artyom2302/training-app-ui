package com.example.kbell.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.ai.OpenAiCompatibleProvider
import com.example.kbell.ai.ProviderException
import com.example.kbell.data.AppSettings
import com.example.kbell.data.ScreenOrientation
import com.example.kbell.device.PoseLandmarkerSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    /** Outcome of the last check of the AI provider. */
    data class ProviderCheck(val running: Boolean = false, val ok: Boolean = false, val message: String? = null)

    val settings: StateFlow<AppSettings> = graph.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val kettlebells: StateFlow<List<Int>> = graph.repository.observeKettlebells()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _check = MutableStateFlow(ProviderCheck())
    val check: StateFlow<ProviderCheck> = _check.asStateFlow()

    /** True while the newest debug record is being packed. */
    private val _packing = MutableStateFlow(false)
    val packing: StateFlow<Boolean> = _packing.asStateFlow()

    /** An archive of a debug record, ready for the share sheet. */
    private val _archive = MutableSharedFlow<File>(extraBufferCapacity = 1)
    val archive: SharedFlow<File> = _archive

    fun setPauseSeconds(seconds: Int) = update { it.copy(pauseSeconds = seconds.coerceIn(PAUSE_MIN, PAUSE_MAX)) }

    fun setRestSeconds(seconds: Int) = update { it.copy(restSeconds = seconds.coerceIn(REST_MIN, REST_MAX)) }

    fun setAutoAdvance(enabled: Boolean) = update { it.copy(autoAdvance = enabled) }

    fun setModel(model: PoseLandmarkerSource.Model) = update { it.copy(poseModel = model.name) }

    fun setFrontCamera(enabled: Boolean) = update { it.copy(frontCamera = enabled) }

    fun setLandscape(enabled: Boolean) = update {
        it.copy(screenOrientation = if (enabled) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT)
    }

    fun setShowSkeleton(enabled: Boolean) = update { it.copy(showSkeleton = enabled) }

    fun setDebugSignals(enabled: Boolean) = update { it.copy(debugSignals = enabled) }

    fun setDebugRecording(enabled: Boolean) = update { it.copy(debugRecording = enabled) }

    /** Packs the newest debug record into one archive; it comes out through [archive]. */
    fun shareLatestRecord() {
        if (_packing.value) return
        _packing.value = true
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { graph.debug.latest() }
                val packed = latest?.let { withContext(Dispatchers.IO) { graph.debug.zip(it) } }
                if (packed != null) _archive.emit(packed)
            } finally {
                _packing.value = false
            }
        }
    }

    fun setProviderBaseUrl(url: String) = update { it.copy(providerBaseUrl = url.trim().take(MAX_URL)) }

    fun setProviderModel(model: String) = update { it.copy(providerModel = model.trim().take(MAX_MODEL)) }

    fun setProviderKey(key: String) = update { it.copy(providerKey = key.trim().take(MAX_KEY)) }

    fun setProviderImages(accepted: Boolean) = update { it.copy(providerSupportsImages = accepted) }

    fun addKettlebell(weightKg: Int) {
        viewModelScope.launch { if (weightKg > 0) graph.repository.addKettlebell(weightKg) }
    }

    fun removeKettlebell(weightKg: Int) {
        viewModelScope.launch { graph.repository.removeKettlebell(weightKg) }
    }

    /** Sends the smallest possible request, to check the address, the model and the key. */
    fun testProvider() {
        val s = settings.value
        if (!s.providerConfigured || _check.value.running) return
        _check.value = ProviderCheck(running = true)
        viewModelScope.launch {
            _check.value = try {
                val reply = OpenAiCompatibleProvider(
                    baseUrl = s.providerBaseUrl,
                    model = s.providerModel,
                    apiKey = s.providerKey,
                    acceptsImages = s.providerSupportsImages,
                ).ping()
                ProviderCheck(ok = true, message = "Связь есть, модель «${s.providerModel}» ответила.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                ProviderCheck(message = e.message ?: "Нет связи с сервером.")
            } catch (e: Exception) {
                ProviderCheck(message = "Не удалось обратиться к серверу: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { graph.settings.update(transform) }
    }

    companion object {
        const val PAUSE_MIN = 5
        const val PAUSE_MAX = 60
        const val REST_MIN = 15
        const val REST_MAX = 300
        private const val MAX_URL = 300
        private const val MAX_MODEL = 120
        private const val MAX_KEY = 300
    }
}
