package fr.minot.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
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
    SETTINGS, REFRESH, LOCK, DEVICE, EDIT,
    CAMERA, IMAGE, FILE, CALL, HANGUP, BRAIN, MUTE, GAUGE, TURN,
    SHARE, PIN, SOUND, BOOKS, CLOCK, MORE, GLOBE, EYE, BOLT, HEART, PLUG, BELL, PLACE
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
            Glyph.PLACE -> { r(3,1,6);r(2,2,2,5);r(8,2,2,5);r(5,4,2,2);r(3,7,2,2);r(7,7,2,2);r(4,8,4,2);r(5,10,2,1) }
            Glyph.BACK -> { r(1,5,10,2); for(i in 0..3){r(2+i,4-i,2);r(2+i,7+i,2)} }
            Glyph.DOWN -> for(i in 0..3){r(2+i,4+i,2);r(8-i,4+i,2)}
            Glyph.NEXT -> for(i in 0..3){r(4+i,2+i,2,2);r(4+i,8-i,2,2)}
            Glyph.SEND -> {r(5,1,2,10); for(i in 0..3){r(4-i,2+i,2);r(6+i,2+i,2)}}
            Glyph.CAMERA -> {r(4,1,4,2);r(1,3,10);r(1,10,10);r(1,3,1,8);r(10,3,1,8);r(5,5,2);r(4,6,1,2);r(7,6,1,2);r(5,8,2)}
            Glyph.IMAGE -> {r(1,1,10);r(1,10,10);r(1,1,1,10);r(10,1,1,10);r(7,3,2,2);r(4,5);r(3,6,3);r(2,7,8,3)}
            Glyph.FILE -> {r(2,1,5);r(2,1,1,10);r(2,10,8);r(9,4,1,7);r(7,1,1,3);r(8,3,2);r(4,6,4);r(4,8,4)}
            Glyph.CALL -> {r(1,4,1,4);r(3,2,1,8);r(5,4,1,4);r(7,1,1,10);r(9,3,1,6);r(11,5,1,2)}
            Glyph.HANGUP -> {r(3,4,6,2);r(1,5,3,2);r(8,5,3,2);r(0,6,3,2);r(9,6,3,2)}
            Glyph.BRAIN -> {r(3,1,2);r(7,1,2);r(2,2,3,8);r(7,2,3,8);r(1,3,1,3);r(10,3,1,3);r(1,7,1,2);r(10,7,1,2);r(3,10,2);r(7,10,2);r(5,4,2);r(5,7,2)}
            Glyph.MUTE -> {r(5,1,2,6);r(4,2,4,4);r(4,8,4);r(5,9,2,2);for(i in 1..10)r(i,i,2)}
            Glyph.GAUGE -> {r(3,2,6);r(1,4,1,5);r(2,3);r(9,3);r(10,4,1,5);r(5,7,2,2);r(7,5,1,2);r(8,4);r(2,9,8)}
            Glyph.TURN -> {r(2,3,7);r(1,4,1,4);r(8,1,1,5);r(9,2,1,3);r(3,9,7);r(10,5,1,4);r(3,7,1,5);r(2,8,1,3)}
            Glyph.SHARE -> {r(5,1,2,7);r(4,2,4);r(3,3,2);r(7,3,2);r(1,6,1,5);r(10,6,1,5);r(1,10,10);r(1,6,2);r(9,6,2)}
            Glyph.PIN -> {r(4,1,5);r(5,2,3,4);r(3,6,7);r(2,7,9);r(6,8,1,3)}
            Glyph.SOUND -> {r(1,4,2,4);r(3,3,1,6);r(4,2,1,8);r(5,1,1,10);r(7,4,1,4);r(9,2,1,2);r(10,4,1,4);r(9,8,1,2)}
            Glyph.BOOKS -> {r(1,1,3);r(1,10,3);r(1,1,1,10);r(4,1,1,10);r(5,3,3);r(5,10,3);r(7,3,1,8);r(9,2,2);r(9,10,2);r(9,2,1,9);r(10,2,1,9);r(2,3,2)}
            Glyph.CLOCK -> {r(4,1,4);r(4,10,4);r(1,4,1,4);r(10,4,1,4);r(2,2,2);r(8,2,2);r(2,9,2);r(8,9,2);r(2,3);r(9,3);r(2,8);r(9,8);r(5,3,1,4);r(5,6,3)}
            Glyph.MORE -> {r(1,5,2,2);r(5,5,2,2);r(9,5,2,2)}
            Glyph.GLOBE -> {r(4,1,4);r(4,10,4);r(1,4,1,4);r(10,4,1,4);r(2,2,2);r(8,2,2);r(2,9,2);r(8,9,2);r(2,3);r(9,3);r(2,8);r(9,8);r(1,5,10);r(5,2,1,8);r(6,2,1,8)}
            Glyph.EYE -> {r(4,2,4);r(2,3,2);r(8,3,2);r(1,4,1,4);r(10,4,1,4);r(2,8,2);r(8,8,2);r(4,9,4);r(5,5,2,2);r(4,5,1,2)}
            Glyph.BOLT -> {r(6,1,3);r(5,2,3);r(4,3,3);r(3,4,3);r(2,5,7);r(5,6,3);r(4,7,3);r(4,8,2);r(3,9,2);r(3,10)}
            Glyph.HEART -> {r(2,2,3);r(7,2,3);r(1,3,10,3);r(2,6,8);r(3,7,6);r(4,8,4);r(5,9,2)}
            Glyph.PLUG -> {r(3,1,1,3);r(8,1,1,3);r(2,4,8,2);r(3,6,6);r(4,7,4);r(5,8,2,3)}
            Glyph.BELL -> {r(5,1,2);r(4,2,4);r(3,3,6,4);r(2,7,8);r(1,8,10);r(5,10,2)}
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
    // La zone tactile reste de 48 dp, plus grande que le dessin.
    Box(Modifier.size(48.dp).semantics { contentDescription = name }.tile(enabled=enabled,role=Role.Button,click=perform), contentAlignment = Alignment.Center) {
            val motionOn=Motion.current
            Box(Modifier.size(42.dp).clip(MaterialTheme.shapes.medium).background(if(enabled) fill else if(fill==Color.Transparent) fill else colors.surfaceVariant), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedContent(icon,transitionSpec={
                    val time=if(motionOn) 170 else 0
                    (androidx.compose.animation.scaleIn(tween(time),.4f)+androidx.compose.animation.fadeIn(tween(time))) togetherWith (androidx.compose.animation.scaleOut(tween(time),.4f)+androidx.compose.animation.fadeOut(tween(time)))
                },label="icône") { Mark(it, if (enabled) tint else colors.outline.copy(.5f),20.dp) }
            }
    }
}
@Composable
fun Caption(text: String, tint: Color = colors.onSurfaceVariant) {
    Text(text.uppercase(Locale.FRANCE), color=tint, fontSize=11.sp, lineHeight=16.sp, fontFamily=Mono, letterSpacing=.6.sp)
}
/** Titre de rubrique : un carré vert, puis le nom en chasse fixe. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Row(modifier.padding(top=10.dp,bottom=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
    Box(Modifier.size(7.dp).background(Leaf)); Caption(text)
}
@Composable
fun Primary(label: String, icon: Glyph = Glyph.ARROW, enabled: Boolean = true, click: () -> Unit) {
    val ink=if(enabled) OnLeaf else colors.onSurfaceVariant
    Row(Modifier.fillMaxWidth().tile(if(enabled) Leaf else colors.surfaceVariant,enabled=enabled,role=Role.Button,click=click).heightIn(min=56.dp).padding(horizontal=18.dp,vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=fonts.titleMedium,color=ink)
        Spacer(Modifier.width(10.dp));Mark(icon,ink,19.dp)
    }
}
@Composable
fun Secondary(label: String, icon: Glyph? = null, modifier: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) =
    Row(modifier.tile(colors.surface,colors.outlineVariant,enabled=enabled,role=Role.Button,click=click).heightIn(min=48.dp).padding(horizontal=14.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp,Alignment.CenterHorizontally)) {
        val ink=if(enabled) colors.onSurface else colors.outline
        if(icon!=null) Mark(icon,ink,17.dp); Text(label,style=fonts.titleSmall,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
@Composable
fun Bar(title: String, back: () -> Unit, end: @Composable () -> Unit = {}) {
    Column(Modifier.padding(bottom=6.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp), verticalAlignment=Alignment.CenterVertically) {
            Action(Glyph.BACK,"Retour",perform=back)
            Text(title,Modifier.weight(1f).padding(start=6.dp),style=fonts.headlineSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            end()
        }
        Stripe()
    }
}
/** Groupe de lignes dans un même cadre. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().tile(colors.surfaceContainer,colors.outlineVariant).padding(horizontal=14.dp,vertical=4.dp),content=content)
@Composable
fun Rule() = HorizontalDivider(color=colors.outlineVariant)

@Composable
fun Meter(percent: Int) {
    val progress by animateFloatAsState(percent.coerceIn(0,100) / 100f,if(Motion.current) spring(.9f,120f) else snap(),label="progression")
    val track=colors.outlineVariant
    val time by ticks(110)
    val motion=Motion.current
    Canvas(Modifier.fillMaxWidth().height(10.dp).progressSemantics(percent.coerceIn(0,100)/100f)) {
        val unit = size.width / 40
        repeat(40) { i ->
            val on=i<ceil(40*progress)
            // Un reflet parcourt la partie remplie : on voit que ça avance.
            val shine=motion && on && percent<100 && (time-i).mod(46)==0
            drawRect(if(!on) track else if(shine) Color.White else Bands[i/8],Offset(i*unit,0f),Size(unit*.8f,size.height))
        }
    }
}
@Composable
fun Decision(title:String, message:String, verb:String, close:()->Unit, action:()->Unit) {
    AlertDialog(onDismissRequest=close,containerColor=colors.surface,
        icon={Mascot(Modifier.size(74.dp),Mood.SAD)},
        title={Text(title,style=fonts.headlineSmall)},text={Text(message,style=fonts.bodyMedium)},
        confirmButton={TextButton(onClick=action,shape=MaterialTheme.shapes.small){Text(verb,color=colors.error)}},
        dismissButton={TextButton(onClick=close,shape=MaterialTheme.shapes.small){Text("Annuler")}})
}

@Composable
fun OptionRow(glyph: Glyph,label:String,detail:String?=null,click:()->Unit) {
    Row(Modifier.fillMaxWidth().tile(shape=MaterialTheme.shapes.small,role=Role.Button,click=click)
        .heightIn(min=58.dp).padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(MaterialTheme.shapes.small).background(colors.primaryContainer),contentAlignment=Alignment.Center) { Mark(glyph,colors.onPrimaryContainer,18.dp) }
        Column(Modifier.weight(1f).padding(horizontal=13.dp)) {
            Text(label,style=fonts.titleMedium)
            if(detail!=null)Text(detail,style=fonts.bodySmall,color=colors.onSurfaceVariant)
        }
        Mark(Glyph.NEXT,colors.outline,15.dp)
    }
}

/** Interrupteur carré : la case glisse avec un léger rebond. */
@Composable
fun PixelSwitch(on:Boolean) {
    val at by animateFloatAsState(if(on) 1f else 0f,if(Motion.current) spring(.6f,500f) else snap(),label="interrupteur")
    val off=colors.outlineVariant; val knob=if(on) OnLeaf else colors.onSurfaceVariant
    Canvas(Modifier.size(46.dp,26.dp)) {
        val r=androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()); val pad=4.dp.toPx(); val side=size.height-pad*2
        drawRoundRect(androidx.compose.ui.graphics.lerp(off,Leaf,at.coerceIn(0f,1f)),cornerRadius=r)
        val x=pad+(size.width-pad*2-side)*at
        drawRoundRect(knob,Offset(x,pad),Size(side,side),androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        val dot=side/5
        if(on) for((a,b) in listOf(1 to 2,2 to 3,3 to 1)) drawRect(Leaf,Offset(x+a*dot,pad+b*dot),Size(dot,dot))
    }
}
@Composable
internal fun Toggle(label:String,detail:String?,on:Boolean,change:(Boolean)->Unit) {
    val touch=rememberTouch()
    Row(Modifier.fillMaxWidth().toggleable(on,role=Role.Switch) { touch.tick(); change(it) }.heightIn(min=56.dp).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=14.dp)) {
            Text(label,style=fonts.titleMedium)
            if(detail!=null) Text(detail,style=fonts.bodySmall,color=colors.onSurfaceVariant)
        }
        PixelSwitch(on)
    }
}
/** Pastille d’outil, allumée ou éteinte. */
@Composable
internal fun Chip(glyph:Glyph,label:String,on:Boolean,enabled:Boolean=true,name:String?=null,change:(Boolean)->Unit) {
    val fill by animateColorAsState(if(on) Leaf else Color.Transparent,tween(if(Motion.current) 180 else 0),label=label)
    val ink=if(on) OnLeaf else colors.onSurface
    Box(Modifier.heightIn(min=48.dp).padding(end=6.dp).semantics { contentDescription=name ?: label }
        .toggleable(value=on,interactionSource=remember { androidx.compose.foundation.interaction.MutableInteractionSource() },indication=null,enabled=enabled,role=Role.Switch,onValueChange=change),contentAlignment=Alignment.Center) {
        val bump by animateFloatAsState(if(on) 1f else 0f,if(Motion.current) spring(.35f,600f) else snap(),label="rebond")
        Row(Modifier.graphicsLayer { val s=1f+.06f*kotlin.math.sin(bump*Math.PI.toFloat());scaleX=s;scaleY=s }.clip(MaterialTheme.shapes.small).background(fill).border(1.dp,if(on) Leaf else colors.outlineVariant,MaterialTheme.shapes.small).padding(vertical=8.dp,horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) { Mark(glyph,ink,17.dp)
            // Éteint, le dessin suffit : tous les outils tiennent sur la ligne.
            if(on) Text(label,style=fonts.titleSmall,color=ink,maxLines=1) }
    }
}

/** Choix parmi quelques valeurs. Le repère vert glisse sous l’option choisie. */
@Composable
fun Choices(labels:List<String>,index:Int,choose:(Int)->Unit) {
    val touch=rememberTouch()
    val at by animateFloatAsState(index.toFloat(),if(Motion.current) spring(.78f,420f) else snap(),label="choix")
    val count=labels.size
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).border(1.dp,colors.outlineVariant,MaterialTheme.shapes.medium)
        .drawBehind { val w=size.width/count; drawRect(Leaf,Offset(w*at,0f),Size(w,size.height)) }) {
        labels.forEachIndexed { i,name ->
            Box(Modifier.weight(1f).selectable(i==index,role=Role.Tab) {touch.tick();choose(i)}.heightIn(min=46.dp).padding(horizontal=3.dp,vertical=4.dp),contentAlignment=Alignment.Center) {
                Text(name,style=fonts.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(i==index) OnLeaf else colors.onSurfaceVariant)
            }
        }
    }
}
/** Champ de saisie d’une ligne, avec son icône. */
@Composable
internal fun Field(value:String,hint:String,change:(String)->Unit,modifier:Modifier=Modifier,icon:Glyph?=null,name:String?=null,hidden:Boolean=false,grab:Boolean=false,end:@Composable ()->Unit={}) {
    // [grab] : prend la saisie à l’apparition, seulement quand tu viens de demander ce champ.
    val requester=remember { androidx.compose.ui.focus.FocusRequester() }
    if(grab) LaunchedEffect(Unit) { requester.requestFocus() }
    var focused by remember { mutableStateOf(false) }
    val line by animateColorAsState(if(focused) Leaf else colors.outlineVariant,label="champ")
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).border(1.dp,line,MaterialTheme.shapes.medium)
        .heightIn(min=50.dp).padding(start=14.dp),verticalAlignment=Alignment.CenterVertically) {
        if(icon!=null) Mark(icon,colors.onSurfaceVariant,17.dp)
        androidx.compose.foundation.text.BasicTextField(value,change,Modifier.weight(1f).focusRequester(requester).onFocusChanged { focused=it.isFocused }.semantics { if(name!=null) contentDescription=name }.padding(horizontal=if(icon!=null) 11.dp else 0.dp,vertical=13.dp),
            singleLine=true,visualTransformation=if(hidden) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions=if(hidden) androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Password) else androidx.compose.foundation.text.KeyboardOptions.Default,textStyle=fonts.bodyLarge.copy(color=colors.onSurface),cursorBrush=androidx.compose.ui.graphics.SolidColor(Leaf)) { inner ->
            Box { if(value.isEmpty()) Text(hint,style=fonts.bodyLarge,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis); inner() }
        }
        end()
    }
}
