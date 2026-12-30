package net.reticulum.wardrive.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.reticulum.wardrive.heatmap.SessionVisibility
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The sessions the user switched off on the Sessions tab, so the signal overlay does not draw them.
 * Kept across restarts. Nothing is hidden by default.
 */
@Singleton
class HiddenSessionsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private companion object {
        val KEY_HIDDEN = stringSetPreferencesKey("overlay_hidden_sessions")
    }

    /** [SessionVisibility.key] of every hidden session. */
    val hidden: Flow<Set<String>> = dataStore.data.map { it[KEY_HIDDEN].orEmpty() }.distinctUntilChanged()

    suspend fun setHidden(session: Int, source: Int, hidden: Boolean) = dataStore.edit {
        val key = SessionVisibility.key(session, source)
        val now = it[KEY_HIDDEN].orEmpty()
        it[KEY_HIDDEN] = if (hidden) now + key else now - key
    }

    /** A deleted session no longer needs an entry. */
    suspend fun forget(session: Int, source: Int) = setHidden(session, source, false)

    suspend fun clear() = dataStore.edit { it.remove(KEY_HIDDEN) }
}
