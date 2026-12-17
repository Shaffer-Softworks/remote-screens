package tech.shaffersoftworks.remotescreens.player.di

import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import okhttp3.OkHttpClient
import tech.shaffersoftworks.remotescreens.player.data.security.AddOnTrust
import tech.shaffersoftworks.remotescreens.player.data.security.PinnedTrustManager
import tech.shaffersoftworks.remotescreens.shared.Protocol
import javax.inject.Singleton
import javax.net.ssl.SSLContext

private const val WEB_SOCKET_PING_INTERVAL_MS = 20_000L
private const val HTTP_REQUEST_TIMEOUT_MS = 15_000L

@InstallIn(SingletonComponent::class)
@Module
class NetworkModule {
    /**
     * The client for the add-on only. Over TLS it trusts nothing but the pinned add-on key, and names the add-on's
     * certificate whatever address it dials. Home Assistant images use their own client ([ImageLoaderModule]).
     */
    @Provides
    @Singleton
    fun provideHttpClient(addOnTrust: AddOnTrust): HttpClient = HttpClient(CIO) {
        engine {
            https {
                serverName = Protocol.TLS_SERVER_NAME
                trustManager = PinnedTrustManager { addOnTrust.currentPin }
            }
        }

        install(HttpTimeout) { requestTimeoutMillis = HTTP_REQUEST_TIMEOUT_MS }
        install(WebSockets) { pingIntervalMillis = WEB_SOCKET_PING_INTERVAL_MS }
    }

    /** Camera video from the add-on, for Media3, with the same pinned key. */
    @Provides
    @Singleton
    @AddOnOkHttp
    fun provideAddOnOkHttpClient(addOnTrust: AddOnTrust): OkHttpClient {
        val trustManager = PinnedTrustManager { addOnTrust.currentPin }
        val sslContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            // The pin is the check; the self-signed certificate does not name the address the tablet dials.
            .hostnameVerifier { _, _ -> true }
            .build()
    }
}

/** The add-on media client for code Hilt does not build, such as Media3 inside a composable. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AddOnMediaEntryPoint {
    @AddOnOkHttp
    fun addOnOkHttpClient(): OkHttpClient
}
