package br.radio

import android.content.SharedPreferences
import android.os.SystemClock
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SpotifyTransport(private val prefs: SharedPreferences) {
    companion object {
        const val PORT = 17890
        private val hosts = listOf("api.spotify.com", "accounts.spotify.com")

        fun validAddress(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val ip = parts.map {
                val n = it.toIntOrNull() ?: return false
                if (n !in 0..255 || n.toString() != it) return false
                n
            }
            return ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) ||
                (ip[0] == 192 && ip[1] == 168) || (ip[0] == 169 && ip[1] == 254)
        }
    }

    val address get() = prefs.getString("spotifyProxyHost", "").orEmpty()
    val enabled get() = prefs.getBoolean("spotifyProxyEnabled", false)

    fun save(host: String, useProxy: Boolean) {
        require(!useProxy || validAddress(host))
        prefs.edit().putString("spotifyProxyHost", host)
            .putBoolean("spotifyProxyEnabled", useProxy).apply()
    }

    fun open(path: String): HttpsURLConnection = connect(path, if (enabled) address else null)

    private fun connect(path: String, host: String?): HttpsURLConnection {
        val url = URL(path)
        require(url.protocol == "https" && url.host in hosts && url.port in listOf(-1, 443))
        val connection = if (host == null) url.openConnection() else {
            require(validAddress(host))
            url.openConnection(Proxy(Proxy.Type.HTTP, InetSocketAddress(host, PORT)))
        }
        return (connection as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10000
            readTimeout = 12000
        }
    }

    private fun localNetwork(target: InetSocketAddress): String {
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { net ->
                net.interfaceAddresses.mapNotNull { entry ->
                    val ip = entry.address
                    if (ip is Inet4Address && !ip.isLoopbackAddress)
                        "${net.name} ${ip.hostAddress}/${entry.networkPrefixLength}" else null
                }
            }.joinToString().ifEmpty { "sem IPv4 visível" }
        } catch (_: Exception) { "interfaces indisponíveis" }
        // Consulta a rota local sem transmitir um pacote UDP.
        val source = try {
            DatagramSocket().use {
                it.connect(target)
                it.localAddress.hostAddress
            }
        } catch (_: IOException) { "indisponível" }
        return "Central · $interfaces\nOrigem prevista · $source"
    }

    // Teste manual, apenas no endereço informado, sem credenciais do Spotify.
    suspend fun test(host: String): String = withContext(Dispatchers.IO) {
        require(validAddress(host))
        val target = InetSocketAddress(host, PORT)
        val report = mutableListOf(localNetwork(target))
        var stage = "TCP $host:$PORT"
        var start = SystemClock.elapsedRealtime()
        fun elapsed() = "${SystemClock.elapsedRealtime() - start} ms"
        try {
            Socket().use { socket ->
                socket.connect(target, 5000)
                report.add("$stage · OK em ${elapsed()} via ${socket.localAddress.hostAddress}")
                stage = "Proxy CONNECT"
                start = SystemClock.elapsedRealtime()
                socket.soTimeout = 8000
                val destination = "${hosts.first()}:443"
                val request = "CONNECT $destination HTTP/1.1\r\nHost: $destination\r\n\r\n"
                socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
                val response = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                val line = StringBuilder()
                while (line.length < 256) {
                    val c = response.read()
                    if (c == -1 || c == 10) break
                    line.append(c.toChar())
                }
                val status = Regex("""^HTTP/1\.[01] ([0-9]{3})\b""").find(line)?.groupValues?.get(1)
                report.add("$stage · ${status?.let { "HTTP $it" } ?: "sem resposta HTTP válida"} em ${elapsed()}")
                if (status != "200") return@withContext report.joinToString("\n")
            }
            for (domain in hosts) {
                stage = "HTTPS $domain"
                start = SystemClock.elapsedRealtime()
                val path = if (domain == "api.spotify.com") "/v1/me" else "/"
                val connection = connect("https://$domain$path", host)
                val status = try {
                    connection.useCaches = false
                    connection.connectTimeout = 5000
                    connection.readTimeout = 8000
                    connection.responseCode
                } finally { connection.disconnect() }
                val expected = path == "/v1/me" && status == 401
                val result = if (expected) "OK sem token" else if (status in 200..399) "OK" else "falha"
                report.add("$stage · HTTP $status ($result) em ${elapsed()}")
            }
        } catch (e: IOException) {
            val detail = if (e is SocketTimeoutException) "tempo esgotado" else
                "${e.javaClass.simpleName} · ${e.message.orEmpty().take(150)}"
            report.add("$stage · $detail após ${elapsed()}")
        }
        report.joinToString("\n")
    }
}
