package com.example.kbell.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.kbell.device.PoseLandmarkerSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** How the phone is placed: upright, or lying on a long side with the screen turned wide. */
@Serializable
enum class ScreenOrientation {
    PORTRAIT,
    LANDSCAPE,
}

/** User settings, stored as one JSON document in DataStore. */
@Serializable
data class AppSettings(
    /** Silence after the last repetition that closes a set. */
    val pauseSeconds: Int = 10,
    /** Rest announced after a set. */
    val restSeconds: Int = 60,
    /**
     * Without touching the phone: an exercise ends by itself once no new set follows its rest,
     * the next one of a set starts after a spoken announcement, and a set saves the workout.
     */
    val autoAdvance: Boolean = true,
    val poseModel: String = PoseLandmarkerSource.Model.FULL.name,
    val frontCamera: Boolean = false,
    /** Lying on a long side: the screen, the preview and the controls turn wide. */
    val screenOrientation: ScreenOrientation = ScreenOrientation.PORTRAIT,
    val showSkeleton: Boolean = true,
    /** Overlay with live signal values, for tuning the counting thresholds. */
    val debugSignals: Boolean = false,
    /**
     * Keep a debug record of every exercise on the phone — signals, decisions, skeleton points and
     * a camera still a second — so that a mistake can be looked into afterwards.
     */
    val debugRecording: Boolean = true,
    /**
     * Any chat model with an OpenAI-compatible API. The address, the model and the key come from
     * the user; the defaults are DeepSeek, whose vision model also reads the frames of a clip.
     */
    val providerBaseUrl: String = "https://api.deepseek.com",
    val providerModel: String = "deepseek-flash",
    val providerKey: String = "",
    /** Off for models that do not read images: they get only the description of the movement. */
    val providerSupportsImages: Boolean = true,
) {
    val model: PoseLandmarkerSource.Model
        get() = PoseLandmarkerSource.Model.entries.firstOrNull { it.name == poseModel }
            ?: PoseLandmarkerSource.Model.FULL

    /** True when the model can be asked about a clip. */
    val providerConfigured: Boolean
        get() = providerBaseUrl.isNotBlank() && providerModel.isNotBlank() && providerKey.isNotBlank()
}

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val key = stringPreferencesKey("settings")

    private fun decode(text: String?): AppSettings =
        text?.let { runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull() } ?: AppSettings()

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decode(it[key]) }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            prefs[key] = json.encodeToString(transform(decode(prefs[key])))
        }
    }
}
