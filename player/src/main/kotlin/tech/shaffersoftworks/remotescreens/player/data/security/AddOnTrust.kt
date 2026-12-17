package tech.shaffersoftworks.remotescreens.player.data.security

import kotlinx.coroutines.flow.first
import tech.shaffersoftworks.remotescreens.player.data.preferences.PinnedAddOn
import tech.shaffersoftworks.remotescreens.player.data.preferences.PlayerPreferencesRepository
import tech.shaffersoftworks.remotescreens.shared.TlsEndpoint
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The add-on key this tablet pinned, and its TLS ports. The pin is learned from the first Welcome of an add-on with
 * TLS and kept on disk with the token. While a pin is held every link to the add-on is TLS that only that key
 * passes; an unpaired tablet that meets another key forgets the pin so it can pair again, a paired one never does.
 */
@Singleton
class AddOnTrust @Inject constructor(
    private val preferencesRepository: PlayerPreferencesRepository,
) {
    /** The last pin read, for [PinnedTrustManager], which runs on a TLS thread and cannot suspend. */
    @Volatile
    private var pinned: PinnedAddOn? = null

    /** The pin the trust manager checks right now. */
    val currentPin: String? get() = pinned?.publicKeyPin

    /** The pinned add-on, read from disk. Call before opening a link, so the trust manager checks this pin. */
    suspend fun current(): PinnedAddOn? = preferencesRepository.pinnedAddOn.first().also { pinned = it }

    /**
     * Pins [tls] from a Welcome when nothing is pinned yet. A paired tablet takes it only from the add-on holding
     * its token ([serverId] matching, or an older pairing with no id). Returns true when a pin was saved, so the
     * caller reconnects over TLS.
     */
    suspend fun learn(tls: TlsEndpoint, serverId: String?): Boolean {
        if (current() != null || tls.publicKeyPin.isEmpty() || !holdsTokenFor(serverId)) return false

        val learned = PinnedAddOn(
            publicKeyPin = tls.publicKeyPin,
            port = tls.port,
            intercomPort = tls.intercomPort,
        )

        preferencesRepository.setPinnedAddOn(learned)
        pinned = learned
        Timber.i("Pinned the add-on's key %s; moving to TLS", PinnedTrustManager.shortFingerprint(tls.publicKeyPin))

        return true
    }

    /** Whether this tablet is unpaired, or paired with [serverId] (or with an add-on too old to send its id). */
    private suspend fun holdsTokenFor(serverId: String?): Boolean {
        val token = preferencesRepository.token.first()
        val pairedServerId = preferencesRepository.pairedServerId.first()

        return token == null || pairedServerId == null || pairedServerId == serverId
    }

    /**
     * The add-on presented another key. Unpaired, the pin is dropped so the tablet can pair with this add-on over
     * the plain port. Paired, it is kept, and the token is never sent to that server.
     */
    suspend fun onKeyMismatch(server: String) {
        if (preferencesRepository.token.first() == null) {
            Timber.w("%s has another key than the one pinned; forgetting the pin to pair again", server)
            preferencesRepository.setPinnedAddOn(null)
            pinned = null
        } else {
            Timber.w("%s has another key than the add-on this tablet paired with; not connecting", server)
        }
    }
}
