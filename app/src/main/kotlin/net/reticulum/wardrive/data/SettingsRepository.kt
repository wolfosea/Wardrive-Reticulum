package net.reticulum.wardrive.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.BuiltInBeeps
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.ThemeMode
import net.reticulum.wardrive.data.model.WardriveSettings
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    companion object {
        private val KEY_BOT_HASHES = stringPreferencesKey("bot_hashes")
        private val KEY_BOT_ADDRESS_MODE = stringPreferencesKey("bot_address_mode")
        private val KEY_ACTIVE_BOT_HASH = stringPreferencesKey("active_bot_hash")
        private val KEY_INTERVAL = intPreferencesKey("announce_interval_secs")
        private val KEY_RESPONDER_INTERVAL = intPreferencesKey("responder_interval_secs")
        private val KEY_SEND_MODE = stringPreferencesKey("send_mode")
        private val KEY_SHARED_INSTANCE_PORT = intPreferencesKey("shared_instance_port")
        private val KEY_MAP_STYLE_URL = stringPreferencesKey("map_style_url")
        private val KEY_SMART_UPDATES = booleanPreferencesKey("smart_updates")
        private val KEY_SMART_UPDATES_MIN_DIST = intPreferencesKey("smart_updates_min_dist_meters")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_BOT_MAP_URL = stringPreferencesKey("bot_map_url")
        private val KEY_BEACON_FEEDBACK_ENABLED = booleanPreferencesKey("beacon_feedback_enabled")
        private val KEY_BEACON_SOUND_URI = stringPreferencesKey("beacon_sound_uri")
        private val KEY_REPLY_SOUND_URI = stringPreferencesKey("reply_sound_uri")
        private val KEY_NO_REPLY_SOUND_URI = stringPreferencesKey("no_reply_sound_uri")
        private val KEY_BEACON_VIBRATE = booleanPreferencesKey("beacon_vibrate")
        private val KEY_PING_TIMEOUT = intPreferencesKey("ping_timeout_secs")
        private val KEY_PATH_REQUEST_TIMEOUT = intPreferencesKey("path_request_timeout_secs")
        private val KEY_SHARED_INSTANCE_RPC_KEY = stringPreferencesKey("shared_instance_rpc_key")
        private val KEY_SHARED_INSTANCE_RPC_PORT = intPreferencesKey("shared_instance_rpc_port")
    }

    val settings: Flow<WardriveSettings> = dataStore.data.map { prefs ->
        WardriveSettings(
            botHashes = prefs[KEY_BOT_HASHES]
                ?.split("\n")
                ?.filter { it.isNotBlank() }
                ?: emptyList(),
            botAddressMode = runCatching {
                BotAddressMode.valueOf(prefs[KEY_BOT_ADDRESS_MODE] ?: "MANUAL")
            }.getOrDefault(BotAddressMode.MANUAL),
            activeBotHash = prefs[KEY_ACTIVE_BOT_HASH] ?: "",
            announceIntervalSecs = prefs[KEY_INTERVAL] ?: 30,
            responderIntervalSecs = prefs[KEY_RESPONDER_INTERVAL] ?: 10,
            sendMode = runCatching {
                SendMode.valueOf(prefs[KEY_SEND_MODE] ?: "NODE")
            }.getOrDefault(SendMode.NODE),
            sharedInstancePort = prefs[KEY_SHARED_INSTANCE_PORT] ?: 37428,
            mapStyleUrl = prefs[KEY_MAP_STYLE_URL]
                ?: "https://tiles.openfreemap.org/styles/liberty",
            smartUpdates = prefs[KEY_SMART_UPDATES] ?: true,
            smartUpdatesMinDistanceMeters = prefs[KEY_SMART_UPDATES_MIN_DIST] ?: 20,
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[KEY_THEME_MODE] ?: "SYSTEM")
            }.getOrDefault(ThemeMode.SYSTEM),
            botMapUrl = prefs[KEY_BOT_MAP_URL] ?: "",
            beaconFeedbackEnabled = prefs[KEY_BEACON_FEEDBACK_ENABLED] ?: true,
            beaconSoundUri = prefs[KEY_BEACON_SOUND_URI] ?: BuiltInBeeps.OUTGOING,
            replySoundUri = prefs[KEY_REPLY_SOUND_URI] ?: BuiltInBeeps.INCOMING,
            noReplySoundUri = prefs[KEY_NO_REPLY_SOUND_URI] ?: BuiltInBeeps.NO_REPLY,
            beaconVibrate = prefs[KEY_BEACON_VIBRATE] ?: false,
            pingTimeoutSecs = prefs[KEY_PING_TIMEOUT] ?: 30,
            pathRequestTimeoutSecs = prefs[KEY_PATH_REQUEST_TIMEOUT] ?: 15,
            sharedInstanceRpcKey = prefs[KEY_SHARED_INSTANCE_RPC_KEY] ?: "",
            sharedInstanceRpcPort = prefs[KEY_SHARED_INSTANCE_RPC_PORT] ?: 37429,
        )
    }

    suspend fun updateSettings(settings: WardriveSettings) {
        dataStore.edit { prefs ->
            prefs[KEY_BOT_HASHES] = settings.botHashes.joinToString("\n")
            prefs[KEY_BOT_ADDRESS_MODE] = settings.botAddressMode.name
            prefs[KEY_ACTIVE_BOT_HASH] = settings.activeBotHash
            prefs[KEY_INTERVAL] = settings.announceIntervalSecs
            prefs[KEY_RESPONDER_INTERVAL] = settings.responderIntervalSecs
            prefs[KEY_SEND_MODE] = settings.sendMode.name
            prefs[KEY_SHARED_INSTANCE_PORT] = settings.sharedInstancePort
            prefs[KEY_MAP_STYLE_URL] = settings.mapStyleUrl
            prefs[KEY_SMART_UPDATES] = settings.smartUpdates
            prefs[KEY_SMART_UPDATES_MIN_DIST] = settings.smartUpdatesMinDistanceMeters
            prefs[KEY_THEME_MODE] = settings.themeMode.name
            prefs[KEY_BOT_MAP_URL] = settings.botMapUrl
            prefs[KEY_BEACON_FEEDBACK_ENABLED] = settings.beaconFeedbackEnabled
            prefs[KEY_BEACON_SOUND_URI] = settings.beaconSoundUri
            prefs[KEY_REPLY_SOUND_URI] = settings.replySoundUri
            prefs[KEY_NO_REPLY_SOUND_URI] = settings.noReplySoundUri
            prefs[KEY_BEACON_VIBRATE] = settings.beaconVibrate
            prefs[KEY_PING_TIMEOUT] = settings.pingTimeoutSecs
            prefs[KEY_PATH_REQUEST_TIMEOUT] = settings.pathRequestTimeoutSecs
            prefs[KEY_SHARED_INSTANCE_RPC_KEY] = settings.sharedInstanceRpcKey
            prefs[KEY_SHARED_INSTANCE_RPC_PORT] = settings.sharedInstanceRpcPort
        }
    }
}
