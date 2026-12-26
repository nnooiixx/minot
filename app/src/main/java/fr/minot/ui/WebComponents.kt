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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.minot.ui.theme.Ember
import fr.minot.web.*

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
        if(draft.isBlank()) "Pour cet envoi · Recherche DuckDuckGo ou lecture d’un lien HTTPS"
        else when(val route=plan(draft)) {
            is WebPlan.Pages -> if(route.urls.size==1) "Lecture directe · "+route.urls.first().host
                else "Lecture directe de "+route.urls.size+" pages · Aucune recherche"
            is WebPlan.Search -> "Ce message seul sera envoyé à DuckDuckGo."
            is WebPlan.Invalid -> route.reason
        }
    }
    Text(hint,Modifier.padding(start=12.dp,end=12.dp,top=6.dp),color=colors.onSurfaceVariant,style=fonts.bodySmall)
}

private fun openPage(context:Context, address:String) {
    val page=publicUrl(address) ?: return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(page.toString())).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch(_:RuntimeException) {
        Toast.makeText(context,"Impossible d’ouvrir le navigateur",Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun WebSources(message:ChatMessage) {
    val context=LocalContext.current
    val sources=message.sources
    val browser=remember(message.text,sources.isEmpty()) {
        if(sources.isEmpty()) (plan(message.text) as? WebPlan.Search)?.let {searchPage(it.query,true).toString()} else null
    }
    var expanded by remember(message.id) { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxWidth().padding(top=10.dp).clip(MaterialTheme.shapes.large)
        .background(colors.surfaceContainer).padding(horizontal=14.dp,vertical=10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Pixel(Sprite.GLOBE,Modifier.size(20.dp))
            Text(when(sources.size) {
                0 -> "Web"
                1 -> "1 page lue"
                else -> sources.size.toString()+" pages lues"
            },style=fonts.titleSmall)
        }
        message.notice?.let {
            Text(it,Modifier.padding(top=6.dp),style=fonts.bodyMedium,color=colors.onSurfaceVariant)
        }
        if(browser!=null)TextButton(onClick={openPage(context,browser)}) { Text("Chercher dans le navigateur") }
        sources.forEachIndexed { index,source ->
            if(index!=0) HorizontalDivider(color=colors.outlineVariant)
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .clickable(onClickLabel=if(expanded==index)"Masquer l’extrait" else "Lire l’extrait") {
                    expanded=if(expanded==index) -1 else index
                }.heightIn(min=54.dp).padding(vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("["+(index+1)+"]",color=colors.primary,style=fonts.titleSmall)
                Column(Modifier.weight(1f)) {
                    Text(source.host,style=fonts.bodySmall,color=colors.onSurfaceVariant)
                    Text(source.title,style=fonts.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
                Text(if(expanded==index)"−" else "+",style=fonts.titleLarge,color=colors.onSurfaceVariant)
            }
            if(expanded==index) {
                SelectionContainer {
                    Text(source.excerpt,style=fonts.bodyMedium,color=colors.onSurface)
                }
                TextButton(onClick={openPage(context,source.url)}) { Text("Ouvrir la page") }
            }
        }
    }
}
