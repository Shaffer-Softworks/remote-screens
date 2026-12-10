package tech.shaffersoftworks.remotescreens.server.service

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.di.serverIoDispatcher
import tech.shaffersoftworks.remotescreens.shared.SentrySettings
import kotlin.time.Duration.Companion.milliseconds

private const val MAPPING_POLL_MS = 30_000L
private const val MAX_TOKEN_LENGTH = 4096
private const val UPLOAD_FAILED_MESSAGE =
    "Upload failed. Check the token's upload scope, organization, network, and quota, then retry."

/** The Sentry organization slug and upload token the editor saves; a blank token keeps the saved one. */
@Serializable
data class MappingUploadSettings(val organization: String = "", val token: String = "")

/** One player build's ProGuard mapping: its Sentry UUID, version, and the SHA-256 of the APK and mapping. */
@Serializable
data class MappingBuild(
    val uuid: String,
    val version: String,
    val apkSha256: String,
    val mappingSha256: String,
)

/**
 * What the editor shows: the organization, whether a token is saved (never the token), a [status] such as
 * `unconfigured`, `uploading`, `uploaded` or `failed`, a message, and each archived build.
 */
@Serializable
data class MappingUploadStatus(
    val organization: String = "",
    val tokenConfigured: Boolean = false,
    val status: String = "unconfigured",
    val message: String = "Configure a Sentry upload token to enable deobfuscation.",
    val builds: List<MappingBuildStatus> = emptyList(),
)

/** Whether one archived build's mapping has been uploaded. */
@Serializable
data class MappingBuildStatus(val version: String, val uuid: String, val uploaded: Boolean)

/**
 * Uploads only locally packaged mappings. Credentials never enter layouts or player settings.
 *
 * The credentials and the set of uploaded builds are kept in the `sentry-mappings` folder, readable by the add-on
 * only. A build is uploaded once per organization, project and mapping; a failed one is tried again only after the
 * credentials change, on a forced [reconcile], or after a restart.
 */
class SentryMappingService(
    dataDir: File,
    apks: PlayerApkRepository,
    private val settings: () -> SentrySettings,
    private val ioDispatcher: CoroutineDispatcher = serverIoDispatcher(),
    private val uploader: suspend (String, String, String, MappingBuild, File) -> Boolean = ::uploadMapping,
) {
    private val archive = SentryMappingArchive(dataDir, apks)
    private val credentialsFile = File(archive.directory, "credentials.json")
    private val uploadedFile = File(archive.directory, "uploaded.json")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private var credentials = runCatching {
        json.decodeFromString<MappingUploadSettings>(credentialsFile.readText())
    }.getOrDefault(MappingUploadSettings())
    private val uploaded = runCatching {
        json.decodeFromString<Set<String>>(uploadedFile.readText()).toMutableSet()
    }.getOrDefault(mutableSetOf())
    private val attempted = mutableSetOf<String>()
    @Volatile private var current = MappingUploadStatus(
        organization = credentials.organization,
        tokenConfigured = credentials.token.isNotBlank(),
    )

    /** Where each archived build's `mapping.txt` is kept, for retracing tablet logs. */
    val mappingDirectory: File get() = archive.directory

    /** The last status, without doing anything. */
    fun status(): MappingUploadStatus = current

    /** Runs [reconcile] in [scope] every 30 seconds until it is cancelled. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                reconcile()
                delay(MAPPING_POLL_MS.milliseconds)
            }
        }
    }

    /**
     * Saves the organization and token, then uploads what is pending. The organization must be a slug of 1 to 100
     * letters, digits, `-` or `_`. The token is up to 4096 characters with no spaces; blank keeps the saved one, but
     * a new organization needs a new token.
     */
    suspend fun configure(request: MappingUploadSettings): MappingUploadStatus = withContext(ioDispatcher) {
        mutex.withLock {
            val organization = request.organization.trim()
            require(organization.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) { "Enter your Sentry organization slug" }
            val token = request.token.trim().ifEmpty { credentials.token }
            require(token.length <= MAX_TOKEN_LENGTH && token.none { it.isWhitespace() }) { "Invalid Sentry token" }
            require(token.isNotEmpty()) { "Enter a Sentry upload token" }

            require(organization == credentials.organization || request.token.isNotBlank()) {
                "Enter a token when changing organization"
            }

            val updated = MappingUploadSettings(organization, token)
            privateMappingWrite(credentialsFile, json.encodeToString(updated))
            credentials = updated
            attempted.clear()
        }

        reconcile()
    }

    /** Forgets the organization and token. The uploaded set and archived mappings stay. */
    suspend fun clear(): MappingUploadStatus = withContext(ioDispatcher) {
        mutex.withLock {
            privateMappingWrite(credentialsFile, json.encodeToString(MappingUploadSettings()))
            credentials = MappingUploadSettings()
            attempted.clear()
            current = MappingUploadStatus()
        }

        current
    }

    /**
     * Archives the current APK's mapping, then uploads each build not yet uploaded. Stops with a status that says why
     * when crash reporting is off, no token is saved, the DSN is not Sentry Cloud, or no build has a mapping. Stops at
     * the first failed upload. [force] retries builds that failed before. Errors never carry their details, which
     * may hold the token.
     */
    suspend fun reconcile(force: Boolean = false): MappingUploadStatus = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                syncMappings(force)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") ignored: Exception) {
                // Exception details and process output may contain credentials; expose only a safe message.
                current = current.copy(
                    status = "failed",
                    message = "Could not prepare or upload mappings. Check server storage and retry.",
                )
            }

            current
        }
    }

    private suspend fun syncMappings(force: Boolean) {
        archive.archiveCurrent()
        val builds = archive.builds()
        val sentry = settings()
        val project = cloudProject(sentry.dsn)

        val prerequisite = when {
            !sentry.enabled -> "disabled" to "Enable and save crash reporting to upload mappings."
            credentials.token.isBlank() -> "unconfigured" to "Configure a Sentry upload token to enable deobfuscation."
            project == null -> "unsupported" to "Mapping uploads currently support Sentry Cloud DSNs only."
            builds.isEmpty() -> "missing" to "This APK has no bundled mapping. Install a release with mapping support."
            else -> null
        }

        if (prerequisite != null) {
            report(builds = builds, project = project, status = prerequisite.first, message = prerequisite.second)

            return
        }

        checkNotNull(project)
        val pending = builds.filter { key(it, project) !in uploaded }
        val candidates = pending.filter { force || key(it, project) !in attempted }

        for (build in candidates) {
            attempted.add(key(build, project))

            report(
                builds = builds,
                project = project,
                status = "uploading",
                message = "Uploading mapping for ${build.version}…"
            )

            if (!upload(build, project)) {
                report(
                    builds = builds,
                    project = project,
                    status = "failed",
                    message = UPLOAD_FAILED_MESSAGE,
                )

                return
            }
        }

        val complete = builds.all { key(it, project) in uploaded }

        report(
            builds = builds,
            project = project,
            status = if (complete) "uploaded" else "failed",
            message = if (complete) {
                "Mappings uploaded for ${builds.size} player build(s)."
            } else {
                "Some mappings need a retry."
            },
        )
    }

    private suspend fun upload(build: MappingBuild, project: String): Boolean {
        val mapping = archive.verifiedMapping(build)
        val success = uploader(credentials.organization, project, credentials.token, build, mapping)

        if (success) {
            val updated = uploaded + key(build, project)
            privateMappingWrite(uploadedFile, json.encodeToString(updated))
            uploaded.add(key(build, project))
        }

        return success
    }

    private fun key(build: MappingBuild, project: String?): String =
        "${credentials.organization}/$project/${build.uuid}/${build.mappingSha256}"

    private fun report(builds: List<MappingBuild>, project: String?, status: String, message: String) {
        current = MappingUploadStatus(
            organization = credentials.organization,
            tokenConfigured = credentials.token.isNotBlank(),
            status = status,
            message = message,
            builds = builds.map { MappingBuildStatus(
                version = it.version,
                uuid = it.uuid,
                uploaded = key(it, project) in uploaded
            ) },
        )
    }

    companion object {
        /** The project ID is the DSN's final path segment, never the organization ID in its hostname. */
        internal fun cloudProject(dsn: String): String? = runCatching {
            val uri = java.net.URI(dsn)
            val host = uri.host.orEmpty()

            val cloud = listOf(".ingest.sentry.io", ".ingest.us.sentry.io", ".ingest.de.sentry.io")
                .any(host::endsWith)

            uri.path.substringAfterLast('/').takeIf {
                cloud && uri.scheme == "https" && it.matches(Regex("[0-9]+"))
            }
        }.getOrNull()
    }
}
