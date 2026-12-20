package studio.hikari.camera

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FilmStock.accent: Color get() = when(this) {
    FilmStock.DAILY -> amber
    FilmStock.PORTRA -> Color(0xffffbead)
    FilmStock.ULTRAMAX -> Color(0xff9cc6ff)
    FilmStock.C200 -> Color(0xff8fe0bc)
    FilmStock.GOLD -> Color(0xffffd35c)
    FilmStock.EKTAR -> Color(0xffff9083)
    FilmStock.PRO_H -> Color(0xffbedac0)
    FilmStock.VELVIA -> Color(0xffd4a7ff)
    FilmStock.VISION -> Color(0xff97cdd7)
    FilmStock.SILVER -> Color(0xffd0d0cf)
}

@Composable internal fun FilmButton(stock:FilmStock, open:Boolean, enabled:Boolean, vertical:Boolean,
                                    timer:Boolean, onClick:()->Unit) {
    val tint=stock.accent
    val state=if (open) "收起胶卷" else "选择胶卷"
    Box(Modifier.heightIn(min=48.dp).clip(CircleShape).clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .semantics { contentDescription="$state，当前${stock.title}" }, contentAlignment=Alignment.Center) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(tint.copy(if(open) .18f else .09f))
            .padding(horizontal=if(vertical) 6.dp else 14.dp,vertical=9.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (!vertical) Canvas(Modifier.size(7.dp)) { drawCircle(tint) }
                Text(if(vertical) stock.label else stock.title,color=paper,fontSize=if(vertical) 12.sp else 15.sp,
                    fontWeight=FontWeight.Medium,maxLines=1)
                if (!vertical && timer) Text("3 s",color=tint,fontSize=12.sp)
                if (!vertical) Chevron(open,tint)
            }
            if (vertical) {
                if(timer) Text("3 s",color=tint,fontSize=11.sp) else Chevron(open,tint)
            }
        }
    }
}

@Composable private fun Chevron(open:Boolean,tint:Color) {
    Canvas(Modifier.size(10.dp,6.dp)) {
        val side=if(open) size.height else 0f
        val mid=Offset(size.width*.5f,size.height-side)
        drawLine(tint,Offset(0f,side),mid,1.6.dp.toPx(),StrokeCap.Round)
        drawLine(tint,mid,Offset(size.width,side),1.6.dp.toPx(),StrokeCap.Round)
    }
}

@Composable internal fun FilmPicker(stock:FilmStock,grain:Boolean,changeGrain:(Boolean)->Unit,
                                    close:()->Unit,select:(FilmStock)->Unit) {
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex=(stock.ordinal-1).coerceAtLeast(0))
    val card = with(LocalDensity.current) { 94.dp.roundToPx() }
    LaunchedEffect(stock) {
        val layout=scroll.layoutInfo
        val item=layout.visibleItemsInfo.find { it.index==stock.ordinal }
        if (item==null || item.offset<0 || item.offset+item.size>layout.viewportEndOffset) {
            scroll.animateScrollToItem(stock.ordinal,-card)
        }
    }
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        Box(Modifier.matchParentSize().clickable(onClickLabel="收起胶卷",onClick=close))
        Column(Modifier.padding(horizontal=8.dp,vertical=10.dp).widthIn(max=540.dp).fillMaxWidth()
            .clip(RoundedCornerShape(20.dp)).background(ink.copy(.965f))) {
            Row(Modifier.fillMaxWidth().padding(start=17.dp,end=10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text("左右滑动选卷  ·  ${stock.ordinal+1} / ${FilmStock.entries.size}",color=paper.copy(.76f),fontSize=12.sp)
                Row(Modifier.height(48.dp).toggleable(grain,role=Role.Switch,onValueChange=changeGrain),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("胶片颗粒",fontSize=13.sp,color=paper)
                    Box(Modifier.size(38.dp,22.dp).clip(CircleShape).background(if(grain) amber else Color(0xff535b56)).padding(3.dp),
                        contentAlignment=if(grain) Alignment.CenterEnd else Alignment.CenterStart) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(if(grain) ink else paper))
                    }
                }
            }
            LazyRow(Modifier.fillMaxWidth().selectableGroup(), state=scroll,
                contentPadding=PaddingValues(start=7.dp,end=7.dp,bottom=7.dp),
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                items(FilmStock.entries,key={ it.id }) { film ->
                    val selected=stock==film
                    val shape=RoundedCornerShape(15.dp)
                    val tint=film.accent
                    Column(Modifier.width(90.dp).clip(shape)
                        .background(if(selected) tint.copy(.135f) else Color.Transparent)
                        .then(if(selected) Modifier.border(1.dp,tint.copy(.85f),shape) else Modifier)
                        .selectable(selected,role=Role.RadioButton) { select(film) }
                        .padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Spool(film)
                        Spacer(Modifier.height(7.dp))
                        Text(film.title,color=if(selected) tint else paper,fontWeight=FontWeight.SemiBold,
                            fontSize=if(film==FilmStock.ULTRAMAX) 11.sp else 12.sp,maxLines=1)
                        Text(film.description,color=paper.copy(.69f),fontSize=11.sp,maxLines=1)
                    }
                }
            }
        }
    }
}

@Composable private fun Spool(film:FilmStock) {
    val tint=film.accent
    val label=when(film) {
        FilmStock.DAILY -> "晴卷"
        FilmStock.PORTRA,FilmStock.ULTRAMAX,FilmStock.PRO_H -> "400"
        FilmStock.C200,FilmStock.GOLD -> "200"
        FilmStock.EKTAR,FilmStock.VELVIA -> "100"
        FilmStock.VISION -> "500T"
        FilmStock.SILVER -> "B/W"
    }
    Box(Modifier.size(38.dp,42.dp),contentAlignment=Alignment.Center) {
        val rim=Color(0xff85877f)
        Box(Modifier.align(Alignment.TopCenter).size(14.dp,5.dp).background(rim,RoundedCornerShape(1.dp)))
        Column(Modifier.padding(top=4.dp).fillMaxSize().clip(RoundedCornerShape(4.dp)).background(rim),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Column(Modifier.padding(horizontal=2.dp,vertical=2.dp).fillMaxSize().background(tint),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(ink.copy(.86f)))
                Text(label,color=ink,fontSize=11.sp,fontWeight=FontWeight.Black,lineHeight=15.sp,maxLines=1)
                Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(.80f)))
                Spacer(Modifier.height(2.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).background(ink.copy(.86f)))
            }
        }
    }
}
