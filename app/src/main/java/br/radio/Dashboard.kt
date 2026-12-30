package br.radio

import android.content.Intent
import android.os.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.random.Random
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType

internal object RadioLog {
    private val main = Handler(Looper.getMainLooper())
    private val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
    val entries = mutableStateListOf<Pair<String,String>>()
    fun add(message: String) {
        val time = Date()
        main.post {
            entries.add(0, format.format(time) to message)
            if (entries.size > 200) entries.removeAt(entries.lastIndex)
        }
    }
}

private val mint = Color(0xff62f5dc)
private val muted = Color(0xffb3bad0)
private val panel = Color(0xff191e35)
private val night = Color(0xff0d1021)
private val corners = RoundedCornerShape(24.dp)

@Composable
internal fun Dashboard(activity: MainActivity, model: SpotifyModel) {
    var count by remember { mutableIntStateOf(activity.localCount) }
    var logs by rememberSaveable { mutableStateOf(false) }
    var proxy by rememberSaveable { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(model.transport.enabled) }
    BackHandler(logs || proxy) { logs = false; proxy = false }
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, onPrimary = night,
        surface = panel, onSurface = Color.White, outline = Color(0xff424966))) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xff171934), night)))
            .safeDrawingPadding().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 1000.dp).fillMaxSize().padding(vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.onda), null, Modifier.size(54.dp))
                    Text("Vice", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text("Wave", color = mint, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    if (logs || proxy) {
                        OutlinedButton(onClick = { logs = false; proxy = false }) {
                            Text("←  Voltar", color = Color.White)
                        }
                    } else {
                        TextButton(onClick = { proxy = true }) {
                            Text(if (enabled) "Proxy • ON" else "Proxy", color = if (enabled) mint else muted)
                        }
                        OutlinedButton(onClick = { logs = true }) { Text("Logs", color = Color.White) }
                    }
                }
                Spacer(Modifier.height(20.dp))
                if (proxy) ProxyScreen(model.transport) {
                    enabled = model.transport.enabled
                    proxy = false
                } else if (logs) LogScreen() else BoxWithConstraints(Modifier.weight(1f)) {
                    val wide = maxWidth >= 780.dp
                    val content = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    if (wide) {
                        Row(content, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            Hero(activity, AppRemoteRadio.enabled || model.connected || count > 0, Modifier.weight(1.12f).height(this@BoxWithConstraints.maxHeight.coerceIn(394.dp, 436.dp)))
                            Controls(activity, model, count, { count = it }, Modifier.weight(1f))
                        }
                    } else {
                        Column(content, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Hero(activity, AppRemoteRadio.enabled || model.connected || count > 0, Modifier.fillMaxWidth().height(270.dp))
                            Controls(activity, model, count, { count = it }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(activity: MainActivity, ready: Boolean, modifier: Modifier) {
    Surface(modifier, shape = corners) {
        Box {
            Skyline()
            Column(Modifier.align(Alignment.BottomStart).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (ready) "Estações de rádio" else "Sua rádio no Spotify",
                    fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                if (ready) {
                    Button(onClick = { activity.startActivity(Intent(activity, Selector::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)) }, Modifier.heightIn(min = 52.dp)) {
                        Text("Abrir seletor    →", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text("Escolha uma pasta de músicas ou conecte o Spotify.", color = muted)
                }
            }
        }
    }
}

@Composable
private fun Controls(activity: MainActivity, model: SpotifyModel, count: Int, onCount: (Int) -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Surface(shape = corners) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Spotify neste Android", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(AppRemoteRadio.status, color = muted)
                val active = AppRemoteRadio.enabled
                Button(onClick = {
                    if (active || AppRemoteRadio.connecting) AppRemoteRadio.disconnect()
                    else AppRemoteRadio.connect(activity)
                }, enabled = !model.busy) {
                    Text(when {
                        active -> "Desativar App Remote"
                        AppRemoteRadio.connecting -> "Cancelar"
                        else -> "Conectar App Remote"
                    })
                }
                if (active) {
                    Text("O App Remote tem prioridade sobre a pasta offline e o Spotify Connect.", color = muted)
                    val scope = rememberCoroutineScope()
                    OutlinedButton(onClick = {
                        scope.launch {
                            val channels = Catalog.preload(activity).await()
                            val n = channels.indexOfFirst { it.name == "The Wipe" }
                            if (n >= 0) {
                                activity.prefs.edit().putInt("last", n).putBoolean("on", true).apply()
                                AppRemoteRadio.tune(channels[n])
                            }
                        }
                    }) { Text("Testar The Wipe") }
                }
            }
        }
        if (!AppRemoteRadio.enabled && !AppRemoteRadio.connecting) {
        Surface(shape = corners) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Spotify", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    val tint = if (model.connected) Color(0xff62e59b) else muted
                    Text(if (model.connected) "●  Conectado" else "Desconectado",
                        Modifier.background(tint.copy(alpha = .10f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp), color = tint, fontSize = 13.sp)
                }
                Text(model.status.ifEmpty { if (model.connected) "Atualize para consultar o dispositivo ativo."
                    else "Entre com a conta que você usa para ouvir música." }, color = muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (model.busy) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        TextButton(onClick = model::cancel) { Text("Cancelar") }
                    } else {
                        Button(onClick = { model.query(activity) }, contentPadding = PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xff39df85), contentColor = night)) {
                            Text(if (model.connected) "Atualizar Spotify" else "Conectar ao Spotify")
                        }
                        if (model.connected) {
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = {
                                activity.toggleBubble(false)
                                model.disconnect()
                            }) { Text("Desconectar", color = muted) }
                        }
                    }
                }
            }
        }
        Surface(shape = corners) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pasta offline", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                LibraryPanel(activity, count, onCount)
            }
        }
        }
        val ready = AppRemoteRadio.enabled || model.connected || count > 0
        if (ready || Build.VERSION.SDK_INT >= 31) Surface(shape = corners) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Seletor", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (ready) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Botão flutuante", Modifier.weight(1f))
                        Switch(Bubble.running.value, onCheckedChange = activity::toggleBubble)
                    }
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    if (ready) HorizontalDivider(color = Color(0xff343953))
                    var strength by remember { mutableIntStateOf(activity.blurPercent) }
                    Row {
                        Text("Desfoque do fundo", Modifier.weight(1f))
                        Text("$strength%", color = mint, fontWeight = FontWeight.Bold)
                    }
                    Slider(strength.toFloat(), { strength = it.toInt() },
                        onValueChangeFinished = { activity.prefs.edit().putInt(BLUR_KEY, strength).apply() },
                        valueRange = 0f..100f, steps = 19)
                }
            }
        }
    }
}

@Composable
private fun LogScreen() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Logs da sessão", Modifier.weight(1f), color = Color.White,
            fontWeight = FontWeight.Bold, fontSize = 22.sp)
        TextButton(onClick = { RadioLog.entries.clear() }, enabled = RadioLog.entries.isNotEmpty()) {
            Text("Limpar")
        }
    }
    if (RadioLog.entries.isEmpty()) Text("As consultas e trocas de estação vão aparecer aqui.", color = muted)
    LazyColumn(Modifier.fillMaxWidth().background(panel, corners), contentPadding = PaddingValues(16.dp)) {
        items(RadioLog.entries) { (time, message) ->
            Column(Modifier.padding(vertical = 10.dp)) {
                Text(time, color = mint, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                Text(message, color = Color.White, fontSize = 15.sp)
            }
            HorizontalDivider(color = Color(0xff343953))
        }
    }
}

@Composable
private fun Skyline() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val random = Random(19)
        drawRect(Brush.verticalGradient(0f to Color(0xff392669), .32f to Color(0xffcd518d),
            .54f to Color(0xffff956c), .55f to Color(0xff36275e), 1f to night))
        repeat(70) {
            drawCircle(Color.White.copy(alpha = random.nextFloat() * .7f), 1.dp.toPx(),
                Offset(w * random.nextFloat(), h * .32f * random.nextFloat()))
        }
        val r = minOf(w * .21f, h * .235f)
        val sun = Offset(w * .66f, h * .36f)
        val glow = Brush.verticalGradient(listOf(Color(0xffffe48a), Color(0xffff6368)), sun.y-r, sun.y+r)
        for (i in 0..13) {
            val y = sun.y + r * (i-7) / 7
            clipRect(0f, y, w, y + r/7 - r * .0038f * i) {
                drawCircle(glow, r, sun)
            }
        }
        for (layer in 0..1) {
            var x = 0f
            while (x < w) {
                val bw = w * (.018f + random.nextFloat() * .055f)
                val top = h * (.52f - random.nextFloat() * (.15f + kotlin.math.abs(x/w-.66f)*.45f) + layer*.09f)
                val ink = if (layer == 0) Color(0xff562657) else Color(0xff1e193e)
                drawRect(ink, Offset(x, top), Size(bw, h*.62f-top))
                if (random.nextBoolean()) drawLine(ink, Offset(x+bw/2, top), Offset(x+bw/2, top-h*.04f), 2f)
                repeat(9) {
                    val y = top + h*.017f*(it+1)
                    if (y < h*.60f && random.nextBoolean())
                        drawLine(Color(0x99ffa984), Offset(x+bw*.2f,y), Offset(x+bw*.7f,y), h*.004f)
                }
                x += bw
            }
        }
        drawRect(Brush.verticalGradient(listOf(Color(0xff352752),night),h*.62f,h), Offset(0f,h*.62f))
        repeat(120) {
            val y = h*(.62f + random.nextFloat()*.34f)
            val x = w*random.nextFloat()
            drawLine(if (kotlin.math.abs(x-sun.x)<w*.14f) Color(0x99ff8492) else Color(0x557c77e5),
                Offset(x,y), Offset(x+w*.09f*random.nextFloat(), y), h*.004f)
        }
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,night), h*.45f, h*.95f))
    }
}

@Composable
private fun ProxyScreen(transport: SpotifyTransport, onSaved: () -> Unit) {
    var host by rememberSaveable { mutableStateOf(transport.address) }
    var enabled by rememberSaveable { mutableStateOf(transport.enabled) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var probe by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val valid = SpotifyTransport.validAddress(host)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = corners, modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Proxy do Spotify", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Switch(enabled, { enabled = it }, enabled = !testing)
                }
                Text("Use o IP do iPhone na rede do CarPlay. A porta do perfil ViceWave é ${SpotifyTransport.PORT}.",
                    color = muted)
                OutlinedTextField(host, {
                    host = it.trim()
                    result = ""
                }, label = { Text("Endereço IPv4 do iPhone") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, enabled = !testing && probe == null, isError = host.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (host.isNotEmpty() && !valid) Text("Informe um IP local, sem porta.", color = MaterialTheme.colorScheme.error)
                OutlinedButton(enabled = !testing, onClick = {
                    if (probe != null) {
                        probe?.cancel()
                        result = ""
                    } else {
                        probe = scope.launch {
                            try {
                                val source = localProbe { url ->
                                    result = "Abra no Safari em até 90 segundos\n$url"
                                }
                                host = source
                                result = "Conexão recebida de $source. Confira o IP e toque em Testar."
                                RadioLog.add(result)
                            } catch (e: java.io.IOException) {
                                result = "Teste inverso · ${e.message}"
                                RadioLog.add(result)
                            } finally { probe = null }
                        }
                    }
                }) { Text(if (probe == null) "Teste inverso" else "Cancelar teste inverso") }
                if (probe == null && result.isEmpty()) Text("O primeiro login abre o navegador e precisa de internet na central. Faça isso antes de conectar o CarPlay.", color = muted)
                if (result.isNotEmpty()) Text(result, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(enabled = valid && !testing && probe == null, onClick = {
                        testing = true
                        result = ""
                        scope.launch {
                            try {
                                result = transport.test(host)
                                RadioLog.add("Proxy · $result")
                            } finally { testing = false }
                        }
                    }) { Text(if (testing) "Testando…" else "Testar") }
                    Button(enabled = !testing && probe == null && (!enabled || valid), onClick = {
                        transport.save(if (valid) host else transport.address, enabled)
                        RadioLog.add(if (enabled) "Proxy do Spotify ativado" else "Proxy do Spotify desativado")
                        onSaved()
                    }) { Text("Salvar") }
                }
            }
        }
    }
}
