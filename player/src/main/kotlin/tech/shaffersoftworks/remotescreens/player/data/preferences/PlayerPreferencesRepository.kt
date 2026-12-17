package tech.shaffersoftworks.remotescreens.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the player remembers between starts: who it is, where the add-on is, and the token it was given. */
@Singleton
class PlayerPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    /** `host:port` of the add-on, found over mDNS or typed in. */
    val server: Flow<String?> = dataStore.data.map { preferences -> preferences[SERVER_KEY] }

    val token: Flow<String?> = dataStore.data.map { preferences -> preferences[TOKEN_KEY] }

    val screenName: Flow<String?> = dataStore.data.map { preferences -> preferences[SCREEN_NAME_KEY] }

    /**
     * The `Welcome.serverId` of the add-on that holds [token]. Only that add-on may unpair this tablet; null when
     * it was paired by an older add-on and has not been welcomed by a newer one since.
     */
    val pairedServerId: Flow<String?> = dataStore.data.map { preferences -> preferences[PAIRED_SERVER_ID_KEY] }

    /** The add-on key and TLS ports this tablet pinned; null before an add-on with TLS has welcomed it. */
    val pinnedAddOn: Flow<PinnedAddOn?> = dataStore.data.map { preferences ->
        val pin = preferences[TLS_PIN_KEY]
        val port = preferences[TLS_PORT_KEY]
        val intercomPort = preferences[TLS_INTERCOM_PORT_KEY]

        if (pin != null && port != null && intercomPort != null) {
            PinnedAddOn(publicKeyPin = pin, port = port, intercomPort = intercomPort)
        } else {
            null
        }
    }

    /**
     * The screen's Kiosk lock setting, kept so the lock comes back after a restart before the add-on answers. QR
     * enrollment turns it on before the screen is even added.
     */
    val isKioskEnabled: Flow<Boolean> = dataStore.data.map { preferences -> preferences[KIOSK_ENABLED_KEY] ?: false }

    /** Unlocked on the tablet with the PIN. Kept on disk so a crash does not lock a tablet unlocked on purpose. */
    val isKioskSuppressed: Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KIOSK_SUPPRESSED_KEY] ?: false }

    /** Set by QR enrollment: ask once to leave battery optimization before lock task hides that dialog. */
    val isBatteryPromptPending: Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[BATTERY_PROMPT_PENDING_KEY] ?: false }

    /** A random id kept until the user forgets the pairing, so the add-on knows this screen again. */
    suspend fun deviceId(): String {
        val updatedPreferences = dataStore.edit { preferences ->
            if (preferences[DEVICE_ID_KEY] == null) preferences[DEVICE_ID_KEY] = UUID.randomUUID().toString()
        }

        return checkNotNull(updatedPreferences[DEVICE_ID_KEY])
    }

    suspend fun setServer(server: String) {
        dataStore.edit { preferences -> preferences[SERVER_KEY] = server }
    }

    suspend fun setPairing(token: String, screenName: String?, serverId: String?) {
        dataStore.edit { preferences ->
            preferences[TOKEN_KEY] = token
            preferences.putOrRemove(SCREEN_NAME_KEY, screenName)
            preferences.putOrRemove(PAIRED_SERVER_ID_KEY, serverId)
        }
    }

    /**
     * A paired Welcome proves that add-on holds [token], so its id is the one to remember. This also fills in the id
     * for a tablet paired before add-ons sent one.
     */
    suspend fun setPairedServerId(serverId: String) {
        dataStore.edit { preferences ->
            if (preferences[TOKEN_KEY] != null) preferences[PAIRED_SERVER_ID_KEY] = serverId
        }
    }

    /** Pins [pinned], or forgets the pin when it is null. */
    suspend fun setPinnedAddOn(pinned: PinnedAddOn?) {
        dataStore.edit { preferences ->
            if (pinned == null) {
                preferences.removePin()
            } else {
                preferences[TLS_PIN_KEY] = pinned.publicKeyPin
                preferences[TLS_PORT_KEY] = pinned.port
                preferences[TLS_INTERCOM_PORT_KEY] = pinned.intercomPort
            }
        }
    }

    /** Turning the kiosk on again from Home Assistant also ends an unlock made on the tablet. */
    suspend fun setKioskEnabled(isEnabled: Boolean) {
        dataStore.edit { preferences ->
            val wasEnabled = preferences[KIOSK_ENABLED_KEY] ?: false
            preferences[KIOSK_ENABLED_KEY] = isEnabled

            if (isEnabled && !wasEnabled) preferences.remove(KIOSK_SUPPRESSED_KEY)
        }
    }

    suspend fun setKioskSuppressed(isSuppressed: Boolean) {
        dataStore.edit { preferences -> preferences[KIOSK_SUPPRESSED_KEY] = isSuppressed }
    }

    suspend fun setBatteryPromptPending(isPending: Boolean) {
        dataStore.edit { preferences -> preferences[BATTERY_PROMPT_PENDING_KEY] = isPending }
    }

    /**
     * Clear the pairing. A local reset also needs a fresh identity: the server may still require the old
     * identity's token. Keep the identity when acknowledging a server-initiated removal on the current session.
     * A local reset also forgets the pinned key, so the tablet can pair with another add-on; a removal by the
     * paired add-on keeps it, since that add-on still holds the same key.
     */
    suspend fun forget(resetDeviceId: Boolean = false) {
        dataStore.edit { preferences ->
            preferences.remove(TOKEN_KEY)
            preferences.remove(SCREEN_NAME_KEY)
            preferences.remove(PAIRED_SERVER_ID_KEY)

            if (resetDeviceId) preferences.removePin()

            if (resetDeviceId) preferences[DEVICE_ID_KEY] = UUID.randomUUID().toString()
        }
    }

    private fun MutablePreferences.removePin() {
        remove(TLS_PIN_KEY)
        remove(TLS_PORT_KEY)
        remove(TLS_INTERCOM_PORT_KEY)
    }

    private fun MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
        if (value != null) this[key] = value else remove(key)
    }

    private companion object {
        val DEVICE_ID_KEY = stringPreferencesKey("device_id")
        val SERVER_KEY = stringPreferencesKey("server")
        val TOKEN_KEY = stringPreferencesKey("token")
        val SCREEN_NAME_KEY = stringPreferencesKey("screen_name")
        val PAIRED_SERVER_ID_KEY = stringPreferencesKey("paired_server_id")
        val KIOSK_ENABLED_KEY = booleanPreferencesKey("kiosk_enabled")
        val KIOSK_SUPPRESSED_KEY = booleanPreferencesKey("kiosk_suppressed")
        val BATTERY_PROMPT_PENDING_KEY = booleanPreferencesKey("battery_prompt_pending")
        val TLS_PIN_KEY = stringPreferencesKey("tls_pin")
        val TLS_PORT_KEY = intPreferencesKey("tls_port")
        val TLS_INTERCOM_PORT_KEY = intPreferencesKey("tls_intercom_port")
    }
}

/** The add-on key a tablet pinned ([publicKeyPin]) and that add-on's TLS ports. */
data class PinnedAddOn(
    val publicKeyPin: String,
    val port: Int,
    val intercomPort: Int,
)
