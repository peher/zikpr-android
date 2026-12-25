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
    val autoDjEnabled: Boolean = true
) {
    val isLoggedIn: Boolean get() = token.isNotBlank() && serverUrl.isNotBlank()
    val shownName: String get() = displayName.ifBlank { username.ifBlank { "Utilisateur" } }

    companion object {
        const val DEFAULT_SERVER_URL = "https://music.peher.fr"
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
            autoDjEnabled = prefs.getBoolean(KEY_AUTO_DJ, true)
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
