package fr.minot.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.minot.ui.theme.*
import kotlinx.coroutines.launch

private data class Prompt(val art:Sprite,val name:String,val draft:String)
private val prompts=listOf(
    Prompt(Sprite.IDEA,"Trouver des idées","Propose-moi cinq idées pour "),
    Prompt(Sprite.WRITE,"Reformuler","Reformule ce texte de façon claire et naturelle :\n"),
    Prompt(Sprite.COMPASS,"Découvrir","Explique-moi simplement, avec un exemple, "),
    Prompt(Sprite.CODE,"Coder","Aide-moi à écrire un programme qui ")
)

@Composable
fun ChatPage(chat:ChatViewModel,state:ChatUiState,voice:VoiceViewModel,mic:VoiceState,
             selected:ModelUiState?,speech:ModelUiState?,draft:String,edit:(String)->Unit,
             online:Boolean,setOnline:(Boolean)->Unit,
             menu:()->Unit,fresh:()->Unit,models:()->Unit,voices:()->Unit,transfer:()->Unit) {
    val focus=LocalFocusManager.current
    val field=remember { FocusRequester() }
    var cursor by remember(state.current.id) { mutableStateOf(TextFieldValue(draft,TextRange(draft.length))) }
    val fieldValue = if (cursor.text == draft) cursor else TextFieldValue(draft,TextRange(draft.length))
    val typing=mic.mode==Mic.Idle
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if(allowed && speech?.downloaded==true) voice.start(speech.model) else voice.denied()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.cancel() }
    fun speak() {
        focus.clearFocus()
        if(speech?.downloaded!=true) voices() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun send() {
        if(!online && selected?.downloaded!=true) { models();return }
        if(chat.send(draft,online=online)) { setOnline(false);cursor=TextFieldValue(); edit("");focus.clearFocus() }
    }
    fun fill(text:String) {
        cursor=TextFieldValue(text,TextRange(text.length))
        edit(text)
        field.requestFocus()
    }
    val empty=state.current.messages.isEmpty()
    val downloading=selected?.downloading==true
    val installed=selected?.downloaded==true
    val fullName=selected?.model?.name ?: "Modèles"
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Action(Glyph.MENU,"Menu",typing,perform=menu)
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                Row(Modifier.clip(CircleShape).clickable(enabled=typing,onClick=models)
                    .heightIn(min=48.dp).padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    if(!empty)Pixel(Sprite.MINOT,Modifier.size(24.dp))
                    Text(if(installed) fullName else "Minot",style=fonts.titleMedium,maxLines=1,
                        overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
                    Mark(Glyph.DOWN,colors.onSurfaceVariant,17.dp)
                }
            }
            Action(Glyph.NEW,"Nouvelle discussion",typing && !state.busy,perform=fresh)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if(empty) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),
                    verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(20.dp))
                    Mascot(Modifier.size(90.dp))
                    Spacer(Modifier.height(21.dp))
                    Text("On parle de quoi ?",style=fonts.headlineMedium)
                    Spacer(Modifier.height(9.dp))
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if(installed) colors.secondary else Ember))
                        Text(if(installed)"Sur ton téléphone" else if(downloading)"Préparation de "+fullName else "Choisis ton modèle pour commencer",
                            style=fonts.bodyMedium,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(34.dp))
                    if(!installed && selected!=null) {
                        SetupModel(selected,models,transfer)
                    } else {
                        prompts.chunked(2).forEach { pair ->
                            Row(Modifier.widthIn(max=450.dp).fillMaxWidth().padding(vertical=4.dp),
                                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                pair.forEach { p ->
                                    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                        .background(colors.surface).border(1.dp,colors.outlineVariant,MaterialTheme.shapes.medium)
                                        .clickable(enabled=typing){fill(p.draft)}.padding(14.dp)) {
                                        Pixel(p.art,Modifier.size(25.dp))
                                        Spacer(Modifier.height(10.dp))
                                        Text(p.name,style=fonts.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                }
            } else key(state.current.id) {
                Messages(state,typing,{ setOnline(false);fill(it) }) { request ->
                    when {
                        request.web && request.sources.isEmpty() -> { setOnline(true);fill(request.text) }
                        installed -> chat.send(request.text,retry=true)
                        else -> models()
                    }
                }
            }
        }
        val error=mic.error ?: state.error
        if(error!=null)Row(Modifier.padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(error,Modifier.weight(1f),style=fonts.bodyMedium,color=colors.error,maxLines=4,overflow=TextOverflow.Ellipsis)
            Action(Glyph.CLOSE,"Fermer l’erreur"){chat.dismissError();voice.reset()}
        }
        if(!installed && !empty)TextButton(onClick=models,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Choisir un modèle")}
        Column(Modifier.padding(start=13.dp,end=13.dp,bottom=10.dp).fillMaxWidth()
            .clip(RoundedCornerShape(27.dp)).background(colors.surfaceContainer)
            .border(1.dp,colors.outlineVariant,RoundedCornerShape(27.dp)).padding(8.dp)) {
            if(!typing) {
                VoiceBar(mic,voice::cancel,voice::finish)
            } else {
                if(online)WebHint(draft)
                BasicTextField(fieldValue,{ cursor=it; edit(it.text) },
                    Modifier.fillMaxWidth().focusRequester(field).padding(horizontal=12.dp,vertical=9.dp),
                    textStyle=fonts.bodyLarge.copy(color=colors.onSurface),maxLines=5,
                    cursorBrush=SolidColor(Ember)) { inner ->
                    Box { if(draft.isEmpty())Text("Écris à Minot…",style=fonts.bodyLarge,color=colors.onSurfaceVariant);inner() }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Row(Modifier.clip(CircleShape).clickable(onClick=models)
                        .padding(horizontal=11.dp).heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Pixel(selected?.model?.picture() ?: Sprite.MOUNTAIN,Modifier.size(24.dp))
                        Text(if(installed || empty) "Modèles" else fullName,
                            style=fonts.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
                    }
                    }
                    WebSwitch(online,!state.busy,setOnline)
                    Action(Glyph.MIC,"Dicter un message",!state.busy,perform=::speak)
                    if(state.busy) Action(Glyph.STOP,"Arrêter",tint=colors.background,fill=colors.onSurface,perform=chat::stop)
                    else Action(Glyph.SEND,"Envoyer",draft.isNotBlank(),
                        tint=Color(0xFF251408),fill=if(draft.isNotBlank())Ember else colors.surfaceVariant,perform=::send)
                }
            }
        }
    }
}

@Composable
private fun SetupModel(item:ModelUiState,browse:()->Unit,transfer:()->Unit) {
    Column(Modifier.widthIn(max=420.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(colors.surface).border(1.dp,colors.outlineVariant,MaterialTheme.shapes.large).padding(17.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick=browse).heightIn(min=48.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Pixel(item.model.picture(),Modifier.size(45.dp))
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(item.model.name,style=fonts.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(if(item.downloading)formatBytes(item.downloadedBytes)+" / "+formatBytes(item.model.sizeBytes)
                    else "Choisir un autre modèle",style=fonts.bodyMedium,color=colors.onSurfaceVariant)
            }
            Mark(Glyph.NEXT,colors.onSurfaceVariant,18.dp)
        }
        if(item.error!=null)Text(item.error,style=fonts.bodySmall,color=colors.error)
        if(item.downloading) {
            Meter(item.progress)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(item.progress.toString()+" %",style=fonts.titleMedium,modifier=Modifier.weight(1f))
                TextButton(onClick=transfer){Text("Mettre en pause")}
            }
        } else Primary((if(item.downloadedBytes>0L)"Reprendre" else "Télécharger")+" · "+formatBytes(item.model.sizeBytes),
            Glyph.DOWNLOAD,click=transfer)
    }
}

@Composable
private fun VoiceBar(state:VoiceState,cancel:()->Unit,finish:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=66.dp),verticalAlignment=Alignment.CenterVertically) {
        Action(Glyph.CLOSE,"Annuler la dictée",perform=cancel)
        Pixel(Sprite.MIC,Modifier.size(27.dp))
        Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
            Text(when(state.mode){
                Mic.Transcribing -> "Transcription…"
                Mic.Listening -> "Je t’écoute"
                else -> "Ouverture du micro…"
            },style=fonts.titleMedium)
            if(state.mode==Mic.Listening)Text(state.seconds.toString()+" s / 90 s",style=fonts.bodySmall)
        }
        if(state.mode==Mic.Listening)Action(Glyph.CHECK,"Transcrire",tint=colors.background,fill=colors.onSurface,perform=finish)
        else CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp),strokeWidth=2.dp)
    }
}

@Composable
private fun Messages(state:ChatUiState,typing:Boolean,edit:(String)->Unit,retry:(ChatMessage)->Unit) {
    val messages=state.current.messages
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    val latest=messages.last()
    val jump by remember { derivedStateOf { list.firstVisibleItemIndex>0 || list.firstVisibleItemScrollOffset>180 } }
    LaunchedEffect(messages.size) { if(latest.fromUser || !jump) list.scrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(),state=list,reverseLayout=true,
            contentPadding=PaddingValues(horizontal=18.dp,vertical=14.dp),
            verticalArrangement=Arrangement.spacedBy(18.dp,Alignment.Bottom)) {
            if (state.busy && latest.fromUser) item(key="thinking") {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Mascot(Modifier.size(31.dp))
                    Text(state.webStatus ?: if(state.loading)"Chargement du modèle…" else "Minot réfléchit…",color=colors.onSurfaceVariant,style=fonts.bodyMedium)
                }
            }
            items(messages.asReversed(),key={it.id}) { m ->
                Column(Modifier.fillMaxWidth(),horizontalAlignment=if(m.fromUser) Alignment.End else Alignment.Start) {
                    if(!m.fromUser)Row(Modifier.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Pixel(Sprite.MINOT,Modifier.size(26.dp))
                        Text("Minot",Modifier.padding(start=8.dp),style=fonts.titleMedium)
                    }
                    val bubble=if(m.fromUser)Modifier.fillMaxWidth(.90f).wrapContentWidth(Alignment.End)
                        .clip(RoundedCornerShape(19.dp,19.dp,5.dp,19.dp)).background(colors.surfaceVariant)
                        .padding(horizontal=16.dp,vertical=11.dp) else Modifier
                    SelectionContainer(modifier=bubble) {
                        Text(remember(m.text){ if(m.fromUser) AnnotatedString(m.text) else formatted(m.text) },
                            style=fonts.bodyLarge,color=colors.onSurface)
                    }
                    if(m.web && (m.id!=latest.id || state.webStatus==null)) WebSources(m)
                    if(!state.busy || m.id!=latest.id)Row {
                        Action(Glyph.COPY,"Copier",tint=colors.onSurfaceVariant){
                            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Minot",m.text))
                            if(android.os.Build.VERSION.SDK_INT<33) Toast.makeText(context,"Message copié",Toast.LENGTH_SHORT).show()
                        }
                        if(m.fromUser)Action(Glyph.EDIT,"Reprendre dans le brouillon",typing,colors.onSurfaceVariant){edit(m.text)}
                        if(m.id==latest.id && !state.busy)Action(Glyph.REFRESH,if(m.web && m.sources.isEmpty())"Reprendre la recherche" else "Réessayer",typing,colors.onSurfaceVariant){
                            messages.lastOrNull{it.fromUser}?.let {retry(it)}
                        }
                    }
                }
            }
        }
        if(jump)Box(Modifier.align(Alignment.BottomCenter)){
            Action(Glyph.DOWN,"Dernier message",fill=colors.surfaceVariant){scope.launch{list.animateScrollToItem(0)}}
        }
    }
}
private val inlineTokens=Regex("([*][*].+?[*][*]|`[^`]+`)")
internal fun formatted(value:String)=buildAnnotatedString {
    var code=false
    value.lines().forEachIndexed { index,raw ->
        if(raw.startsWith("```")) {code=!code;return@forEachIndexed}
        if(index>0 && length>0)append("\n")
        if(code)withStyle(SpanStyle(fontFamily=FontFamily.Monospace,fontSize=14.sp)){append(raw)}
        else {
            val line=if(raw.startsWith("- ")) "• "+raw.drop(2) else raw
            val title=line.startsWith("#")
            val body=if(title)line.trimStart('#',' ') else line
            if(title)pushStyle(SpanStyle(fontWeight=FontWeight.Bold,fontSize=18.sp))
            var cursor=0
            inlineTokens.findAll(body).forEach { token ->
                append(body.substring(cursor,token.range.first))
                if(token.value.startsWith("*"))withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(token.value.drop(2).dropLast(2))}
                else withStyle(SpanStyle(fontFamily=FontFamily.Monospace)){append(token.value.drop(1).dropLast(1))}
                cursor=token.range.last+1
            }
            append(body.drop(cursor))
            if(title)pop()
        }
    }
}
