package studio.hikari.camera

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable private fun Action(label:String,enabled:Boolean=true,click:()->Unit,draw:DrawScope.()->Unit) {
    IconButton(onClick=click,enabled=enabled,modifier=Modifier.semantics { contentDescription=label }) {
        Canvas(Modifier.size(26.dp)) { scale(size.width/26f,pivot=Offset.Zero) { draw() } }
    }
}

@Composable private fun Bar(vertical:Boolean,items:List<@Composable ()->Unit>) {
    if(vertical) Column(Modifier.fillMaxSize().padding(vertical=20.dp),Arrangement.SpaceBetween,Alignment.CenterHorizontally) { items.forEach { it() } }
    else Row(Modifier.fillMaxSize().padding(horizontal=26.dp),Arrangement.SpaceBetween,Alignment.CenterVertically) { items.forEach { it() } }
}

@Composable internal fun TopBar(lens:Lens,settings:Boolean,timer:Boolean,vertical:Boolean,updateAvailable:Boolean,toggle:()->Unit,enabled:Boolean,
                                stock:FilmStock,picking:Boolean,pick:()->Unit) {
    Bar(vertical,listOf({
        Action(if(lens.flash) "关闭闪光灯" else "打开闪光灯",lens.canFlash && enabled,{lens.flash=!lens.flash}) {
            val color=if(lens.flash) amber else paper.copy(if(lens.canFlash) 1f else .45f)
            val bolt=Path().apply { moveTo(15f,2f);lineTo(5f,15f);lineTo(12f,15f);lineTo(10f,24f);lineTo(21f,10f);lineTo(14f,10f);close() }
            drawPath(bolt,color,style=Stroke(1.7f,join=StrokeJoin.Round))
            if(!lens.flash) {
                drawLine(ink,Offset(2f,3f),Offset(24f,24f),5f)
                drawLine(color,Offset(2f,3f),Offset(24f,24f),1.7f)
            }
        }
    },{
        FilmButton(stock,picking,enabled,vertical,timer,pick)
    },{
        Action(if(updateAvailable) "更多设置，有新版本" else "更多设置",enabled,toggle) {
            for(x in listOf(5f,13f,21f)) drawCircle(if(settings) amber else paper,1.9f,Offset(x,13f))
            if(updateAvailable) drawCircle(amber,2.8f,Offset(22f,4f))
        }
    }))
}

@Composable internal fun Controls(saved:Saved?,busy:Int,canShoot:Boolean,locked:Boolean,vertical:Boolean,
                                 counting:Boolean,shoot:()->Unit,open:()->Unit,switch:()->Unit) {
    Bar(vertical,listOf({
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
            .semantics { contentDescription="晴卷相册" }.clickable(enabled=!locked,role=Role.Button,onClick=open),contentAlignment=Alignment.Center) {
            if(saved==null) Canvas(Modifier.size(39.dp)) {
                drawRoundRect(paper.copy(.19f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()),style=Stroke(1.3.dp.toPx()))
                val w=size.width/10f
                drawCircle(paper.copy(.7f),w*.8f,Offset(6.9f*w,3.2f*w))
                val hill=Path().apply {moveTo(w*1.7f,w*7.5f); lineTo(w*4.4f,w*4.6f);lineTo(w*6,w*6.1f);lineTo(w*7,w*5.1f);lineTo(w*8.3f,w*6.4f)}
                drawPath(hill,paper.copy(.7f),style=Stroke(1.5.dp.toPx(),join=StrokeJoin.Round))
            } else Image(saved.thumbnail.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            if(busy>0) CircularProgressIndicator(Modifier.size(32.dp),color=amber,strokeWidth=3.dp)
        }
    },{
        Box(Modifier.size(80.dp).clip(CircleShape).border(2.dp,paper,CircleShape)
            .semantics { contentDescription=if(counting) "取消倒计时" else "拍照" }
            .clickable(enabled=canShoot || counting,role=Role.Button,onClick=shoot),contentAlignment=Alignment.Center) {
            Box(Modifier.size(if(counting) 26.dp else 68.dp).background(if(counting) amber else paper.copy(if(canShoot) 1f else .42f),if(counting) RoundedCornerShape(4.dp) else CircleShape))
        }
    },{
        Action("翻转镜头",!locked,switch) {
            repeat(2) { n -> rotate(n*180f,pivot=Offset(13f,13f)) {
                drawArc(paper,194f,139f,false,Offset(2f,2f),androidx.compose.ui.geometry.Size(22f,22f),style=Stroke(1.9f,cap=StrokeCap.Round))
                drawLine(paper,Offset(22.8f,3f),Offset(22.8f,8.4f),1.9f,StrokeCap.Round)
                drawLine(paper,Offset(22.8f,8.4f),Offset(17.4f,8.4f),1.9f,StrokeCap.Round)
            } }
        }
    }))
}

@Composable internal fun Options(beauty:Boolean,timer:Boolean,grain:Boolean,updateAvailable:Boolean,checkUpdates:()->Unit,changeGrain:(Boolean)->Unit,toggleBeauty:()->Unit,toggleTimer:()->Unit,close:()->Unit) {
    var credits by remember { mutableStateOf(false) }
    if (credits) FilmCredits { credits=false }
    Box(Modifier.fillMaxSize().clickable(onClick=close),contentAlignment=Alignment.TopEnd) {
        Column(Modifier.padding(12.dp).width(222.dp).clip(RoundedCornerShape(20.dp)).background(ink.copy(.97f)).verticalScroll(rememberScrollState()).padding(vertical=6.dp)) {
            for ((name,value,change) in listOf(Triple("自然润色",beauty,toggleBeauty),Triple("胶片颗粒",grain,{ changeGrain(!grain) }),Triple("倒计时 3 秒",timer,toggleTimer))) {
                Row(Modifier.fillMaxWidth().clickable(onClick=change).padding(horizontal=17.dp,vertical=4.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Text(name,color=paper,fontSize=16.sp)
                    Switch(value,{change()},colors=SwitchDefaults.colors(checkedThumbColor=ink,checkedTrackColor=amber,uncheckedTrackColor=paper.copy(.09f),uncheckedBorderColor=paper.copy(.45f),uncheckedThumbColor=paper.copy(.72f)))
                }
            }
            Row(Modifier.fillMaxWidth().clickable(onClick=checkUpdates).padding(horizontal=17.dp,vertical=14.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(if (updateAvailable) "发现新版本" else "检查更新",color=if(updateAvailable) amber else paper,fontSize=16.sp)
                Text("v${BuildConfig.VERSION_NAME}",color=paper.copy(.66f),fontSize=13.sp)
            }
            Text("色彩来源与许可", Modifier.fillMaxWidth().clickable { credits=true }
                .padding(horizontal=17.dp,vertical=14.dp), color=paper.copy(alpha=.78f),fontSize=14.sp)
        }
    }
}

@Composable private fun FilmCredits(close:()->Unit) {
    val assets = LocalContext.current.assets
    val notes = remember(assets) {
        listOf("CHANGELOG.txt","SPEKTRAFILM_LICENSE.txt").joinToString("\n") { file ->
            assets.open("materials/$file").bufferedReader().use { it.readText() }
        }
    }
    AlertDialog(onDismissRequest=close,containerColor=ink,
        title={ Text("晴卷 · 色彩来源",color=paper) },
        text={ Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("彩色卷以 SpektraLab 的负片印相或反转片扫描为色彩参照，针对手机拍摄调整黑白端和肤色。银盐黑白为晴卷自制配方。",color=paper,fontSize=15.sp)
            Spacer(Modifier.height(16.dp))
            Text(notes,color=paper.copy(alpha=.8f),fontSize=13.sp,lineHeight=19.sp)
        } },
        confirmButton={ TextButton(onClick=close) { Text("关闭",color=amber) } })
}
