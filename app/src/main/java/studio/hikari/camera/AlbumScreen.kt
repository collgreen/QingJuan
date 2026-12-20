package studio.hikari.camera

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

private fun AlbumPhoto.dateTime()=Instant.ofEpochMilli(stamp).atZone(ZoneId.systemDefault())
private val detailTime=DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm")
private val groupDate=DateTimeFormatter.ofPattern("yyyy年M月d日")

@Composable internal fun AlbumScreen(store:PhotoStore,foreground:Boolean,close:()->Unit) {
    val library=store.library
    val busy by store.processing.collectAsState()
    var items by remember { mutableStateOf<List<AlbumPhoto>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val grid=rememberLazyGridState()
    var selected by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(foreground,retry) {
        if (!foreground) return@LaunchedEffect
        failed=false
        try {
            library.changes().collectLatest {
                val next=withContext(Dispatchers.IO) { library.list() }
                items=next
                if (next.none { it.uri==selected }) selected=null
            }
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { failed=true }
    }
    // Cover the camera's input surface, including gaps between thumbnails.
    Box(Modifier.fillMaxSize().background(ink).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent() }
    }) {
        val photos=items
        val uri=selected
        if (uri!=null && photos!=null && photos.isNotEmpty()) {
            PhotoViewer(store,photos,uri,{ selected=it },{ selected=null })
        } else {
            BackHandler(onBack=close)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick=close) { Text("‹  拍摄",color=amber,fontSize=16.sp) }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                        Text("晴卷相册",color=paper,fontSize=19.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.sp)
                    }
                    Box(Modifier.width(76.dp),contentAlignment=Alignment.Center) {
                        if (photos!=null) Text("${photos.size} 张",color=paper.copy(.68f),fontSize=14.sp)
                    }
                }
                if (busy>0) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),color=amber)
                when {
                    failed -> AlbumMessage("暂时无法读取相册","重新加载") { retry++ }
                    photos==null -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { CircularProgressIndicator() }
                    photos.isEmpty() -> AlbumMessage(if (busy>0) "照片正在显影…" else "还没有照片","去拍一张",close)
                    else -> {
                        val groups=remember(photos) { photos.groupBy { it.dateTime().toLocalDate() } }
                        val today=LocalDate.now()
                        LazyVerticalGrid(GridCells.Adaptive(108.dp),state=grid,modifier=Modifier.fillMaxSize(),
                            contentPadding=PaddingValues(start=8.dp,end=8.dp,bottom=18.dp),
                            horizontalArrangement=Arrangement.spacedBy(3.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            groups.forEach { (day,group) ->
                                item(key=day.toString(),span={ GridItemSpan(maxLineSpan) }) {
                                    val label=when(day) {
                                        today -> "今天"
                                        today.minusDays(1) -> "昨天"
                                        else -> day.format(groupDate)
                                    }
                                    Text(label,Modifier.padding(start=5.dp,top=14.dp,bottom=8.dp),color=paper,
                                        fontWeight=FontWeight.Medium,fontSize=16.sp)
                                }
                                items(group,key={ it.uri.toString() }) { photo ->
                                    PhotoTile(library,photo) { selected=photo.uri }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun AlbumMessage(message:String,action:String,click:()->Unit) {
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(18.dp,Alignment.CenterVertically)) {
        Text(message,color=paper.copy(.75f),fontSize=17.sp)
        Button(onClick=click,colors=ButtonDefaults.buttonColors(containerColor=amber,contentColor=ink)) { Text(action) }
    }
}

@Composable private fun PhotoTile(library:PhotoLibrary,photo:AlbumPhoto,open:()->Unit) {
    var thumbnail by remember(photo.uri) { mutableStateOf<Bitmap?>(null) }
    var unavailable by remember(photo.uri) { mutableStateOf(false) }
    LaunchedEffect(photo.uri) {
        try {
            thumbnail=withContext(Dispatchers.IO) { library.thumbnail(photo.uri) }
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { unavailable=true }
    }
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(paper.copy(.07f))
        .clickable(role=Role.Button,onClickLabel="查看照片",onClick=open),contentAlignment=Alignment.Center) {
        thumbnail?.let {
            Image(it.asImageBitmap(),photo.dateTime().format(detailTime),Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        }
        if (unavailable) Text("点按查看",color=paper.copy(.65f),fontSize=13.sp)
    }
}

@Composable private fun PhotoViewer(store:PhotoStore,photos:List<AlbumPhoto>,selected:Uri,
                                   select:(Uri)->Unit,close:()->Unit) {
    BackHandler(onBack=close)
    val context=LocalContext.current
    val pager=rememberPagerState(initialPage=photos.indexOfFirst { it.uri==selected }.coerceAtLeast(0),pageCount={ photos.size })
    val position=pager.currentPage.coerceIn(photos.indices)
    val current=photos[position]
    var zoomed by remember(current.uri) { mutableStateOf(false) }
    var missing by remember(current.uri) { mutableStateOf(false) }
    val info by key(current.uri) {
        produceState(PhotoInfo()) {
            value=withContext(Dispatchers.IO) { store.library.details(current) }
        }
    }
    LaunchedEffect(pager.settledPage,photos) {
        if (!pager.isScrollInProgress) select(photos[pager.settledPage.coerceIn(photos.indices)].uri)
    }
    fun share() {
        val intent=Intent(Intent.ACTION_SEND).apply {
            type="image/jpeg"
            putExtra(Intent.EXTRA_STREAM,current.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent,"分享照片"))
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp).height(60.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=close) { Text("‹  相册",color=paper,fontSize=16.sp) }
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(info.stock?.title ?: current.dateTime().format(detailTime),color=paper,maxLines=1,fontSize=16.sp)
                val caption=listOfNotNull(if(info.stock!=null) current.dateTime().format(detailTime) else null,info.caption).joinToString("  ·  ")
                if(caption.isNotEmpty()) Text(caption,color=paper.copy(.68f),fontSize=11.sp,maxLines=1)
            }
            TextButton(onClick=::share,enabled=!missing && !pager.isScrollInProgress) { Text("分享",fontSize=16.sp) }
        }
        HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().weight(1f),key={ photos[it].uri.toString() },
            userScrollEnabled=!zoomed,pageSpacing=8.dp) { index ->
            val photo=photos[index]
            val active=index==position
            ViewerImage(store,photo,active,{ if (active) zoomed=it },{ if (active) missing=it })
        }
        Box(Modifier.fillMaxWidth().height(42.dp),contentAlignment=Alignment.Center) {
            Text("${position+1} / ${photos.size}",color=paper.copy(.72f),fontSize=13.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ViewerImage(store:PhotoStore,photo:AlbumPhoto,active:Boolean,
                                   onZoom:(Boolean)->Unit,onMissing:(Boolean)->Unit) {
    var image by remember(photo.uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(photo.uri) { mutableStateOf(false) }
    var zoom by remember(photo.uri) { mutableFloatStateOf(1f) }
    var pan by remember(photo.uri) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(photo.uri,active) {
        // Keep only the visible page at review resolution; adjacent pages use
        // the small images already cached by the grid.
        if (!active) { zoom=1f; pan=Offset.Zero }
        failed=false
        try {
            image=withContext(Dispatchers.IO) {
                if (active) store.decode(photo.uri,3072) else store.library.thumbnail(photo.uri)
            }
        } catch(e:CancellationException) { throw e }
        catch (_:Exception) { failed=true }
        onMissing(failed)
    }
    LaunchedEffect(zoom>1f,active) { onZoom(zoom>1f) }
    BoxWithConstraints(Modifier.fillMaxSize().clip(RectangleShape),contentAlignment=Alignment.Center) {
        val bitmap=image
        when {
            failed -> Text("无法打开这张照片",color=paper)
            bitmap==null -> CircularProgressIndicator(Modifier.size(26.dp),strokeWidth=2.dp)
            else -> {
                val w=constraints.maxWidth.toFloat()
                val h=constraints.maxHeight.toFloat()
                val fit=minOf(w/bitmap.width,h/bitmap.height)
                fun limit(offset:Offset):Offset {
                    val x=maxOf(0f,(bitmap.width*fit*zoom-w)*.5f)
                    val y=maxOf(0f,(bitmap.height*fit*zoom-h)*.5f)
                    return Offset(offset.x.coerceIn(-x,x),offset.y.coerceIn(-y,y))
                }
                val state=rememberTransformableState { factor,delta,_ ->
                    zoom=(zoom*factor).coerceIn(1f,5f)
                    pan=limit(pan+delta)
                }
                Image(bitmap.asImageBitmap(),"晴卷照片",Modifier.fillMaxSize()
                    .transformable(state=state,canPan={ zoom>1f })
                    .pointerInput(photo.uri,w,h,bitmap.width,bitmap.height) {
                        detectTapGestures(onDoubleTap={
                            zoom=if (zoom>1f) 1f else 2.5f
                            pan=if (zoom==1f) Offset.Zero else limit((Offset(size.width/2f,size.height/2f)-it)*zoom)
                        })
                    }.graphicsLayer {
                        scaleX=zoom; scaleY=zoom
                        val pos=limit(pan)
                        translationX=pos.x; translationY=pos.y
                    },contentScale=ContentScale.Fit)
            }
        }
    }
}
