package studio.hikari.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*

internal val ink=Color(0xff151917)
internal val paper=Color(0xfffff9ee)
internal val amber=Color(0xffffb960)

class MainActivity : ComponentActivity() {
    private var volume:(()->Unit)?=null
    private var allowed by mutableStateOf(false)
    private var foreground by mutableStateOf(false)
    override fun onResume() {
        super.onResume()
        allowed=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        foreground=true
    }
    override fun onPause() { foreground=false; super.onPause() }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle=androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle=androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme=darkColorScheme(primary=amber,background=ink,surface=ink,onSurface=paper)) {
                Box(Modifier.fillMaxSize().background(ink).windowInsetsPadding(WindowInsets.safeDrawing),contentAlignment=Alignment.Center) {
                    if(allowed) CameraScreen() else Permission()
                }
            }
        }
    }
    private fun volumeKey(code:Int) = volume!=null && (code==KeyEvent.KEYCODE_VOLUME_UP || code==KeyEvent.KEYCODE_VOLUME_DOWN)
    override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
        if(!volumeKey(keyCode)) return super.onKeyDown(keyCode,event)
        if(event.repeatCount==0) volume?.invoke()
        return true
    }
    override fun onKeyUp(keyCode:Int,event:KeyEvent) = volumeKey(keyCode) || super.onKeyUp(keyCode,event)
    @Composable private fun Permission() {
        var asked by remember { mutableStateOf(false) }
        val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed=it; asked=true }
        LaunchedEffect(Unit) { request.launch(Manifest.permission.CAMERA) }
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(18.dp)) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.ic_camera),null,Modifier.size(88.dp).clip(RoundedCornerShape(25.dp)))
            Text("晴卷",fontSize=30.sp,letterSpacing=4.sp,color=paper)
            Text("打开相机，拍下今天的光。",color=paper.copy(.68f))
            if (asked) {
                val canAsk=shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                Button(onClick={ if(canAsk) request.launch(Manifest.permission.CAMERA) else
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }) {
                    Text(if(canAsk) "允许使用相机" else "去设置开启相机权限")
                }
            }
        }
    }
    @Composable private fun CameraScreen() {
        val prefs=remember { getSharedPreferences("camera",MODE_PRIVATE) }
        val photos=remember { PhotoStore.get(this) }
        var front by remember { mutableStateOf(false) }
        var retry by remember { mutableIntStateOf(0) }
        val config=LocalConfiguration.current
        val rotation=displayRotation(foreground)
        var backZoom by remember { mutableFloatStateOf(1f) }
        var frontZoom by remember { mutableFloatStateOf(1f) }
        val lens=remember(front,retry) {
            val isFront=front
            Lens(this,isFront,rotation,photos,if(isFront) frontZoom else backZoom) { confirmed ->
                if(isFront) frontZoom=confirmed else backZoom=confirmed
            }
        }
        // A shot owns its orientation until CameraX returns its JPEG.
        LaunchedEffect(lens,rotation,lens.shooting) {
            if (!lens.shooting) lens.rotateTo(rotation)
        }
        var beauty by remember { mutableStateOf(prefs.getBoolean("beauty",true)) }
        var timer by remember { mutableStateOf(false) }
        var countdown by remember(lens) { mutableIntStateOf(0) }
        var settings by remember { mutableStateOf(false) }
        var picking by remember { mutableStateOf(false) }
        var stock by remember { mutableStateOf(FilmStock.fromId(prefs.getString("film",null))) }
        var grain by remember { mutableStateOf(prefs.getBoolean("grain",true)) }
        val look=remember(stock,grain) { FilmLook(stock,grain) }
        val changeGrain:(Boolean)->Unit={ enabled ->
            grain=enabled
            prefs.edit().putBoolean("grain",enabled).apply()
        }
        var exposureOpen by remember(lens) { mutableStateOf(false) }
        fun dismissMenus() { settings=false; picking=false; exposureOpen=false }
        val saved by photos.recent.collectAsState()
        val busy by photos.processing.collectAsState()
        val error by photos.error.collectAsState()
        var albumOpen by remember { mutableStateOf(false) }
        var updateOpen by remember { mutableStateOf(false) }
        val updateAvailable=updatePanel(foreground,updateOpen,busy>0) { updateOpen=false }
        LaunchedEffect(foreground,albumOpen) {
            if (foreground && !albumOpen) photos.refreshCover()
        }
        var blink by remember { mutableStateOf(false) }
        val scope=rememberCoroutineScope()
        val canShoot=lens.view.visibleLook.value==look && lens.rotation==rotation && !lens.exposure.applying &&
            lens.ready && !lens.failed && !lens.shooting && !lens.changing && busy<2 && foreground && !albumOpen && !updateOpen
        fun snap() {
            if(!canShoot) return
            lens.view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            lens.take(beauty,look)
            scope.launch { blink=true; delay(86);blink=false }
        }
        val shutter:()->Unit={
            if(countdown>0) countdown=0
            else if(canShoot) { dismissMenus(); if(timer) countdown=3 else snap() }
        }
        LaunchedEffect(countdown,foreground) {
            if(!foreground) countdown=0
            else if(countdown>0) {
                delay(1000)
                countdown--
                if(countdown==0) { timer=false; snap() }
            }
        }
        SideEffect { volume=if(!albumOpen && !updateOpen) shutter else null; lens.view.look=look; lens.view.beauty=beauty; lens.view.streaming=!albumOpen && foreground }
        DisposableEffect(lens) {
            lens.bind()
            onDispose { volume=null; lens.close() }
        }
        DisposableEffect(lens,foreground,albumOpen) {
            if (foreground && !albumOpen) {
                lens.view.onResume()
                lens.resumePreview()
            } else {
                lens.suspendPreview()
                lens.view.onPause()
            }
            onDispose { }
        }
        BackHandler(picking || settings || exposureOpen || countdown>0) { dismissMenus(); countdown=0 }
        val landscape=config.screenWidthDp>config.screenHeightDp
        val lock=lens.shooting || countdown>0
        val top:@Composable ()->Unit={
            TopBar(lens,settings,timer,landscape,updateAvailable,{exposureOpen=false; picking=false; settings=!settings},!lock,
                stock,picking,{exposureOpen=false; settings=false; picking=!picking})
        }
        val controls:@Composable ()->Unit={
            Controls(saved,busy,canShoot,lock,landscape,countdown>0,shutter,
                {albumOpen=true;dismissMenus()},{front=!front; dismissMenus()})
        }
        val finder:@Composable ()->Unit={
            Box(Modifier.aspectRatio(if(landscape) 4/3f else 3/4f).background(Color.Black),contentAlignment=Alignment.Center) {
                Finder(lens,blink,countdown,{retry++},{dismissMenus()})
                if (!picking && !settings && lens.ready && !lens.failed && !lock) {
                    ExposurePanel(lens.exposure, exposureOpen, {exposureOpen=!exposureOpen},
                        Modifier.align(Alignment.TopEnd).padding(10.dp))
                }
                error?.let { text -> Text(text,Modifier.align(Alignment.BottomCenter).padding(bottom=115.dp)
                    .background(ink,CircleShape).clickable { photos.retry() }.padding(horizontal=18.dp,vertical=12.dp),color=paper) }
                if (picking) {
                    FilmPicker(stock,grain,changeGrain,close={ picking=false }) { next ->
                        if (stock==next) picking=false
                        else {
                            stock=next
                            prefs.edit().putString("film",next.id).apply()
                        }
                    }
                }
                if(settings) {
                    Options(beauty,timer,grain,updateAvailable,{ dismissMenus(); updateOpen=true },changeGrain,{
                        beauty=!beauty
                        prefs.edit().putBoolean("beauty",beauty).apply()
                    },{ timer=!timer },{settings=false})
                }
            }
        }
        // Keep the GLSurfaceView at one composition position while the bars move.
        val cameraLayer=if (albumOpen) Modifier.clearAndSetSemantics { } else Modifier
        Box(cameraLayer.fillMaxSize(),contentAlignment=Alignment.Center) {
            val frame = if (landscape) Modifier.padding(start=72.dp,end=122.dp)
                        else Modifier.padding(top=68.dp,bottom=132.dp)
            Box(frame.fillMaxSize(),contentAlignment=Alignment.Center) { finder() }
            Box(if(landscape) Modifier.align(Alignment.CenterStart).width(72.dp).fillMaxHeight()
                else Modifier.align(Alignment.TopCenter).height(68.dp).fillMaxWidth()) { top() }
            Box(if(landscape) Modifier.align(Alignment.CenterEnd).width(122.dp).fillMaxHeight()
                else Modifier.align(Alignment.BottomCenter).height(132.dp).fillMaxWidth()) { controls() }
        }
        if (albumOpen) AlbumScreen(photos,foreground) { albumOpen=false }
    }
}

@Composable private fun Finder(lens:Lens, blink:Boolean,countdown:Int,retry:()->Unit,close:()->Unit) {
    var point by remember(lens) { mutableStateOf<Offset?>(null) }
    LaunchedEffect(point) { delay(1150); point=null }
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        key(lens) { AndroidView(factory={lens.view},modifier=Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().pointerInput(lens,countdown) {
            detectTransformGestures { _,_,z,_ -> if(z!=1f && countdown==0 && !lens.shooting) lens.zoomTo(lens.zoom*z) }
        }.pointerInput(lens) {
            detectTapGestures { p -> close(); point=p; lens.focus(p.x/size.width,p.y/size.height) }
        })
        point?.let { pos -> Canvas(Modifier.fillMaxSize()) {
            drawCircle(amber,31.dp.toPx(),pos,style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        } }
        if(lens.failed) Button(onClick=retry) { Text("无法打开相机，点此重试") }
        else if(!lens.ready) CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
        else {
            val closest=lens.stops.minBy { kotlin.math.abs(it-lens.zoom) }
            val status = when {
                lens.changing -> "切换中"
                lens.front -> null
                else -> lens.optic
            }
            status?.let {
                Text(it, Modifier.align(Alignment.BottomCenter).padding(bottom=70.dp)
                    .background(Color(0xa0151916),CircleShape).padding(horizontal=12.dp,vertical=4.dp),
                    fontSize=12.sp,color=paper)
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom=16.dp).clip(CircleShape)
                .background(Color(0xad151916)).padding(horizontal=3.dp)) {
                lens.stops.forEach { stop ->
                    val selected=stop==closest
                    val value=if(selected) lens.zoom else stop
                    val text=zoomTitle(value)
                    Box(Modifier.height(48.dp).width(if(text.length>4) 62.dp else 48.dp).clip(CircleShape)
                        .clickable(enabled=!lens.shooting && countdown==0) { lens.zoomTo(stop) }
                        .padding(4.dp).background(if(selected) paper.copy(.13f) else Color.Transparent,CircleShape),
                        contentAlignment=Alignment.Center) {
                        Text(text,color=if(selected) amber else paper,fontWeight=FontWeight.Medium,fontSize=14.sp,maxLines=1)
                    }
                }
            }
        }
        if(countdown>0) Text("$countdown",color=paper,fontSize=88.sp,fontWeight=FontWeight.Light)
        if(blink) Box(Modifier.fillMaxSize().background(paper.copy(.44f)))
    }
}


/** A 180-degree turn does not change the screen size, so Configuration alone misses it. */
@Composable private fun displayRotation(foreground:Boolean):Int {
    val view=LocalView.current
    var rotation by remember(view) { mutableIntStateOf(view.display?.rotation ?: 0) }
    DisposableEffect(view,foreground) {
        val displays=view.context.getSystemService(DisplayManager::class.java)
        val listener=object:DisplayManager.DisplayListener {
            override fun onDisplayChanged(id:Int) {
                val current=view.display ?: return
                if (id==current.displayId) rotation=current.rotation
            }
            override fun onDisplayAdded(id:Int) = Unit
            override fun onDisplayRemoved(id:Int) = Unit
        }
        if (foreground) {
            displays.registerDisplayListener(listener,Handler(Looper.getMainLooper()))
            view.display?.let { rotation=it.rotation }
        }
        onDispose { if (foreground) displays.unregisterDisplayListener(listener) }
    }
    return rotation
}
