package br.radio

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.ImageView
import kotlin.math.*
import kotlinx.coroutines.*
import androidx.compose.ui.graphics.asAndroidBitmap

class Bubble : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    // Both components run on the main thread in the same process.
    companion object {
        val running = androidx.compose.runtime.mutableStateOf(false)
        private var selectors = 0
        private var visibilityChanged: (() -> Unit)? = null

        fun selectorVisible(visible: Boolean) {
            selectors += if (visible) 1 else -1
            visibilityChanged?.invoke()
        }
    }

    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val button by lazy { ImageView(this) }
    override fun onBind(intent:Intent):IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("radio","Seletor",NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this,"radio").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("ViceWave • Seletor").setContentText("Toque para configurar o botão")
            .setContentIntent(open).build())
        val metrics = resources.displayMetrics
        val size = (60*metrics.density).roundToInt()
        val params = WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("x",metrics.widthPixels-size-20)
            y = prefs.getInt("y",metrics.heightPixels/2-size/2)
        }
        button.scaleType = ImageView.ScaleType.FIT_CENTER
        button.clipToOutline = true
        visibilityChanged = { button.visibility = if (selectors > 0) View.GONE else View.VISIBLE }
        visibilityChanged?.invoke()
        update()
        serviceScope.launch {
            stations = Catalog.preload(applicationContext).await()
            update()
        }
        prefs.registerOnSharedPreferenceChangeListener(this)
        button.setOnClickListener {
            startActivity(Intent(this,Selector::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
        var x0=0f
        var y0=0f
        var left=0
        var top=0
        var dragged=false
        val slop=ViewConfiguration.get(this).scaledTouchSlop
        button.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0=e.rawX; y0=e.rawY; left=params.x; top=params.y; dragged=false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx=e.rawX-x0
                    val dy=e.rawY-y0
                    if(hypot(dx,dy)>slop) dragged=true
                    if(dragged) {
                        params.x=(left+dx).roundToInt().coerceIn(0,max(0,metrics.widthPixels-size))
                        params.y=(top+dy).roundToInt().coerceIn(0,max(0,metrics.heightPixels-size))
                        wm.updateViewLayout(v,params)
                    }
                }
                MotionEvent.ACTION_UP -> if(dragged)
                    prefs.edit().putInt("x",params.x).putInt("y",params.y).apply()
                    else v.performClick()
            }
            true
        }
        try { wm.addView(button,params); running.value = true } catch (_: WindowManager.BadTokenException) { stopSelf() }
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stations = emptyList<Station>()
    private fun update() {
        val station = if (prefs.getBoolean("on",false))
            stations.getOrNull(prefs.getInt("last",2)) else null
        val art = station?.art
        val color = when (art) {
            "flash_fm" -> 0xffff856a
            "emotion" -> 0xffed534c
            "cocoteo_fm","la_ola","vice_city_fm" -> 0xffb675bc
            "mudclub" -> 0xff753813
            "on_u" -> 0xff159575
            else -> backgrounds[art] ?: 0xff101329
        }
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color.toInt())
            setStroke(3,Color.WHITE)
        }
        val inset = (resources.displayMetrics.density * 5).roundToInt()
        button.setPadding(inset,inset,inset,inset)
        button.clearColorFilter()
        if (art == null) {
            button.setImageResource(R.drawable.onda)
            button.contentDescription = "Abrir ViceWave"
        } else {
            button.setImageBitmap(station.logo.asAndroidBitmap())
            if (art == "circoloco") button.setColorFilter(Color.BLACK)
            button.contentDescription = "ViceWave, " + station.name
        }
    }
    override fun onSharedPreferenceChanged(p:SharedPreferences,key:String?) {
        if (key == "on" || key == "last") update()
    }
    override fun onDestroy() {
        running.value = false
        serviceScope.cancel()
        visibilityChanged = null
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        if(button.isAttachedToWindow) wm.removeView(button)
        super.onDestroy()
    }
}
