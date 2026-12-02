package tech.shaffersoftworks.remotescreens.server.service

import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApk
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.routes.model.EnrollmentRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.EnrollmentResponse
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

private const val ENROLLMENT_TOKEN_TTL_MINUTES = 60L
private const val MILLISECONDS_PER_MINUTE = 60_000L
private const val EXTRA = "android.app.extra."
private val WIFI_SECURITY_TYPES = setOf("NONE", "WPA", "WEP")

/** Why an enrollment QR code cannot be made. */
class EnrollmentUnavailableException(message: String) : RuntimeException(message)

/**
 * QR enrollment: the code a factory-reset tablet scans to download the player from the add-on and make it its device
 * owner. The download is allowed with a short-lived token, so several tablets can be enrolled from one code.
 */
class EnrollmentService(
    private val playerApkRepository: PlayerApkRepository,
    private val playerPort: Int,
    private val playerTokens: PlayerTokens = PlayerTokens(),
    private val defaultHost: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Token to the time it expires. */
    private val tokens = ConcurrentHashMap<String, Long>()

    /**
     * The QR payload for enrolling tablets:
     * 1. Takes the player APK the add-on carries; fails when there is none.
     * 2. Uses the request's host, or else the add-on's own address; fails when neither is known.
     * 3. Makes a download token that lasts 60 minutes, for `/player/apk?enroll=<token>`.
     * 4. Builds the Android provisioning extras: the device admin receiver, the download URL, the APK's signature
     *    checksum (or its file checksum when it has none), skip encryption, keep system apps, optional Wi-Fi, and the
     *    add-on's `host:port` for the player.
     *
     * Wi-Fi is added only when an SSID is given; security is NONE, WPA or WEP (WPA otherwise), and the password is
     * left out for NONE.
     */
    fun createEnrollment(request: EnrollmentRequest): EnrollmentResponse {
        val apk = playerApkRepository.current()
            ?: throw EnrollmentUnavailableException("The add-on has no player app to hand out")

        val host = request.host?.trim()?.ifEmpty { null } ?: defaultHost()
            ?: throw EnrollmentUnavailableException(
                "The add-on's address on the network is unknown; enter it",
            )

        val token = playerTokens.newToken()
        val expiresAt = now() + ENROLLMENT_TOKEN_TTL_MINUTES * MILLISECONDS_PER_MINUTE
        tokens[token] = expiresAt
        val server = "$host:$playerPort"
        val downloadUrl = "http://$server/player/apk?enroll=$token"

        return EnrollmentResponse(
            provisioning = provisioningJson(
                apk = apk,
                downloadUrl = downloadUrl,
                server = server,
                request = request,
            ).toString(),
            downloadUrl = downloadUrl,
            expiresAt = expiresAt,
        )
    }

    /** Whether [token] is an enrollment download token that has not expired. Drops expired tokens first. */
    fun isValidToken(token: String?): Boolean {
        val currentTime = now()
        tokens.entries.removeIf { (_, expiresAt) -> expiresAt <= currentTime }

        return token != null && tokens.containsKey(token)
    }

    private fun provisioningJson(
        apk: PlayerApk,
        downloadUrl: String,
        server: String,
        request: EnrollmentRequest,
    ): JsonObject = buildJsonObject {
        put("${EXTRA}PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME", ADMIN_COMPONENT)
        put("${EXTRA}PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", downloadUrl)
        val signatureChecksum = apk.signatureChecksum

        if (signatureChecksum != null) {
            put("${EXTRA}PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM", signatureChecksum)
        } else {
            put("${EXTRA}PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM", packageChecksum(apk))
        }

        put("${EXTRA}PROVISIONING_SKIP_ENCRYPTION", true)
        put("${EXTRA}PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true)
        val wifiSsid = request.wifiSsid?.trim()?.ifEmpty { null }

        if (wifiSsid != null) {
            put("${EXTRA}PROVISIONING_WIFI_SSID", wifiSsid)
            val security = request.wifiSecurity?.uppercase()?.takeIf { it in WIFI_SECURITY_TYPES } ?: "WPA"
            put("${EXTRA}PROVISIONING_WIFI_SECURITY_TYPE", security)

            request.wifiPassword?.takeIf { it.isNotEmpty() && security != "NONE" }
                ?.let { password -> put("${EXTRA}PROVISIONING_WIFI_PASSWORD", password) }
        }

        putJsonObject("${EXTRA}PROVISIONING_ADMIN_EXTRAS_BUNDLE") { put(EXTRA_SERVER, server) }
    }

    /** The APK's own SHA-256, for an APK packaged without its signature checksum; it changes with every build. */
    private fun packageChecksum(apk: PlayerApk): String {
        val digest = MessageDigest.getInstance("SHA-256")

        apk.file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

            while (true) {
                val read = input.read(buffer)

                if (read < 0) break

                digest.update(buffer, 0, read)
            }
        }

        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest())
    }

    companion object {
        /** The player's device admin receiver, which provisioning makes the device owner. */
        const val ADMIN_COMPONENT =
            "tech.shaffersoftworks.remotescreens.player/tech.shaffersoftworks.remotescreens.player.receiver.LockTaskDeviceAdminReceiver"

        /** The add-on's `host:port`, handed to the player in the admin extras so it connects without searching. */
        const val EXTRA_SERVER = "server"
    }
}
