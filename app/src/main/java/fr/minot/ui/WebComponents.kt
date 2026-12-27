package fr.minot.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.minot.ui.theme.Ember
import fr.minot.web.*

@Composable
internal fun ThinkSwitch(on:Boolean, enabled:Boolean, change:(Boolean)->Unit) = Box(Modifier.heightIn(min=48.dp).padding(start=6.dp).clip(CircleShape)
    .semantics { contentDescription="Réfléchir avant de répondre" }.toggleable(value=on,enabled=enabled,role=Role.Switch,onValueChange=change),contentAlignment=Alignment.Center) {
    val ink=if(on) Color(0xFF251408) else colors.onSurface
    Row(Modifier.background(if(on) Ember else Color.Transparent,CircleShape).border(1.dp,if(on) Ember else colors.outlineVariant,CircleShape).padding(vertical=8.dp,horizontal=11.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) { Mark(Glyph.BRAIN,ink,17.dp); Text("Réfléchir",style=fonts.titleSmall,color=ink,maxLines=1) }
}

/** Le raisonnement reste replié : il aide à vérifier, pas à lire la réponse. */
@Composable
internal fun Thought(text:String) {
    var open by androidx.compose.runtime.remember(text) { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min=48.dp).clip(CircleShape).clickable { open=!open },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Mark(Glyph.BRAIN,colors.secondary,15.dp)
            Text(if(open) "Masquer la réflexion" else "Voir la réflexion",style=fonts.bodySmall,color=colors.secondary)
        }
        if(open) Text(text,Modifier.padding(bottom=10.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant)
    }
}

@Composable
internal fun WebSwitch(on:Boolean, enabled:Boolean, change:(Boolean)->Unit) {
    val background by animateColorAsState(if(on) Ember else Color.Transparent,label="Web")
    Box(Modifier.heightIn(min=48.dp).clip(CircleShape)
        .toggleable(value=on,enabled=enabled,role=Role.Switch,onValueChange=change),
        contentAlignment=Alignment.Center) {
        Row(Modifier.background(background,CircleShape)
            .border(1.dp,if(on) Ember else colors.outlineVariant,CircleShape)
            .padding(vertical=8.dp,horizontal=11.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Pixel(Sprite.GLOBE,Modifier.size(19.dp))
            Text("Web",style=fonts.titleSmall,color=if(on) Color(0xFF251408) else colors.onSurface)
        }
    }
}

@Composable
internal fun WebHint(draft:String) {
    val hint=remember(draft) {
        if(draft.isBlank()) "Pour cet envoi · Recherche sur le Web ou lecture d’un lien HTTPS"
        else when(val route=plan(draft)) {
            is WebPlan.Pages -> if(route.urls.size==1) "Lecture directe · "+route.urls.first().host
                else "Lecture directe de "+route.urls.size+" pages · Aucune recherche"
            is WebPlan.Search -> "Seul ce message part vers le moteur de recherche."
            is WebPlan.Invalid -> route.reason
        }
    }
    Text(hint,Modifier.padding(start=12.dp,end=12.dp,top=6.dp),color=colors.onSurfaceVariant,style=fonts.bodySmall)
}

internal fun openPage(context:Context, address:String) {
    val page=publicUrl(address) ?: return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(page.toString())).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch(_:RuntimeException) {
        Toast.makeText(context,"Impossible d’ouvrir le navigateur",Toast.LENGTH_SHORT).show()
    }
}

/** Demande d’accord : rien ne quitte le téléphone avant ta réponse. */
@Composable
internal fun WebConsent(ask:WebAsk, answer:(agree:Boolean,always:Boolean)->Unit) {
    val touch=rememberTouch()
    val pages=remember(ask.text) { (plan(ask.text) as? WebPlan.Pages)?.urls?.joinToString(", ") { it.host } }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer)
        .border(1.dp,Ember,MaterialTheme.shapes.large).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Pixel(Sprite.GLOBE,Modifier.size(26.dp))
            Text(if(pages==null)"Chercher sur le Web ?" else "Ouvrir ce lien ?",style=fonts.titleMedium)
        }
        Text("« "+ask.text.take(160)+(if(ask.text.length>160)"…" else "")+" »",style=fonts.bodyMedium)
        Text(if(pages==null)"Ces mots seront envoyés à un moteur de recherche. Le reste de la discussion ne quitte pas ton téléphone."
            else "Minot lira directement "+pages+". Ce site verra ton adresse IP.",style=fonts.bodySmall,color=colors.onSurfaceVariant)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={touch.confirm();answer(true,false)},colors=ButtonDefaults.buttonColors(Ember,Color(0xFF251408))) { Text(if(pages==null)"Chercher" else "Ouvrir") }
            TextButton(onClick={answer(false,false)}) { Text("Répondre sans") }
        }
        TextButton(onClick={answer(true,true)},contentPadding=PaddingValues(0.dp)) { Text("Toujours autoriser",style=fonts.bodySmall) }
    }
}

private fun frenchDate(date:String):String = runCatching {
    val day=java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.ROOT).parse(date)!!
    java.text.SimpleDateFormat("d MMM yyyy",java.util.Locale.FRANCE).format(day)
}.getOrDefault(date)

@Composable
private fun SiteIcon(source:Source) {
    val image=remember(source.icon) {
        source.icon?.let { runCatching {
            val bytes=android.util.Base64.decode(it,android.util.Base64.DEFAULT)
            val size=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,size)
            if(size.outWidth !in 1..1024 || size.outHeight !in 1..1024) null
            else android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()
        }.getOrNull() }
    }
    Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(colors.surfaceVariant),contentAlignment=Alignment.Center) {
        if(image!=null) Image(image,null,Modifier.size(18.dp))
        else Text(source.host.take(1).uppercase(),style=fonts.titleSmall,color=colors.primary)
    }
}

/** [focus] ouvre la source dont le numéro vient d’être touché dans la réponse. */
@Composable
internal fun WebSources(message:ChatMessage, focus:Int=0, compare:(()->Unit)?=null) {
    val context=LocalContext.current
    val touch=rememberTouch()
    val sources=message.sources
    val browser=remember(message.text,sources.isEmpty()) {
        if(sources.isNotEmpty()) null else when(val route=plan(message.text)) {
            is WebPlan.Search -> "Chercher dans le navigateur" to searchPage(searchTerms(route.query),true).toString()
            is WebPlan.Pages -> "Ouvrir dans le navigateur" to route.urls.first().toString()
            is WebPlan.Invalid -> null
        }
    }
    var expanded by remember(message.id) { mutableIntStateOf(-1) }
    LaunchedEffect(focus) { if(focus>0) expanded=(focus-1)%100 }
    Column(Modifier.fillMaxWidth().padding(top=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Pixel(Sprite.GLOBE,Modifier.size(20.dp))
            Text(when(sources.size) {
                0 -> "Web"
                1 -> "1 page lue"
                else -> sources.size.toString()+" pages lues"
            },Modifier.weight(1f),style=fonts.titleSmall)
            if(sources.size>1 && compare!=null) TextButton(onClick={touch.tick();compare()}) { Text("Comparer") }
        }
        message.notice?.let {
            Text(it,style=fonts.bodyMedium,color=colors.onSurfaceVariant)
        }
        if(browser!=null)TextButton(onClick={openPage(context,browser.second)}) { Text(browser.first) }
        sources.forEachIndexed { index,source ->
            val open=expanded==index
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer)
                .border(1.dp,if(open) colors.primary else colors.outlineVariant,MaterialTheme.shapes.medium)
                .clickable(onClickLabel=if(open)"Masquer l’extrait" else "Lire l’extrait") { touch.tick(); expanded=if(open) -1 else index }
                .padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                    SiteIcon(source)
                    Text(source.host,Modifier.weight(1f),style=fonts.bodySmall,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(source.date?.let(::frenchDate) ?: "Sans date",style=fonts.bodySmall,color=colors.onSurfaceVariant)
                    Text((index+1).toString(),Modifier.clip(RoundedCornerShape(6.dp)).background(colors.primaryContainer).padding(horizontal=7.dp,vertical=1.dp),
                        color=colors.primary,style=fonts.titleSmall)
                }
                Text(source.title,style=fonts.titleSmall,maxLines=if(open) 6 else 2,overflow=TextOverflow.Ellipsis)
                if(open) {
                    SelectionContainer { Text(source.excerpt,style=fonts.bodyMedium,color=colors.onSurface) }
                    TextButton(onClick={openPage(context,source.url)},contentPadding=PaddingValues(0.dp)) { Text("Ouvrir la page") }
                }
            }
        }
    }
}
