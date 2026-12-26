package fr.minot.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.minot.ui.theme.*
import java.util.Locale
import kotlin.math.*

internal val colors @Composable get() = MaterialTheme.colorScheme
internal val fonts @Composable get() = MaterialTheme.typography
internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.FRANCE, "%.2f Go", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(Locale.FRANCE, "%.0f Mo", bytes / 1e6)
    else -> (bytes / 1000).toString() + " ko"
}

// 12 x 12 pictograms. Each segment starts at x,y and has a width and height in cells.
enum class Glyph {
    MENU, NEW, PLUS, BACK, DOWN, NEXT, CLOSE, MIC, SEND, STOP,
    PAUSE, CHECK, SEARCH, COPY, TRASH, DOWNLOAD, ARROW, MODELS,
    SETTINGS, REFRESH, LOCK, DEVICE, EDIT
}

@Composable
fun Mark(glyph: Glyph, tint: Color = colors.onSurface, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        val cell = this.size.minDimension / 12
        fun r(x:Int,y:Int,w:Int=1,h:Int=1) {
            val l=round(x*cell); val t=round(y*cell)
            drawRect(tint,Offset(l,t),Size(round((x+w)*cell)-l,round((y+h)*cell)-t))
        }
        when(glyph) {
            Glyph.BACK -> { r(1,5,10,2); for(i in 0..3){r(2+i,4-i,2);r(2+i,7+i,2)} }
            Glyph.DOWN -> for(i in 0..3){r(2+i,4+i,2);r(8-i,4+i,2)}
            Glyph.NEXT -> for(i in 0..3){r(4+i,2+i,2,2);r(4+i,8-i,2,2)}
            Glyph.SEND -> {r(5,1,2,10); for(i in 0..3){r(4-i,2+i,2);r(6+i,2+i,2)}}
            Glyph.PLUS -> {r(5,1,2,10);r(1,5,10,2)}
            Glyph.CLOSE -> for(i in 2..9) { r(i,i,1,2); r(11-i,i,1,2) }
            Glyph.SEARCH -> {r(3,1,4); r(3,8,4); r(1,3,1,4);r(8,3,1,4)
                for(x in listOf(2,7))for(y in listOf(2,7))r(x,y)
                for(i in 8..10)r(i,i,1,2)}
            Glyph.MIC -> {r(5,1,2,6);r(4,2,4,4);r(2,5,1,2);r(9,5,1,2);r(3,7);r(8,7);r(4,8,4);r(5,9,2,2)}
            Glyph.TRASH -> {r(1,2,10);r(4,1,4);r(2,4,1,6);r(9,4,1,6);r(3,10,6);r(5,4,2,5)}
            Glyph.SETTINGS -> { r(4,0,4,2);r(4,10,4,2);r(0,4,2,4);r(10,4,2,4)
                r(3,2,6);r(3,9,6);r(2,3,1,6);r(9,3,1,6);r(5,5,2,2)
                for(i in listOf(1,9)) for(j in listOf(1,9)) r(i,j,2,2) }
            Glyph.REFRESH -> {r(3,2,6);r(2,3);r(1,4,1,4);r(2,8);r(3,9,6);r(9,8);r(10,6,1,2);r(9,1,1,4);r(7,4,3)}
            Glyph.LOCK -> {r(4,1,4);r(3,2,1,4);r(8,2,1,4);r(2,5,8,6)}
            Glyph.DEVICE -> {r(2,1,8);r(2,10,8);r(2,2,1,8);r(9,2,1,8);r(5,8,2)}
            Glyph.NEW -> {r(1,2,5);r(1,3,1,7);r(2,10,8);r(10,6,1,4); for(i in 0..5)r(5+i,6-i,2,2)}
            Glyph.ARROW -> {r(1,5,10,2);for(i in 0..3){r(8-i,4-i,2);r(8-i,7+i,2)}}
            Glyph.MENU -> {r(1,3,10);r(1,7,7)}
            Glyph.STOP -> r(2,2,8,8)
            Glyph.PAUSE -> {r(2,2,3,8); r(7,2,3,8)}
            Glyph.MODELS -> for(x in listOf(1,7))for(y in listOf(1,7))r(x,y,4,4)
            Glyph.CHECK -> {for(i in 0..2)r(i+1,i+5,2,2); for(i in 0..6)r(4+i,8-i,2,2)}
            Glyph.COPY -> {r(1,1,7);r(1,1,1,7);r(4,4,7);r(4,4,1,7);r(10,4,1,7);r(4,10,7)}
            Glyph.EDIT -> {for(i in 0..7)r(2+i,8-i,2,2);r(1,9,2,2);r(5,10,6)}
            Glyph.DOWNLOAD -> {r(5,1,2,7);r(1,10,10); for(i in 0..3){r(2+i,4+i,2);r(8-i,4+i,2)}}
        }
    }
}

@Composable
fun Action(icon: Glyph, name: String, enabled: Boolean = true, tint: Color = colors.onSurface,
           fill: Color = Color.Transparent, perform: () -> Unit) {
    IconButton(onClick = perform, enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = name }) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            Mark(icon, if (enabled) tint else colors.outline.copy(.45f),20.dp)
        }
    }
}
@Composable
fun Caption(text: String, tint: Color = colors.onSurfaceVariant) {
    Text(text.uppercase(Locale.FRANCE), color=tint, fontSize=11.sp, lineHeight=16.sp,
        fontFamily=FontFamily.Monospace, letterSpacing=1.1.sp)
}
@Composable
fun Primary(label: String, icon: Glyph = Glyph.ARROW, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick=click,enabled=enabled,shape=RoundedCornerShape(17.dp),
        colors=ButtonDefaults.buttonColors(containerColor=colors.onSurface, contentColor=colors.background),
        modifier=Modifier.fillMaxWidth().heightIn(min=56.dp),contentPadding=PaddingValues(16.dp)) {
        Text(label,style=fonts.titleMedium)
        Spacer(Modifier.width(10.dp));Mark(icon,colors.background,19.dp)
    }
}
@Composable
fun Bar(title: String, back: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp), verticalAlignment=Alignment.CenterVertically) {
        Action(Glyph.BACK,"Retour",perform=back)
        Text(title,Modifier.weight(1f).padding(start=8.dp),style=fonts.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        end()
    }
}
@Composable
fun Meter(percent: Int) {
    val progress by animateFloatAsState(percent.coerceIn(0,100) / 100f,tween(if(Motion.current) 180 else 0),label="progression")
    val track=colors.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(9.dp).progressSemantics(percent.coerceIn(0,100)/100f)) {
        val unit = size.width / 40
        repeat(40) { i ->
            drawRect(if(i>=ceil(40*progress)) track else when(i/10) {
                0 -> Color(0xFFFFC319);1 -> Color(0xFFFF9517);2 -> Ember;else -> Color(0xFFEE3D17)
            },Offset(i*unit,0f),Size(unit*.78f,size.height))
        }
    }
}
@Composable
fun Decision(title:String, message:String, verb:String, close:()->Unit, action:()->Unit) {
    AlertDialog(onDismissRequest=close,containerColor=colors.surface,
        icon={Pixel(Sprite.MINOT,Modifier.size(46.dp))},
        title={Text(title,style=fonts.headlineSmall)},text={Text(message,style=fonts.bodyMedium)},
        confirmButton={TextButton(onClick=action){Text(verb,color=colors.error)}},
        dismissButton={TextButton(onClick=close){Text("Annuler")}})
}
