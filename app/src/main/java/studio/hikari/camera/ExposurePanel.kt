package studio.hikari.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable internal fun ExposurePanel(control:ExposureControl, open:Boolean, toggle:()->Unit, modifier:Modifier) {
    val scale=control.range ?: return
    val index=control.index
    val label=scale.label(index)
    val tint=if(index==0 && !open) paper else amber
    if (!open) {
        Box(modifier.height(48.dp).clip(CircleShape)
            .clickable(role=Role.Button,onClickLabel="调整曝光补偿",onClick=toggle),contentAlignment=Alignment.Center) {
            Row(Modifier.background(ink.copy(.74f),CircleShape).padding(horizontal=12.dp,vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                Sun()
                Text(label,color=tint,fontSize=13.sp,fontWeight=FontWeight.Medium)
            }
        }
        return
    }
    Column(modifier.widthIn(max=330.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(ink.copy(.94f)).padding(horizontal=10.dp,vertical=3.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(start=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Sun()
                Text(label,color=amber,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            }
            Box(Modifier.size(56.dp,48.dp).clip(CircleShape).clickable(enabled=index!=0,role=Role.Button) { control.set(0) },
                contentAlignment=Alignment.Center) {
                Text("归零",color=if(index!=0) amber else paper.copy(.5f),fontSize=14.sp)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role=Role.Button,onClick=toggle),contentAlignment=Alignment.Center) {
                Text("收起",fontSize=14.sp,color=paper)
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            StepButton("−","减小曝光",index>scale.min) { control.set(index-1) }
            Slider(value=index.toFloat(),onValueChange={ control.set(it.roundToInt()) },
                valueRange=scale.min.toFloat()..scale.max.toFloat(),steps=(scale.max-scale.min-1).takeIf { it in 1..32 } ?: 0,
                modifier=Modifier.weight(1f).semantics { contentDescription="曝光补偿，$label" },
                colors=SliderDefaults.colors(thumbColor=amber,activeTrackColor=amber,inactiveTrackColor=paper.copy(.28f),
                    activeTickColor=ink.copy(.24f),inactiveTickColor=paper.copy(.38f)))
            StepButton("+","增加曝光",index<scale.max) { control.set(index+1) }
        }
    }
}

@Composable private fun StepButton(symbol:String, name:String, enabled:Boolean, click:()->Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription=name }
        .clickable(enabled=enabled,role=Role.Button,onClick=click),contentAlignment=Alignment.Center) {
        Text(symbol,color=if(enabled) paper else paper.copy(.35f),fontSize=24.sp)
    }
}

@Composable private fun Sun() {
    Canvas(Modifier.size(18.dp)) {
        val stroke=1.5.dp.toPx()
        drawCircle(amber,size.width*.225f,style=Stroke(stroke))
        repeat(8) { i -> rotate(i*45f) {
            drawLine(amber,Offset(center.x,size.height*.04f),Offset(center.x,size.height*.13f),stroke,StrokeCap.Round)
        } }
    }
}
