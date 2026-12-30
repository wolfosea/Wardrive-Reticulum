package net.reticulum.wardrive.community

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The community-map settings. [token] is the decrypted token, kept in memory only for as long as this object lives. */
data class CommunitySettings(
    val serverUrl: String = "",
    val token: String = "",
    val trimRadiusM: Int = PrivacyOptions.DEFAULT_TRIM_M,
    /** Sessions already sent, as a hint for the list. The server still deduplicates every sample. */
    val sharedSessions: Set<Int> = emptySet(),
) {
    /** Sharing is offered only once both an acceptable address and a well-formed token are present. */
    val canShare: Boolean
        get() = CommunityUrl.normalize(serverUrl) != null && CommunityToken.isWellFormed(token)

    // Printed in logs and crash reports by default; the token must not be.
    override fun toString() = "CommunitySettings(serverUrl=$serverUrl, token=<hidden>, trimRadiusM=$trimRadiusM)"
}

@Singleton
class CommunityRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val vault: TokenVault,
) {
    private companion object {
        val KEY_URL = stringPreferencesKey("community_url")
        val KEY_TOKEN = stringPreferencesKey("community_token_sealed")
        val KEY_TRIM = intPreferencesKey("community_trim_m")
        val KEY_SHARED = stringSetPreferencesKey("community_shared_sessions")
    }

    val settings: Flow<CommunitySettings> = dataStore.data.map { p ->
        CommunitySettings(
            serverUrl = p[KEY_URL].orEmpty(),
            token = vault.open(p[KEY_TOKEN]).orEmpty(),
            trimRadiusM = p[KEY_TRIM] ?: PrivacyOptions.DEFAULT_TRIM_M,
            sharedSessions = p[KEY_SHARED].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
        )
    }

    suspend fun saveServerUrl(url: String) = dataStore.edit { it[KEY_URL] = url.trim() }

    suspend fun saveToken(token: String) = dataStore.edit {
        if (token.isBlank()) it.remove(KEY_TOKEN) else it[KEY_TOKEN] = vault.seal(token.trim())
    }

    suspend fun saveTrimRadius(meters: Int) = dataStore.edit { it[KEY_TRIM] = meters.coerceIn(0, PrivacyOptions.MAX_TRIM_M) }

    suspend fun markShared(session: Int) = dataStore.edit { it[KEY_SHARED] = it[KEY_SHARED].orEmpty() + session.toString() }

    /** Forgets the token, and with it which sessions were shared under it. The address stays. */
    suspend fun forgetToken() = dataStore.edit {
        it.remove(KEY_TOKEN)
        it.remove(KEY_SHARED)
    }
}
