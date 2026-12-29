package br.radio

import android.os.SystemClock
import java.io.IOException
import java.net.*
import java.security.SecureRandom
import kotlinx.coroutines.*

/** Responde a uma única visita do Safari na interface Wi-Fi da central. */
internal suspend fun localProbe(show: (String) -> Unit): String = withContext(Dispatchers.IO) {
    val wifi = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan") }
        .sortedBy { it.name != "wlan0" }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && SpotifyTransport.validAddress(it.hostAddress.orEmpty()) }
        ?: throw IOException("Wi-Fi da central sem endereço IPv4 local.")
    ServerSocket(0, 2, wifi).use { server ->
        val path = "/" + (100000 + SecureRandom().nextInt(900000))
        val url = "http://${wifi.hostAddress}:${server.localPort}$path"
        withContext(Dispatchers.Main) { show(url) }
        server.soTimeout = 400
        val end = SystemClock.elapsedRealtime() + 90000
        while (SystemClock.elapsedRealtime() < end) {
            ensureActive()
            val peer = try { server.accept() } catch (_: SocketTimeoutException) { continue }
            peer.use client@{ socket ->
                val source = socket.inetAddress.hostAddress ?: return@client
                if (!SpotifyTransport.validAddress(source)) return@client
                socket.soTimeout = 1200
                val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                val expected = "GET $path HTTP/"
                val valid = try {
                    expected.all { reader.read() == it.code }
                } catch (_: IOException) { false }
                if (!valid) return@client
                ensureActive()
                try {
                    var tail = 0
                    val deadline = SystemClock.elapsedRealtime() + 1200
                    for (i in 0 until 8192) {
                        val b = reader.read()
                        if (b < 0 || SystemClock.elapsedRealtime() >= deadline) break
                        tail = (tail shl 8) or b
                        if (tail == 0x0d0a0d0a) break
                    }
                } catch (_: IOException) { /* O caminho de teste já foi validado. */ }
                val message = "ViceWave OK. A central recebeu a conexao de $source. Volte ao ViceWave."
                try {
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nCache-Control: no-store\r\n" +
                        "Content-Length: ${message.length}\r\nConnection: close\r\n\r\n$message"
                    socket.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                } catch (_: IOException) {
                    // O pedido já chegou, mesmo se o navegador fechar antes da resposta.
                }
                return@withContext source
            }
        }
        throw IOException("Nenhuma visita recebida em 90 segundos.")
    }
}
