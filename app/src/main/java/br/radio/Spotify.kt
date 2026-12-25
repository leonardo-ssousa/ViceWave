package br.radio

import android.app.Application
import android.os.SystemClock
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.*
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

private const val CLIENT = "b39daab35c5f4ba093117d1838a5207b"
private const val LOOPBACK = "127.0.0.1"
private const val ALIAS = "vicewave.spotify"
private class Problem(val reason: String, val retrySeconds: Int = 0): Exception()
private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
private fun nonce() = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
private fun params(values: Map<String,String>) = values.entries.joinToString("&") {
    it.key + "=" + URLEncoder.encode(it.value,"UTF-8")
}

// Persist only the refresh token. The key never leaves Android Keystore.
private class Vault(app: Application) {
    private val store = app.getSharedPreferences("spotify",0)
    fun exists() = store.contains("session")
    fun clear() = store.edit().clear().apply()
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(ALIAS,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    fun save(token:String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        store.edit().putString("session",encode(cipher.iv + cipher.doFinal(token.toByteArray()))).apply()
    }
    fun read():String {
        val bytes = Base64.getUrlDecoder().decode(store.getString("session",null)!!)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        return String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)
    }
}

private fun request(path:String, bearer:String?=null, form:Map<String,String>?=null):JSONObject {
    val conn = URL(path).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false
        conn.connectTimeout=10000
        conn.readTimeout=12000
        if (bearer!=null) conn.setRequestProperty("Authorization","Bearer $bearer")
        if (form!=null) {
            conn.doOutput=true
            conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(params(form).toByteArray()) }
        }
        when(val status=conn.responseCode) {
            200 -> return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            204 -> return JSONObject()
            400,401 -> throw Problem("Autorização inválida ou expirada. Desconecte e entre novamente.")
            403 -> throw Problem("Acesso negado. Confira a conta autorizada no painel do Spotify.")
            429 -> throw Problem("Limite do Spotify atingido. Aguarde antes de atualizar.", conn.getHeaderFieldInt("Retry-After",30).coerceAtLeast(1))
            else -> throw Problem("Spotify respondeu com HTTP $status. Tente novamente.")
        }
    } finally { conn.disconnect() }
}

private suspend fun ServerSocket.receiveCode(state:String):String {
    soTimeout=500
    while (true) {
        currentCoroutineContext().ensureActive()
        val socket=try { accept() } catch (_:SocketTimeoutException) { continue }
        socket.use {
            it.soTimeout=2000
            val input=it.getInputStream().bufferedReader()
            val line=try { input.readLine() } catch (_:SocketTimeoutException) { null }
            if (line==null || !line.startsWith("GET /callback?")) return@use
            val uri=Uri.parse("http://$LOOPBACK:$localPort"+line.substringAfter("GET ").substringBefore(" "))
            val valid=uri.getQueryParameter("state")==state
            val code=uri.getQueryParameter("code")
            val message=when {
                !valid -> "Solicitação inválida."
                code.isNullOrBlank() -> "Autorização cancelada. Volte ao ViceWave."
                else -> "Resposta recebida. Volte ao ViceWave para conferir a conexão."
            }
            it.getOutputStream().bufferedWriter().use { writer ->
                writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n$message")
            }
            if (valid) return code?.takeIf(String::isNotBlank) ?: throw Problem("Autorização cancelada.")
        }
    }
}

class SpotifyModel(app:Application): AndroidViewModel(app) {
    companion object {
        // A leitura deve sobreviver ao fechamento da Activity do seletor.
        private val radioScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var playback: Job? = null
        internal var loadingStation by mutableStateOf<Station?>(null)
            private set

        internal fun stopFollowing() {
            playback?.cancel()
            playback = null
            loadingStation = null
            timing = null
            comparison = ""
        }

        internal var timing by mutableStateOf<PlaybackTiming?>(null)
            private set
        private var nextRead = 0L
        private var comparison = ""
            set(value) {
                field = value
                if (value.isNotEmpty()) RadioLog.add(value)
            }

        private val refreshLock = Mutex()
        @Volatile private var access:String?=null
        @Volatile private var expires=0L
        // Snapshot da última consulta concluída, compartilhado entre as duas Activities.
        private var activeDevice: Device? = null
    }
    private data class Device(val id: String, val name: String, val type: String) {
        val isIPhone get() = type.equals("Smartphone", true) && name.contains("iPhone", true)
    }

    private fun deviceFrom(d: JSONObject): Device? {
        if (d.isNull("id") || d.optBoolean("is_restricted")) return null
        val id = d.optString("id").takeIf { it.isNotBlank() } ?: return null
        return Device(id, d.optString("name"), d.optString("type"))
    }
    private data class PlaybackSnapshot(val status: String, val device: Device?)
    private val vault=Vault(app)
    private var job:Job?=null
    var connected by mutableStateOf(vault.exists())
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set


    fun cancel() { job?.cancel() }
    fun disconnect() {
        stopFollowing()
        activeDevice=null
        vault.clear()
        access=null
        connected=false
        status=""
    }
    private fun token(fields:Map<String,String>):String {
        val response=request("https://accounts.spotify.com/api/token",form=fields+("client_id" to CLIENT))
        response.optString("refresh_token").takeIf { it.isNotBlank() }?.let(vault::save)
        expires=android.os.SystemClock.elapsedRealtime()+response.getLong("expires_in")*1000-30000
        return response.getString("access_token").also { access=it }
    }

    private suspend fun sessionToken():String = refreshLock.withLock {
        access?.takeIf { android.os.SystemClock.elapsedRealtime()<expires }
            ?: token(mapOf("grant_type" to "refresh_token","refresh_token" to vault.read()))
    }

    fun query(activity:ComponentActivity) {
        if (busy) return
        activeDevice=null
        busy=true
        status=if (connected) "Consultando Spotify…" else "Aguardando autorização no navegador…"
        job=viewModelScope.launch {
            try {
                val bearer=withContext(Dispatchers.IO) {
                    if (vault.exists()) {
                        sessionToken()
                    } else {
                        val verifier=nonce()
                        val state=nonce()
                        val challenge=encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                        // O Android reserva a porta até o retorno do navegador.
                        val (redirect, code) = ServerSocket().use { server ->
                            server.bind(InetSocketAddress(LOOPBACK, 0))
                            val callback = "http://$LOOPBACK:${server.localPort}/callback"
                            val url="https://accounts.spotify.com/authorize?"+params(mapOf(
                                "client_id" to CLIENT,"response_type" to "code","redirect_uri" to callback,
                                "scope" to "user-read-playback-state user-modify-playback-state",
                                "show_dialog" to "false", "state" to state,
                                "code_challenge_method" to "S256","code_challenge" to challenge))
                            withContext(Dispatchers.Main) {
                                activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
                            }
                            callback to withTimeout(300000) { server.receiveCode(state) }
                        }
                        token(mapOf("grant_type" to "authorization_code","code" to code,
                            "redirect_uri" to redirect,"code_verifier" to verifier))
                    }
                }
                connected=true
                val snapshot=withContext(Dispatchers.IO) { playback(bearer) }
                activeDevice=snapshot.device
                RadioLog.add(snapshot.status)
                status=snapshot.device?.let { "Dispositivo ativo · ${it.name}" } ?: "Nenhum dispositivo ativo"
            } catch (e:Exception) {
                status=when(e) {
                    is Problem -> e.reason
                    is TimeoutCancellationException -> "Tempo esgotado. Conecte novamente."
                    is CancellationException -> "Consulta cancelada."
                    is BindException -> "Não foi possível abrir uma porta local para o login."
                    is android.content.ActivityNotFoundException -> "Instale um navegador para entrar no Spotify."
                    is java.io.IOException -> "Falha de conexão. Confira a internet e tente novamente."
                    else -> "Não foi possível consultar o Spotify. Tente reconectar."
                }
                RadioLog.add(status)
            } finally {
                connected=vault.exists()
                busy=false
            }
        }
    }

    internal fun followStation(station: Station, changed: Boolean) {
        if (!changed && playback?.isActive == true) return
        stopFollowing()
        if (activeDevice == null) return

        // A programação continua mesmo depois que o seletor fecha.
        playback = radioScope.launch {
            var scheduleTime = System.currentTimeMillis()
            while (isActive) {
                val slot = station.schedule.at(scheduleTime) ?: break
                val started = SystemClock.elapsedRealtime()
                var clock = PlaybackTiming(station, slot, started)
                timing = clock
                comparison = ""
                val selected = activeDevice
                if (selected != null) {
                    val track = station.trackIds[slot.index]
                    loadingStation = station
                    try {
                        val device = startWithRecovery(selected, track, clock)
                        if (device != null) clock = checkProgress(clock, device.id, track) ?: clock
                        timing = clock
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("ViceWaveSelector", "Falha ao iniciar faixa: ${e.javaClass.simpleName}")
                        RadioLog.add("Falha ao iniciar faixa: ${e.javaClass.simpleName}")
                    } finally {
                        // Uma requisição cancelada pode terminar depois da próxima seleção.
                        if (isActive) loadingStation = null
                    }
                }
                // Preserve a ordem da estação mesmo quando o player inicia em zero.
                delay(clock.endMs - SystemClock.elapsedRealtime())
                scheduleTime += slot.durationMs - slot.positionMs +
                    (SystemClock.elapsedRealtime() - clock.endMs).coerceAtLeast(0L)
            }
        }
    }

    private suspend fun startWithRecovery(selected: Device, track: String, clock: PlaybackTiming): Device? {
        suspend fun start(device: Device, position: Int) = withContext(Dispatchers.IO) {
            val query = params(mapOf("device_id" to device.id))
            onStationChanged("https://api.spotify.com/v1/me/player/play?$query", track, position)
        }
        if (start(selected, clock.slot.positionMs) != 404) return selected

        // O Connect pode renovar o ID ou deixar o aparelho temporariamente inativo.
        // Não redirecione a reprodução para outro aparelho da conta.
        for (wait in listOf(0L, 1000L, 2500L)) {
            delay(wait)
            if (activeDevice !== selected || SystemClock.elapsedRealtime() >= clock.endMs) return null
            val devices = withContext(Dispatchers.IO) {
                val list = request("https://api.spotify.com/v1/me/player/devices", sessionToken())
                    .getJSONArray("devices")
                (0 until list.length()).mapNotNull { deviceFrom(list.getJSONObject(it)) }
            }
            if (activeDevice !== selected) return null
            val found = devices.firstOrNull { it.id == selected.id }
                ?: devices.singleOrNull { selected.name.isNotBlank() && selected.type.isNotBlank() &&
                    it.name == selected.name && it.type == selected.type }
                ?: continue
            val now = SystemClock.elapsedRealtime()
            if (now >= clock.endMs) return null
            activeDevice = found
            Log.d("ViceWaveSelectorReq", "404: dispositivo localizado, repetindo play uma vez")
            RadioLog.add("404: dispositivo localizado, repetindo play uma vez")
            if (start(found, clock.at(now).positionMs) != 404) return found
            break
        }
        comparison = "Dispositivo indisponível. Abra o Spotify no aparelho e atualize a conexão."
        Log.w("ViceWaveSelectorReq", comparison)
        return null
    }

    internal suspend fun onStationChanged(uri: String, track: String, position_ms: Int): Int {
        require(position_ms >= 0)

        val accessToken = sessionToken()
        val body = JSONObject().apply {
            put("uris", JSONArray().apply{
                put("spotify:track:${track}")
            })
            put("position_ms", position_ms)
        }
        Log.d("[body] - ViceWaveSelector", body.toString())

        val connection = URL(uri)
            .openConnection() as HttpsURLConnection

        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 12000
            connection.requestMethod = "PUT"
            connection.setRequestProperty(
                "Authorization", "Bearer $accessToken"
            )
            connection.setRequestProperty(
                "Content-Type", "application/json"
            )
            connection.doOutput = true

            connection.outputStream.use {
                it.write(body.toString().toByteArray())
            }

            val status = connection.responseCode
            Log.d("ViceWaveSelectorReq", "HTTP $status")
            RadioLog.add("Play · HTTP $status")
            if (status != 404 && status !in 200..299) throw java.io.IOException("HTTP $status")
            return status
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun seekCurrentTrack(device: String, initial: PlaybackTiming, duration: Long) =
        withContext(Dispatchers.IO) {
            val bearer = sessionToken()
            ensureActive()
            val target = initial.slot.positionMs + (SystemClock.elapsedRealtime() - initial.sampledAt)
            if (target <= 0 || target + 2000 >= duration) return@withContext false
            val query = params(mapOf("device_id" to device, "position_ms" to target.toString()))
            val connection = URL("https://api.spotify.com/v1/me/player/seek?$query")
                .openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 10000
                connection.readTimeout = 12000
                connection.requestMethod = "PUT"
                connection.setRequestProperty("Authorization", "Bearer $bearer")
                connection.setFixedLengthStreamingMode(0)
                connection.doOutput = true
                connection.outputStream.close()
                val status = connection.responseCode
                Log.d("ViceWaveCompare", "seek_ms=$target HTTP $status")
                RadioLog.add("seek_ms=$target HTTP $status")
                if (status == 429) throw Problem("Limite do Spotify atingido.",
                    connection.getHeaderFieldInt("Retry-After", 30).coerceAtLeast(1))
                status in 200..299
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun checkProgress(initial: PlaybackTiming, device: String, track: String): PlaybackTiming? {
        val station = initial.station.name
        var confirmed: PlaybackTiming? = null
        comparison = "$station · aguardando leitura do Spotify…"
        try {
            val target = activeDevice
            val immediateSeek = if (target?.id == device && target.isIPhone &&
                initial.slot.positionMs > 0 && SystemClock.elapsedRealtime() >= nextRead) {
                try {
                    Log.d("ViceWaveCompare", "iPhone: seek imediato após play")
                    RadioLog.add("iPhone: seek imediato após play")
                    seekCurrentTrack(device, initial, initial.slot.durationMs.toLong())
                } catch (e: java.io.IOException) {
                    Log.w("ViceWaveCompare", "Falha no seek imediato, verificando progresso")
                    false
                }
            } else false

            // O Spotify Connect pode ainda informar a faixa anterior logo após o PUT.
            var attempts = 0
            while (attempts < 2) {
                val wait = when {
                    attempts++ > 0 -> 200L
                    confirmed != null || immediateSeek -> 700L
                    else -> 50L
                }
                if (SystemClock.elapsedRealtime() < nextRead) {
                    comparison = "$station · consulta suspensa pelo limite do Spotify"
                    return null
                }
                delay(wait)
                val (state, sampledAt) = withContext(Dispatchers.IO) {
                    val bearer = sessionToken()
                    val before = SystemClock.elapsedRealtime()
                    val result = request("https://api.spotify.com/v1/me/player", bearer)
                    result to (before + (SystemClock.elapsedRealtime() - before) / 2)
                }
                val item = state.optJSONObject("item")
                val progress = state.optLong("progress_ms", -1)
                val duration = item?.optLong("duration_ms", -1) ?: -1L
                val sameDevice = state.optJSONObject("device")?.optString("id") == device
                val sameTrack = item?.optString("id") == track
                val playing = state.optBoolean("is_playing")
                val report = compareProgress(initial.slot.positionMs, sampledAt - initial.sampledAt,
                    progress, duration, sameDevice, sameTrack, playing)
                comparison = "$station · $report"
                Log.d("ViceWaveCompare", comparison)
                if (sameDevice && sameTrack && playing && progress in 0L until duration &&
                    duration <= Int.MAX_VALUE) {
                    val measured = PlaybackTiming(initial.station, initial.slot.copy(
                        positionMs = progress.toInt(), durationMs = duration.toInt()), sampledAt)
                    val blocked = state.optJSONObject("actions")?.optJSONObject("disallows")
                        ?.optBoolean("seeking") == true
                    val elapsed = sampledAt - initial.sampledAt
                    if (confirmed == null && !blocked && activeDevice?.id == device &&
                        startedAtZero(initial.slot.positionMs, elapsed, progress, duration)) {
                        confirmed = measured
                        if (seekCurrentTrack(device, initial, duration)) {
                            attempts = 0
                            continue
                        }
                    }
                    // O Connect pode ainda retornar a posição anterior ao ajuste.
                    if (confirmed != null && attempts < 2 &&
                        startedAtZero(initial.slot.positionMs, elapsed, progress, duration)) continue
                    return measured
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Problem) {
            if (e.retrySeconds > 0) nextRead = SystemClock.elapsedRealtime() + e.retrySeconds * 1000L
            comparison = "$station · ${e.reason}"
        } catch (_: Exception) {
            comparison = "$station · falha na consulta do progresso"
        }
        return confirmed
    }

    private fun playback(bearer:String): PlaybackSnapshot {
        val endpoint="https://api.spotify.com/v1/me/player"
        val devices=request("$endpoint/devices",bearer).getJSONArray("devices")
        val lines=mutableListOf<String>()
        var active: Device? = null
        for (i in 0 until devices.length()) {
            val d=devices.getJSONObject(i)
            if (d.optBoolean("is_active")) active = deviceFrom(d)
            val control=if(d.optBoolean("is_restricted") || d.isNull("id")) "restrito" else "controle disponível"
            lines.add(d.getString("name")+" · "+control+if(d.optBoolean("is_active")) " · ativo" else "")
        }
        if (lines.isEmpty()) lines.add("Abra o Spotify no iPhone com a mesma conta e toque em Atualizar.")
        val now=request(endpoint,bearer)
        val progress = now.optLong("progress_ms", -1L)
        if ((getApplication<Application>().applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            val itemId = now.optJSONObject("item")?.optString("id").orEmpty()
            val trackKey = itemId.takeIf { it.isNotBlank() }?.hashCode()
            Log.d("ViceWaveProgress", "progress_ms=$progress playing=${now.optBoolean("is_playing")} key=$trackKey")
        }
        if (progress >= 0) {
            val seconds = progress / 1000
            lines.add("Posição no Spotify · ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')} ($progress ms)")
        } else {
            lines.add("Posição no Spotify indisponível")
        }
        now.optJSONObject("item")?.let { item ->
            val artists=item.optJSONArray("artists")
            val names=(0 until (artists?.length() ?: 0)).joinToString { artists!!.getJSONObject(it).getString("name") }
            lines.add((if(now.optBoolean("is_playing")) "Tocando" else "Em pausa")+" · "+item.optString("name")+" "+names)
        }
        return PlaybackSnapshot(lines.joinToString("\n"),active)
    }
}

internal data class PlaybackTiming(
    val station: Station, val slot: RadioSchedule.Slot, val sampledAt: Long
) {
    val endMs = sampledAt + slot.durationMs - slot.positionMs

    fun at(now: Long) = slot.copy(positionMs =
        (slot.positionMs + now - sampledAt).coerceIn(0L, slot.durationMs - 1L).toInt())
}
