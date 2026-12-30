package br.radio

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.*
import androidx.compose.animation.core.tween
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clipToBounds

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Context.prefs get() = getSharedPreferences("radio", Context.MODE_PRIVATE)

internal const val BLUR_KEY = "blurPercent"
internal val Context.blurPercent get() = prefs.getInt(BLUR_KEY, 30).coerceIn(0, 100)

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Catalog.preload(this)
        val model = androidx.lifecycle.ViewModelProvider(this)[SpotifyModel::class.java]
        setContent { Dashboard(this, model) }
    }

    fun toggleBubble(enabled: Boolean) {
        if (!enabled) {
            stopService(Intent(this, Bubble::class.java))
            return
        }
        if (Settings.canDrawOverlays(this@MainActivity)) {
            startForegroundService(Intent(this@MainActivity, Bubble::class.java))
            moveTaskToBack(true)
        } else try {
            Toast.makeText(this, "Depois de permitir, volte e ative o botão.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this@MainActivity,"Permissão indisponível nesta central",Toast.LENGTH_LONG).show()
        }
    }
}

internal data class Station(
    val name: String,
    val tracks: List<Pair<String,String>>,
    val art: String,
    val logo: ImageBitmap,
    val durationsMs: List<Int>,
    val trackIds: List<String>
) {
    val schedule = RadioSchedule(art, tracks, durationsMs, trackIds)
}

// One immutable catalog per process, shared by the overlay and the selector.
internal object Catalog {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile var ready = emptyList<Station>()
        private set
    private var pending: Deferred<List<Station>>? = null

    @Synchronized
    fun preload(context: Context): Deferred<List<Station>> {
        val app = context.applicationContext
        return pending ?: scope.async { app.catalog().also { ready = it } }.also { pending = it }
    }
}

private fun Context.catalog():List<Station> {
    val data = assets.open("stations.spotify.json").bufferedReader().use {
        org.json.JSONArray(it.readText())
    }
    val options = BitmapFactory.Options().apply { inSampleSize=if (resources.displayMetrics.widthPixels > 1600) 2 else 4 }
    return List(data.length()) { i ->
        val item = data.getJSONObject(i)
        val art = item.getString("art")
        val tracks = item.getJSONArray("tracks")
        val logo = assets.open("Radio_$art.webp").use {
            requireNotNull(BitmapFactory.decodeStream(it,null,if(art=="mudclub") null else options)).apply { prepareToDraw() }.asImageBitmap()
        }
        val rows = List(tracks.length()) { tracks.getJSONObject(it) }
        Station(
            name = item.getString("name"),
            tracks = rows.map { it.getString("title") to it.getString("artist") },
            art = art,
            logo = logo,
            durationsMs = rows.map { it.optInt("duration_ms", 0) },
            trackIds = rows.map { if (it.isNull("trackId")) "" else it.optString("trackId").trim() }
        )
    }
}

internal val backgrounds = mapOf(
    "afrobank_fm" to 0xfff9efe2, "back_country" to 0xffc4b59e,
    "circoloco" to 0xffea171b, "dirty_south_classics" to 0xff373737,
    "gloriana_blues" to 0xfff7cb68, "honey_fm" to 0xff3c332c,
    "kaleidoscope" to 0xff9413ff, "leonida_jazz" to 0xfff5f5f5,
    "stockyard_fm" to 0xffbcf1ff, "symphony_fm" to 0xffeeeeee,
    "the_chamber" to 0xff231f20, "the_wipe" to 0xffe0e0e0,
    "v_rock" to 0xff993039, "vcrr" to 0xff223238,
    "wktt" to 0xff334a92, "worldwide_fm" to 0xffff600c
)

@Composable
private fun Cover(station:Station,modifier:Modifier) {
    val art=station.art
    val fill=when(art) {
        "flash_fm" -> Brush.linearGradient(listOf(Color(0xffff30ad),Color(0xffffc920)))
        "emotion" -> Brush.verticalGradient(listOf(Color(0xfff98a56),Color(0xffce182e)))
        "cocoteo_fm" -> Brush.verticalGradient(listOf(Color(0xffc92286),Color(0xff9b9bec)))
        "la_ola" -> Brush.verticalGradient(listOf(Color(0xffa95ac9),Color(0xff503772)))
        "vice_city_fm" -> Brush.verticalGradient(listOf(Color(0xffa86aae),Color(0xffff54aa)))
        "mudclub" -> Brush.verticalGradient(listOf(Color(0xff8c4416),Color(0xff2d170d)))
        "on_u" -> Brush.horizontalGradient(0f to Color.Red,.33f to Color.Red,.33f to Color.Yellow,
            .67f to Color.Yellow,.67f to Color(0xff139574))
        else -> SolidColor(Color(backgrounds[art] ?: 0xff202127))
    }
    val scale=when(art) {
        "thevault","laperle","on_u" -> 1f
        "mudclub","circoloco" -> .82f
        else -> .95f
    }
    Box(modifier.background(fill),contentAlignment=Alignment.Center) {
        if(art=="stockyard_fm") Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val w=size.width
            for(i in -5..5) for(sign in listOf(-1,1)) {
                val x=i*w/4
                drawLine(Color(0xff49c6ea),androidx.compose.ui.geometry.Offset(x,0f),
                    androidx.compose.ui.geometry.Offset(x+sign*w,w),w*.08f)
            }
        }
        Image(station.logo,station.name,Modifier.fillMaxSize(scale),
            colorFilter=if(art=="circoloco") ColorFilter.tint(Color.Black) else null)
    }
}

class Selector : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        Bubble.selectorVisible(true)
    }

    override fun onStop() {
        Bubble.selectorVisible(false)
        super.onStop()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN,0,0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0)
        }
        else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0,0)
        }
        val spotify = androidx.lifecycle.ViewModelProvider(this)[SpotifyModel::class.java]
        val catalog = Catalog.preload(this)
        setContent {
            val stations by produceState(initialValue = emptyList<Station>()) {
                if (!AppRemoteRadio.enabled) ensureLocalDurations()
                value = catalog.await()
            }
            if (stations.isEmpty()) return@setContent
            val pager = rememberPagerState(
                initialPage = stations.size * 10000 + prefs.getInt("last",2).mod(stations.size)
            ) { stations.size * 20001 }
            val scope = rememberCoroutineScope()
            val index = pager.currentPage.mod(stations.size)
            val current=stations[index]
            val remote = AppRemoteRadio.enabled
            val offline = !remote && remember { localCount > 0 }
            val local = remember(current, offline) { if (offline) LocalProgram(this@Selector, current) else null }
            val schedule = local?.schedule ?: current.schedule
            val timing = SpotifyModel.timing?.takeIf { !offline && it.station === current }
            fun currentSlot() = timing?.at(android.os.SystemClock.elapsedRealtime()) ?: schedule.at()
            val live by key(index, timing, schedule) {
                produceState(currentSlot()) {
                    while (true) {
                        val slot = currentSlot() ?: break
                        if (timing != null && android.os.SystemClock.elapsedRealtime() >= timing.endMs) break
                        value = slot
                        delay(minOf(1000 - slot.positionMs % 1000, slot.durationMs - slot.positionMs).toLong())
                    }
                }
            }
            val playing = LocalRadio.current?.takeIf { offline && it.first == index }?.second
            var preview by remember(index, playing, live?.index) { mutableStateOf<Int?>(null) }
            LaunchedEffect(preview) {
                if (preview != null) {
                    delay(5000)
                    preview = null
                }
            }
            val available = schedule.eligible
            val song = preview ?: playing ?: live?.index ?: 0
            fun browse(step: Int) {
                if (available.isEmpty()) return
                val start = available.indexOf(song)
                preview = available[if (start < 0) 0 else (start + step).mod(available.size)]
            }
            fun goTo(page:Int) {
                scope.launch { pager.animateScrollToPage(page, animationSpec=tween(280)) }
            }
            fun shift(d:Int) = goTo(pager.targetPage + d)
            var closing by remember { mutableStateOf(false) }
            fun selectStation(n: Int) {
                val changed = !prefs.getBoolean("on",false) || prefs.getInt("last",-1) != n
                if (!remote) tune(n,true)
                prefs.edit().putBoolean("on",true).putInt("last",n).apply()

                when {
                    remote -> AppRemoteRadio.tune(stations[n])
                    offline -> SpotifyModel.stopFollowing()
                    else -> spotify.followStation(stations[n], changed)
                }
            }
            val latestSelect by rememberUpdatedState(::selectStation)
            // Opening the selector must not turn a previously disabled radio back on.
            LaunchedEffect(pager) {
                val initialPage = pager.settledPage
                snapshotFlow { pager.settledPage to pager.isScrollInProgress }
                    .drop(1)
                    .collectLatest { (page, moving) ->
                        // A new drag cancels the pending selection before the next page settles.
                        if (moving || closing) return@collectLatest
                        delay(500)
                        if (!closing && !pager.isScrollInProgress && pager.settledPage == page &&
                            (page != initialPage || prefs.getBoolean("on", false))) {
                            latestSelect(page.mod(stations.size))
                        }
                    }
            }
            val openedPage = remember(pager) { pager.settledPage }
            fun close(selection:Boolean? = null) {
                if (closing) return
                closing = true
                if (selection == true) selectStation(index)
                // Keep the settled choice if the user dismisses during the debounce.
                if (selection == null && !pager.isScrollInProgress && pager.settledPage != openedPage) {
                    selectStation(pager.settledPage.mod(stations.size))
                }
                if (selection == false) {
                    SpotifyModel.stopFollowing()
                    if (remote) AppRemoteRadio.stop()
                    tune(index,false)
                    prefs.edit().putBoolean("on",false).putInt("last",index).apply()
                }
            }
            androidx.activity.compose.BackHandler { close() }
            val radius = remember { 64f * blurPercent / 100f }
            val reveal = remember { androidx.compose.animation.core.Animatable(0f) }
            var blur by remember {
                mutableStateOf(Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled)
            }
            if (Build.VERSION.SDK_INT >= 31) {
                DisposableEffect(windowManager) {
                    val listener = java.util.function.Consumer<Boolean> { enabled ->
                        blur = enabled
                        window.setBackgroundBlurRadius(if (enabled) (reveal.value * radius).toInt() else 0)
                    }
                    windowManager.addCrossWindowBlurEnabledListener(listener)
                    onDispose { windowManager.removeCrossWindowBlurEnabledListener(listener) }
                }
            }
            LaunchedEffect(closing) {
                val target = if (closing) 0f else 1f
                val duration = (190 * abs(target - reveal.value)).toInt()
                reveal.animateTo(target, tween(duration, easing=androidx.compose.animation.core.LinearEasing)) {
                    if (Build.VERSION.SDK_INT >= 31 && blur) {
                        window.setBackgroundBlurRadius((value * radius).toInt())
                    }
                }
                if (closing) {
                    finish()
                    if (Build.VERSION.SDK_INT < 34) {
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0,0)
                    }
                }
            }
            // Stagger opacity only. The touch targets stay in place throughout.
            fun Modifier.appear(delay:Float) = graphicsLayer {
                alpha = ((reveal.value - delay) / .65f).coerceIn(0f, 1f)
            }
            val shadow = Shadow(Color.Black, androidx.compose.ui.geometry.Offset(0f, 2f), 5f)
            CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(shadow = shadow)) {
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (!blur) {
                        Box(Modifier.matchParentSize()
                            .graphicsLayer { alpha = reveal.value }
                            .background(Brush.verticalGradient(
                                0f to Color(0x59000000),
                                .32f to Color(0x40000000),
                                .62f to Color.Transparent
                            )))
                    }
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.5f)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClickLabel = "Fechar seletor"
                        ) { close() })
                    val side=minOf(maxWidth*.103f,maxHeight*.32f)
                    val small=maxWidth<800.dp
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=18.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth().appear(0f),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.Center) {
                            @Composable fun action(label:String,click:()->Unit) {
                                Box(Modifier.weight(1f).height(64.dp).clickable(onClick=click),contentAlignment=Alignment.Center) {
                                    Text(label,color=Color.White,fontSize=if(small) 12.sp else 17.sp,fontWeight=FontWeight.Bold)
                                }
                            }
                            action("VOLTAR") { close() }
                            Text("‹",Modifier.clickable { shift(-1) }.padding(9.dp),Color.White,32.sp)
                            val slot = side * 1.11f
                            HorizontalPager(
                                state = pager,
                                modifier = Modifier.width(slot * 5).height(slot),
                                contentPadding = PaddingValues(horizontal = slot * 2),
                                pageSize = PageSize.Fixed(slot),
                                flingBehavior = PagerDefaults.flingBehavior(
                                    state = pager, pagerSnapDistance = PagerSnapDistance.atMost(3)
                                )
                            ) { page ->
                                val station = stations[page.mod(stations.size)]
                                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                                    Cover(station,Modifier.size(side).graphicsLayer {
                                        val distance = abs((pager.currentPage - page) + pager.currentPageOffsetFraction)
                                        val focus = (1f - distance).coerceIn(0f,1f)
                                        scaleX = 1f + focus * .08f
                                        scaleY = scaleX
                                        alpha = 1f - .12f * (1f - focus)
                                    }.then(if(page==pager.currentPage) Modifier.border(3.dp,Color.White) else Modifier)
                                        .clickable {
                                            if(page != pager.currentPage) goTo(page)
                                            else if(!pager.isScrollInProgress) close(true)
                                        })
                                }
                            }
                            Text("›",Modifier.clickable { shift(1) }.padding(9.dp),Color.White,32.sp)
                            action("DESLIGAR") { close(false) }
                        }
                        Row(Modifier.appear(.13f).padding(vertical=14.dp)) {
                            repeat(stations.size) { Box(Modifier.width(side*.08f).height(4.dp)
                                .background(if(it==index) Color.White else Color.DarkGray)) }
                        }
                        Text(current.name.uppercase(),Modifier.appear(.23f),color=Color.White,fontWeight=FontWeight.Black,fontSize=23.sp)
                        val tracks=current.tracks
                        val problem=LocalRadio.issue?.takeIf { offline && it.first==index }?.second
                        if(problem!=null) Text(problem,color=Color.White)
                        if(live != null || playing != null) {
                            Row(Modifier.appear(.35f),verticalAlignment=Alignment.CenterVertically) {
                                Text("‹",Modifier.clickable { browse(-1) }.padding(horizontal=25.dp,vertical=14.dp),Color.White,24.sp)
                                Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.widthIn(max=side*5)) {
                                    Text(tracks[song].first.uppercase(),color=Color.White,fontWeight=FontWeight.Bold)
                                    Text(tracks[song].second.uppercase(), color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = LocalTextStyle.current.copy(shadow = Shadow(
                                            Color.Black, androidx.compose.ui.geometry.Offset(0f, 1f), 2.5f)))
                                    val duration = (local?.durations ?: current.durationsMs)[song]
                                    val suffix = if (duration > 0) " · ${radioTime(duration)}" else ""
                                    val label = when {
                                        preview != null -> "FAIXA ${available.indexOf(song)+1} / ${available.size}$suffix"
                                        offline -> live?.let { "LOCAL · ${radioTime(it.positionMs)} / ${radioTime(it.durationMs)}" }.orEmpty()
                                        SpotifyModel.loadingStation === current -> "carregando...."
                                        else -> live?.let { "${radioTime(it.positionMs)} / ${radioTime(it.durationMs)}" }.orEmpty()
                                    }
                                    Text(label,color=Color.White,fontSize=11.sp)
                                }
                                Text("›",Modifier.clickable { browse(1) }.padding(horizontal=25.dp,vertical=14.dp),Color.White,24.sp)
                            }
                        } else if (problem == null) Text(if (offline) "Nenhuma faixa local nesta estação" else "Sem faixas com trackId",Modifier.appear(.35f),color=Color.LightGray)
                    }
                }
            }
        }
    }
}
