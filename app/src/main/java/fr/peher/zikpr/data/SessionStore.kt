package fr.peher.zikpr.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SessionState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val token: String = "",
    val username: String = "",
    val displayName: String = "",
    val autoDjEnabled: Boolean = true,
    val autoCachePreloadCount: Int = DEFAULT_AUTO_CACHE_PRELOAD_COUNT,
    val autoCacheMaxMb: Int = DEFAULT_AUTO_CACHE_MAX_MB,
    val manualCacheMaxMb: Int = DEFAULT_MANUAL_CACHE_MAX_MB
) {
    val isLoggedIn: Boolean get() = token.isNotBlank() && serverUrl.isNotBlank()
    val shownName: String get() = displayName.ifBlank { username.ifBlank { "Utilisateur" } }

    companion object {
        const val DEFAULT_SERVER_URL = "https://music.peher.fr"
        const val DEFAULT_AUTO_CACHE_PRELOAD_COUNT = 5
        const val DEFAULT_AUTO_CACHE_MAX_MB = 2048
        const val DEFAULT_MANUAL_CACHE_MAX_MB = 2048
    }
}

class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("zikpr_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readPrefs())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    val current: SessionState get() = _state.value

    private fun readPrefs(): SessionState {
        val url = normalizeUrl(prefs.getString(KEY_SERVER_URL, SessionState.DEFAULT_SERVER_URL).orEmpty())
        return SessionState(
            serverUrl = url.ifBlank { SessionState.DEFAULT_SERVER_URL },
            token = prefs.getString(KEY_TOKEN, "").orEmpty(),
            username = prefs.getString(KEY_USERNAME, "").orEmpty(),
            displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty(),
            autoDjEnabled = prefs.getBoolean(KEY_AUTO_DJ, true),
            autoCachePreloadCount = prefs.getInt(KEY_AUTO_CACHE_PRELOAD, SessionState.DEFAULT_AUTO_CACHE_PRELOAD_COUNT)
                .coerceIn(0, 20),
            autoCacheMaxMb = prefs.getInt(KEY_AUTO_CACHE_MAX_MB, SessionState.DEFAULT_AUTO_CACHE_MAX_MB)
                .coerceIn(128, 32768),
            manualCacheMaxMb = prefs.getInt(KEY_MANUAL_CACHE_MAX_MB, SessionState.DEFAULT_MANUAL_CACHE_MAX_MB)
                .let { if (it <= 0) 0 else it.coerceIn(512, 32768) }
        )
    }

    fun saveSession(serverUrl: String, token: String, user: UserDto?) {
        val normalized = normalizeUrl(serverUrl)
        prefs.edit {
            putString(KEY_SERVER_URL, normalized)
            putString(KEY_TOKEN, token)
            putString(KEY_USERNAME, user?.username.orEmpty())
            putString(KEY_DISPLAY_NAME, user?.displayName.orEmpty())
        }
        _state.value = _state.value.copy(
            serverUrl = normalized,
            token = token,
            username = user?.username.orEmpty(),
            displayName = user?.displayName.orEmpty()
        )
    }

    fun updateServerUrl(serverUrl: String) {
        val normalized = normalizeUrl(serverUrl)
        prefs.edit { putString(KEY_SERVER_URL, normalized) }
        _state.value = _state.value.copy(serverUrl = normalized)
    }

    fun setAutoDjEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_DJ, enabled) }
        _state.value = _state.value.copy(autoDjEnabled = enabled)
    }

    fun setAutoCachePreloadCount(count: Int) {
        val clamped = count.coerceIn(0, 20)
        prefs.edit { putInt(KEY_AUTO_CACHE_PRELOAD, clamped) }
        _state.value = _state.value.copy(autoCachePreloadCount = clamped)
    }

    fun setAutoCacheMaxMb(maxMb: Int) {
        val clamped = maxMb.coerceIn(128, 32768)
        prefs.edit { putInt(KEY_AUTO_CACHE_MAX_MB, clamped) }
        _state.value = _state.value.copy(autoCacheMaxMb = clamped)
    }

    fun setManualCacheMaxMb(maxMb: Int) {
        val clamped = if (maxMb <= 0) 0 else maxMb.coerceIn(512, 32768)
        prefs.edit { putInt(KEY_MANUAL_CACHE_MAX_MB, clamped) }
        _state.value = _state.value.copy(manualCacheMaxMb = clamped)
    }

    fun clearAuth() {
        prefs.edit {
            remove(KEY_TOKEN)
            remove(KEY_USERNAME)
            remove(KEY_DISPLAY_NAME)
        }
        _state.value = _state.value.copy(
            token = "",
            username = "",
            displayName = ""
        )
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_TOKEN = "token"
        private const val KEY_USERNAME = "username"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_AUTO_DJ = "auto_dj"
        private const val KEY_AUTO_CACHE_PRELOAD = "auto_cache_preload_count"
        private const val KEY_AUTO_CACHE_MAX_MB = "auto_cache_max_mb"
        private const val KEY_MANUAL_CACHE_MAX_MB = "manual_cache_max_mb"

        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return SessionState.DEFAULT_SERVER_URL
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
