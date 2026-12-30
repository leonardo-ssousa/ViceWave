package br.radio

import android.app.Activity

import android.content.Intent
import androidx.compose.runtime.*
import com.spotify.android.appremote.api.*
import com.spotify.protocol.client.CallResult

import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException


private suspend fun <T> CallResult<T>.result(): T = withTimeout(8000) {
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        setResultCallback { if (continuation.isActive) continuation.resume(it) }
        setErrorCallback { if (continuation.isActive) continuation.resumeWithException(it) }
    }
}

// Application lifetime: closing the translucent selector must not stop the station.
internal object AppRemoteRadio {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var connection: SpotifyAppRemote? = null
    private var playback: Job? = null
    private var request = 0
    var enabled by mutableStateOf(false)
        private set
    var connecting by mutableStateOf(false)
        private set
    var status by mutableStateOf("Controla o Spotify instalado neste Android. Autorize primeiro com internet.")
        private set

    private fun report(message: String) {
        status = message
        RadioLog.add("App Remote · $message")
    }

    fun connect(activity: Activity) {
        if (connecting) return
        if (!SpotifyAppRemote.isSpotifyInstalled(activity)) {
            report("Spotify ausente. Instale o Spotify neste Android e entre na conta Premium.")
            return
        }
        val app = activity.applicationContext
        val token = ++request
        connecting = true
        report("Aguardando autorização do Spotify…")
        val params = ConnectionParams.Builder(CLIENT)
            .setRedirectUri("http://127.0.0.1/callback")
            .showAuthView(true).build()
        val listener = object : Connector.ConnectionListener {
            override fun onConnected(remote: SpotifyAppRemote) {
                scope.launch {
                    if (token != request) {
                        SpotifyAppRemote.disconnect(remote)
                        return@launch
                    }
                    connecting = false
                    SpotifyModel.stopFollowing()
                    app.stopService(Intent(app, LocalRadio::class.java))
                    connection = remote
                    enabled = true
                    report("Conectado. Selecione uma rádio com faixas baixadas neste Android.")
                }
            }
            override fun onFailure(error: Throwable) {
                scope.launch {
                    if (token != request) return@launch
                    connecting = false
                    report("Falha: ${error.javaClass.simpleName}. Confira o cadastro Android e autorize online.")
                }
            }
        }
        try {
            SpotifyAppRemote.connect(activity, params, listener)
        } catch (e: Exception) { listener.onFailure(e) }
    }

    fun stop() {
        val active = playback != null
        playback?.cancel()
        playback = null
        if (active) connection?.takeIf { it.isConnected }?.playerApi?.pause()
        if (enabled) report("Rádio desligada.")
    }

    fun disconnect() {
        request++
        connecting = false
        stop()
        connection?.let { SpotifyAppRemote.disconnect(it) }
        connection = null
        enabled = false
        report("App Remote desativado.")
    }

    fun tune(station: Station) {
        playback?.cancel()
        val remote = connection
        if (remote == null || !remote.isConnected) {
            report("Conexão perdida. Desative e reconecte o App Remote.")
            return
        }
        if (station.schedule.eligible.isEmpty()) {
            stop()
            report("Sem faixas do Spotify nesta estação.")
            return
        }
        playback = scope.launch {
            try {
                val api = remote.playerApi
                val player = object : RemotePlayer {
                    override suspend fun play(uri: String) { api.play(uri).result() }
                    override suspend fun seek(ms: Long) { api.seekTo(ms).result() }
                    override suspend fun sample(): RemoteSample {
                        val state = api.playerState.result()
                        return RemoteSample(state.track?.uri, state.playbackPosition, state.isPaused)
                    }
                }
                while (isActive) {
                    val slot = station.schedule.at() ?: break
                    val uri = "spotify:track:" + station.trackIds[slot.index]
                    val title = station.tracks[slot.index].first
                    report("Sintonizando ${station.name} · $title")
                    val result = syncRemote(player, uri, slot, { station.schedule.at() }) ?: continue
                    val expected = result.expected
                    val verdict = if (result.synced) "Sincronizado" else "Fora de sincronia"
                    report("$verdict · $title · esperado ${radioTime(expected.positionMs)} · Spotify ${radioTime(result.actualMs.toInt())} · desvio ${result.deltaMs} ms")
                    delay((expected.durationMs - expected.positionMs).toLong())
                }
            } catch (e: Exception) {
                if (!isActive) return@launch
                val reason = if (e is IllegalStateException) e.message else e.javaClass.simpleName
                report("Falha na reprodução: $reason. Confira o download e o dispositivo ativo no Spotify.")
            }
        }
    }
}
