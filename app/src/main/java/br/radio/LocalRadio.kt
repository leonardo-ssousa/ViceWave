package br.radio

import android.content.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

private val punctuation = Regex("[^\\p{L}\\p{N}]+")
private val marks = Regex("\\p{M}+")
private fun normalized(value:String) = Normalizer.normalize(value,Normalizer.Form.NFD)
    .replace(marks,"").lowercase(Locale.ROOT).replace(punctuation," ").trim()
private fun Pair<String,String>.key() = normalized(second)+"|"+normalized(first)

private const val TREE = "localFolder"
private const val INDEX = "localFiles"
private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION

private fun Context.scan(root:Uri, stations:List<Station>):JSONObject {
    val tracks = stations.flatMap { it.tracks }.distinct()
    val keys = tracks.map { it.key() }.toSet()
    val names = tracks.flatMap { track ->
        val (title,artist)=track
        listOf(normalized("$artist $title") to track.key(), normalized("$title $artist") to track.key())
    }.groupBy({it.first},{it.second}).mapValues { it.value.distinct().singleOrNull() }
    val result=JSONObject()
    val dirs=ArrayDeque<String>()
    dirs.add(DocumentsContract.getTreeDocumentId(root))
    val visited=mutableSetOf<String>()
    val fields=arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    while(dirs.isNotEmpty()) {
        val dir=dirs.removeFirst()
        if (!visited.add(dir)) continue
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(root,dir)
        checkNotNull(contentResolver.query(children,fields,null,null,null)).use { cursor ->
            while(cursor.moveToNext()) {
                val id=cursor.getString(0)
                val name=cursor.getString(1).orEmpty()
                val type=cursor.getString(2).orEmpty()
                if(type==Document.MIME_TYPE_DIR) { dirs.add(id); continue }
                if(!type.startsWith("audio/") && name.substringAfterLast('.').lowercase() !in
                    setOf("mp3","m4a","ogg","flac","wav","opus","aac")) continue
                val uri=DocumentsContract.buildDocumentUriUsingTree(root,id)
                val fileKey=names[normalized(name.substringBeforeLast('.'))]
                val tagKey=if(fileKey==null) runCatching {
                    val reader=MediaMetadataRetriever()
                    try {
                        reader.setDataSource(this,uri)
                        val title=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
                        val artist=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
                        (title to artist).key()
                    } finally { reader.release() }
                }.getOrNull() else null
                val key=fileKey ?: tagKey ?: continue
                if(key in keys && !result.has(key)) result.put(key,uri.toString())
            }
        }
    }
    return result
}

private fun Context.releaseFolder(uri:Uri) {
    runCatching { contentResolver.releasePersistableUriPermission(uri,READ) }
}

@Composable
internal fun LibraryPanel(context:Context) {
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(JSONObject(context.prefs.getString(INDEX,"{}")!!).length()) }
    var message by remember { mutableStateOf("") }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri==null) return@rememberLauncherForActivityResult
        busy=true
        val old=context.prefs.getString(TREE,null)?.let(Uri::parse)
        scope.launch {
            try {
                val files=withContext(Dispatchers.IO) {
                    context.contentResolver.takePersistableUriPermission(uri,READ)
                    context.scan(uri,Catalog.preload(context).await())
                }
                if(files.length()==0) {
                    if(uri!=old) context.releaseFolder(uri)
                    message="Nenhuma correspondência. Use Artista - Título.mp3 ou preencha as tags."
                } else {
                    context.stopService(Intent(context,LocalRadio::class.java))
                    context.prefs.edit().putString(TREE,uri.toString()).putString(INDEX,files.toString()).apply()
                    if(old!=null && old!=uri) context.releaseFolder(old)
                    count=files.length()
                    message=""
                }
            } catch (e:Exception) {
                if(uri!=old) context.releaseFolder(uri)
                if(e is CancellationException) throw e
                message="Não foi possível ler a pasta. Confira a permissão e o armazenamento."
            } finally { busy=false }
        }
    }
    Row {
        Button(enabled=!busy,onClick={
            try { picker.launch(null) } catch (_: ActivityNotFoundException) {
                message="Seletor de pastas indisponível nesta central."
            }
        }) { Text(if(busy) "Buscando músicas…" else if(count>0) "Atualizar pasta · $count faixas" else "Escolher pasta de músicas") }
        if(count>0) TextButton(enabled=!busy,onClick={
            context.stopService(Intent(context,LocalRadio::class.java))
            context.prefs.getString(TREE,null)?.let { context.releaseFolder(Uri.parse(it)) }
            context.prefs.edit().remove(TREE).remove(INDEX).apply()
            count=0
            message=""
        }) { Text("Desvincular",color=Color.White) }
    }
    if(message.isNotEmpty()) Text(message,color=Color.White)
    Text("Áudio local no Android • Spotify somente para consulta",color=Color.LightGray)
}

internal fun Context.tune(index:Int, enabled:Boolean) {
    val intent=Intent(this,LocalRadio::class.java)
    if(!enabled) stopService(intent)
    else if(prefs.contains(INDEX)) startService(intent.putExtra("station",index))
}

class LocalRadio:MediaSessionService() {
    companion object {
        var current by mutableStateOf<Pair<Int,Int>?>(null)
            private set
        var issue by mutableStateOf<Pair<Int,String>?>(null)
            private set
    }
    private lateinit var session:MediaSession
    private lateinit var player:ExoPlayer
    private var station=-1
    override fun onCreate() {
        super.onCreate()
        player=ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT,true)
            setHandleAudioBecomingNoisy(true)
            repeatMode=Player.REPEAT_MODE_ALL
            addListener(object:Player.Listener {
                override fun onMediaItemTransition(item:MediaItem?,reason:Int) {
                    current=item?.mediaId?.toIntOrNull()?.let { station to it }
                }
                override fun onPlayerError(error:PlaybackException) {
                    issue=station to "Arquivo indisponível. Atualize a pasta."
                    stopSelf()
                }
            })
        }
        session=MediaSession.Builder(this,player).build()
    }
    override fun onGetSession(info:MediaSession.ControllerInfo)=session
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.hasExtra("station")!=true) return super.onStartCommand(intent,flags,startId)
        val index=intent.getIntExtra("station",-1)
        if(index==station && player.mediaItemCount>0) {
            player.play()
            return START_NOT_STICKY
        }
        station=index
        val files=JSONObject(prefs.getString(INDEX,"{}")!!)
        val queue=Catalog.ready.getOrNull(index)?.tracks.orEmpty().mapIndexedNotNull { i,track ->
            val uri=files.optString(track.key())
            if(!uri.startsWith("content://")) return@mapIndexedNotNull null
            MediaItem.Builder().setUri(uri).setMediaId(i.toString())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.first).setArtist(track.second).build()).build()
        }.shuffled()
        player.stop()
        player.clearMediaItems()
        if(queue.isEmpty()) {
            issue=index to "Nenhuma faixa local nesta estação"
            stopSelf()
        } else {
            issue=null
            player.setMediaItems(queue)
            player.prepare()
            player.play()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        current=null
        player.release()
        session.release()
        super.onDestroy()
    }
}
