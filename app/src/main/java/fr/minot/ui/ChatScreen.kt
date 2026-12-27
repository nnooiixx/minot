package fr.minot.ui

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import fr.minot.memory.Attachment
import fr.minot.memory.Kind
import fr.minot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Prompt(val art:Sprite,val name:String,val draft:String)
private val prompts=listOf(
    Prompt(Sprite.IDEA,"Trouver des idées","Propose-moi cinq idées pour "),
    Prompt(Sprite.WRITE,"Reformuler","Reformule ce texte de façon claire et naturelle :\n"),
    Prompt(Sprite.COMPASS,"Découvrir","Explique-moi simplement, avec un exemple, "),
    Prompt(Sprite.CODE,"Coder","Aide-moi à écrire un programme qui ")
)

/** Actions de l’écran de chat qui mènent ailleurs. */
class ChatRoutes(val menu:()->Unit,val fresh:()->Unit,val models:()->Unit,val vision:()->Unit,val voices:()->Unit,
                 val transfer:()->Unit,val camera:()->Unit,val call:()->Unit,val shelf:()->Unit)

@Composable
fun ChatPage(chat:ChatViewModel,state:ChatUiState,voice:VoiceViewModel,mic:VoiceState,
             selected:ModelUiState?,speech:ModelUiState?,draft:String,edit:(String)->Unit,
             online:Boolean,setOnline:(Boolean)->Unit,go:ChatRoutes) {
    val focus=LocalFocusManager.current
    val touch=rememberTouch()
    val field=remember { FocusRequester() }
    var cursor by remember(state.current.id) { mutableStateOf(TextFieldValue(draft,TextRange(draft.length))) }
    val fieldValue = if (cursor.text == draft) cursor else TextFieldValue(draft,TextRange(draft.length))
    val typing=mic.mode==Mic.Idle
    val app=LocalContext.current.applicationContext as MinotApplication
    val options by app.settings.options.collectAsStateWithLifecycle()
    val shelf=app.shelf.docs.collectAsStateWithLifecycle().value.size
    var adding by remember { mutableStateOf(false) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if(allowed && speech?.downloaded==true) voice.start(speech.model) else voice.denied()
    }
    val photos=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { it.forEach(chat::attach) }
    val documents=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { it.take(3).forEach(chat::attach) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.cancel() }
    LaunchedEffect(state.replying) { if(!state.replying && state.current.messages.lastOrNull()?.fromUser==false) touch.tick() }
    fun speak() {
        focus.clearFocus()
        touch.tick()
        if(speech?.downloaded!=true) go.voices() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun send() {
        if(!online && selected?.downloaded!=true) { go.models();return }
        if(chat.send(draft,online=online)) { touch.confirm();setOnline(false);cursor=TextFieldValue(); edit("");focus.clearFocus() }
    }
    fun fill(text:String) {
        cursor=TextFieldValue(text,TextRange(text.length))
        edit(text)
        field.requestFocus()
    }
    val empty=state.current.messages.isEmpty() && state.ask==null && state.action==null
    val downloading=selected?.downloading==true
    val installed=selected?.downloaded==true
    val fullName=if(options.auto) "Auto"+(state.loaded?.let { id -> app.modelManager.models.firstOrNull { it.id==id } }?.let { " · "+it.name } ?: "") else selected?.model?.name ?: "Modèles"
    val sees=selected?.model?.vision==true || options.auto && app.modelManager.models.any { it.vision && app.modelManager.isDownloaded(it) }
    val private=state.current.private
    val ready=draft.isNotBlank() || state.attached.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Action(Glyph.MENU,"Menu",typing,perform=go.menu)
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                Row(Modifier.clip(CircleShape).clickable(enabled=typing,onClick=go.models)
                    .heightIn(min=48.dp).padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    if(private) Mark(Glyph.LOCK,colors.primary,16.dp) else if(!empty)Pixel(Sprite.MINOT,Modifier.size(24.dp))
                    Text(if(private)"Discussion privée" else if(installed) fullName else "Minot",style=fonts.titleMedium,maxLines=1,
                        overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
                    state.accelerator?.takeIf { !private }?.let { Caption(it.label+if(state.filled>0 && !empty) " · ${state.filled} %" else "",colors.secondary) }
                    Mark(Glyph.DOWN,colors.onSurfaceVariant,17.dp)
                }
            }
            Action(Glyph.NEW,"Nouvelle discussion",typing && !state.busy,perform=go.fresh)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if(empty) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),
                    verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(20.dp))
                    Mascot(Modifier.size(90.dp),mascotMood(state,mic,draft.isNotEmpty()))
                    Spacer(Modifier.height(21.dp))
                    Text(if(private)"Rien ne sera gardé." else "On parle de quoi ?",style=fonts.headlineMedium)
                    Spacer(Modifier.height(9.dp))
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if(installed) colors.secondary else Ember))
                        Text(if(private)"Effacée dès que tu la quittes" else if(installed)"Sur ton téléphone" else if(downloading)"Préparation de "+fullName else "Choisis ton modèle pour commencer",
                            style=fonts.bodyMedium,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(34.dp))
                    if(!installed && selected!=null) {
                        SetupModel(selected,go.models,go.transfer)
                    } else {
                        prompts.chunked(2).forEach { pair ->
                            Row(Modifier.widthIn(max=450.dp).fillMaxWidth().padding(vertical=4.dp),
                                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                pair.forEach { p ->
                                    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                        .background(colors.surface).border(1.dp,colors.outlineVariant,MaterialTheme.shapes.medium)
                                        .clickable(enabled=typing){touch.tick();fill(p.draft)}.padding(14.dp)) {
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
                Messages(chat,state,typing,{ setOnline(false);fill(it) }) { request ->
                    when {
                        request.web && request.sources.isEmpty() -> { setOnline(true);fill(request.text) }
                        installed -> chat.send(request.text,retry=true)
                        else -> go.models()
                    }
                }
            }
        }
        state.care?.let { Text(it,Modifier.padding(horizontal=20.dp,vertical=4.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant) }
        val error=mic.error ?: state.error
        if(error!=null)Row(Modifier.padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically) {
            LaunchedEffect(error) { touch.reject() }
            Text(error,Modifier.weight(1f),style=fonts.bodyMedium,color=colors.error,maxLines=5,overflow=TextOverflow.Ellipsis)
            Action(Glyph.CLOSE,"Fermer l’erreur"){chat.dismissError();voice.reset()}
        }
        if(!installed && !empty)TextButton(onClick=go.models,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Choisir un modèle")}
        Column(Modifier.padding(start=13.dp,end=13.dp,bottom=10.dp).fillMaxWidth()
            .clip(RoundedCornerShape(27.dp)).background(colors.surfaceContainer)
            .border(1.dp,if(private) colors.primary else colors.outlineVariant,RoundedCornerShape(27.dp)).padding(8.dp)) {
            if(!typing) {
                VoiceBar(mic,voice::cancel){touch.confirm();voice.finish()}
            } else {
                if(online)WebHint(draft)
                if(state.attached.isNotEmpty() || state.reading>0) PendingFiles(state,chat::detach)
                if(state.attached.any { it.kind==Kind.IMAGE } && installed && !sees)
                    Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("Ce modèle lit seulement le texte des images.",Modifier.weight(1f),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                        TextButton(onClick=go.vision) { Text("Modèles Vision",style=fonts.bodySmall) }
                    }
                BasicTextField(fieldValue,{ cursor=it; edit(it.text) },
                    Modifier.fillMaxWidth().focusRequester(field).semantics { contentDescription="Message" }.padding(horizontal=12.dp,vertical=9.dp),
                    textStyle=fonts.bodyLarge.copy(color=colors.onSurface),maxLines=5,
                    cursorBrush=SolidColor(Ember)) { inner ->
                    Box { if(draft.isEmpty())Text("Écris à Minot…",style=fonts.bodyLarge,color=colors.onSurfaceVariant);inner() }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box {
                        Action(Glyph.PLUS,"Ajouter une photo ou un document",!state.busy) { touch.tick();adding=true }
                        DropdownMenu(adding,{adding=false},containerColor=colors.surfaceContainerHigh) {
                            Attach(Glyph.CAMERA,"Appareil photo") { adding=false;focus.clearFocus();go.camera() }
                            Attach(Glyph.IMAGE,"Photo ou capture d’écran") { adding=false;photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            Attach(Glyph.FILE,"Document") { adding=false;documents.launch(arrayOf("application/pdf","text/*","application/json",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document","image/*")) }
                            Attach(Glyph.BOOKS,"Bibliothèque de documents") { adding=false;focus.clearFocus();go.shelf() }
                        }
                    }
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        if(shelf>0) ShelfSwitch(options.shelf,!state.busy) { on -> touch.tick();app.settings.update { it.copy(shelf=on) } }
                        WebSwitch(online,!state.busy){touch.tick();setOnline(it)}
                        if(state.thinks) ThinkSwitch(options.think,!state.busy) { on -> touch.tick();app.settings.update { it.copy(think=on) } }
                    }
                    Action(Glyph.MIC,"Dicter un message",!state.busy,perform=::speak)
                    when {
                        state.busy -> Action(Glyph.STOP,"Arrêter",tint=colors.background,fill=colors.onSurface){touch.tick();chat.stop()}
                        ready -> Action(Glyph.SEND,"Envoyer",state.reading==0,tint=Color(0xFF251408),fill=Ember,perform=::send)
                        else -> Action(Glyph.CALL,"Parler avec Minot",tint=Color(0xFF251408),fill=Ember){touch.confirm();focus.clearFocus();go.call()}
                    }
                }
            }
        }
    }
}

internal fun mascotMood(state:ChatUiState, mic:VoiceState, typing:Boolean=false):Mood = when {
    state.paused -> Mood.HOT
    state.error!=null || mic.error!=null -> Mood.SAD
    mic.mode==Mic.Listening || mic.mode==Mic.Starting -> Mood.LISTENING
    state.busy || mic.mode==Mic.Transcribing || state.reading>0 -> Mood.THINKING
    typing -> Mood.HAPPY
    java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 1..5 -> Mood.SLEEPY
    else -> Mood.IDLE
}

@Composable
private fun Attach(glyph:Glyph,label:String,click:()->Unit) = DropdownMenuItem(text={Text(label,style=fonts.titleSmall)},onClick=click,leadingIcon={Mark(glyph)})

@Composable
private fun PendingFiles(state:ChatUiState,remove:(Attachment)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=6.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        state.attached.forEach { file ->
            Row(Modifier.clip(MaterialTheme.shapes.small).background(colors.surfaceVariant).padding(start=8.dp),verticalAlignment=Alignment.CenterVertically) {
                if(file.kind==Kind.IMAGE) Thumb(file,Modifier.size(38.dp).clip(RoundedCornerShape(8.dp))) else Mark(Glyph.FILE)
                Column(Modifier.widthIn(max=150.dp).padding(start=8.dp)) {
                    Text(file.name,style=fonts.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(file.kind==Kind.IMAGE && file.text.isNotBlank()) Text("Texte détecté",style=fonts.labelSmall,color=colors.secondary)
                    if(file.pages>1) Text(file.pages.toString()+" pages",style=fonts.labelSmall,color=colors.onSurfaceVariant)
                }
                Action(Glyph.CLOSE,"Retirer "+file.name,!state.busy,colors.onSurfaceVariant){remove(file)}
            }
        }
        if(state.reading>0) Row(Modifier.heightIn(min=48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp); Text("Lecture…",style=fonts.bodySmall)
        }
    }
}

/** Image déchiffrée en mémoire, jamais copiée sur le disque. */
@Composable
private fun Thumb(file:Attachment,modifier:Modifier) {
    val app=LocalContext.current.applicationContext as MinotApplication
    val image by produceState<ImageBitmap?>(null,file.key) {
        value=withContext(Dispatchers.Default) { app.history.fetch(file.key)?.let { BitmapFactory.decodeByteArray(it,0,it.size)?.asImageBitmap() } }
    }
    Box(modifier.background(colors.surfaceVariant)) { image?.let { Image(it,file.name,Modifier.matchParentSize(),contentScale=ContentScale.Crop) } }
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
                Text(if(item.waiting)"En attente du réseau" else if(item.downloading)formatBytes(item.downloadedBytes)+" / "+formatBytes(item.model.sizeBytes)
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
private fun Messages(chat:ChatViewModel,state:ChatUiState,typing:Boolean,edit:(String)->Unit,retry:(ChatMessage)->Unit) {
    val messages=state.current.messages
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    val touch=rememberTouch()
    val latest=messages.lastOrNull()
    // Numéro de la source touchée, par message. Le compteur permet de rouvrir la même.
    val focused=remember { mutableStateMapOf<Long,Int>() }
    val jump by remember { derivedStateOf { list.firstVisibleItemIndex>0 || list.firstVisibleItemScrollOffset>180 } }
    LaunchedEffect(messages.size,state.ask,state.action) { if(latest?.fromUser!=false || state.ask!=null || state.action!=null || !jump) list.scrollToItem(0) }
    if(state.busy) {
        // Une veille au milieu d’une longue lecture ralentirait le modèle ou l’arrêterait.
        val view=androidx.compose.ui.platform.LocalView.current
        DisposableEffect(view) { view.keepScreenOn=true; onDispose { view.keepScreenOn=false } }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(),state=list,reverseLayout=true,
            contentPadding=PaddingValues(horizontal=18.dp,vertical=14.dp),
            verticalArrangement=Arrangement.spacedBy(18.dp,Alignment.Bottom)) {
            state.action?.let { request -> item(key="action") { ActionConsent(request,chat::answerAction,chat::discussAction) } }
            state.ask?.let { request -> item(key="ask") { WebConsent(request){agree,always -> chat.answerAsk(agree,always)} } }
            if (state.busy && latest?.fromUser==true) item(key="thinking") {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Mascot(Modifier.size(38.dp),Mood.THINKING)
                    Text(state.webStatus ?: if(state.loading)(if(state.checking)"Premier chargement : test de précision du GPU…" else "Chargement du modèle…") else "Minot réfléchit…",color=colors.onSurfaceVariant,style=fonts.bodyMedium)
                }
            }
            itemsIndexed(messages.asReversed(),key={_,m->m.id}) { position,m ->
                val question=if(m.fromUser) null else messages.getOrNull(messages.size-2-position)?.takeIf { it.fromUser }
                val writing=state.busy && m.id==latest?.id && !m.fromUser
                Column(Modifier.fillMaxWidth(),horizontalAlignment=if(m.fromUser) Alignment.End else Alignment.Start) {
                    if(!m.fromUser)Row(Modifier.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        if(m.id==latest?.id) Mascot(Modifier.size(30.dp),if(writing) Mood.THINKING else if(state.error!=null) Mood.SAD else Mood.HAPPY)
                        else Pixel(Sprite.MINOT,Modifier.size(26.dp))
                        Text("Minot",Modifier.padding(start=8.dp),style=fonts.titleMedium)
                    }
                    if(m.files.isNotEmpty()) SentFiles(m.files)
                    val bubble=if(m.fromUser)Modifier.fillMaxWidth(.90f).wrapContentWidth(Alignment.End)
                        .clip(RoundedCornerShape(19.dp,19.dp,5.dp,19.dp)).background(colors.surfaceVariant)
                        .padding(horizontal=16.dp,vertical=11.dp) else Modifier.fillMaxWidth()
                    if(m.thought!=null && !writing) Thought(m.thought)
                    SelectionContainer(modifier=bubble) {
                        if(m.fromUser) Text(m.text,style=fonts.bodyLarge,color=colors.onSurface)
                        else MarkdownText(m.text,question?.sources?.size ?: 0) { number ->
                            question?.let { q ->
                                touch.tick()
                                focused[q.id]=(focused[q.id] ?: 0)/100*100+100+number
                                scope.launch { list.animateScrollToItem(position+1) }
                            }
                        }
                    }
                    m.memo?.let { memo ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Mark(Glyph.BRAIN,colors.secondary,15.dp)
                            Text(memo,Modifier.padding(start=7.dp).weight(1f,fill=false),style=fonts.bodySmall,color=colors.secondary)
                            if(memo.startsWith("Retenu") && !state.busy) TextButton(onClick={chat.undoMemo(m)}) { Text("Annuler",style=fonts.bodySmall) }
                        }
                    }
                    if(m.web && (m.id!=latest?.id || state.webStatus==null)) WebSources(m,focused[m.id] ?: 0,
                        if(state.busy || !typing) null else ({ chat.compare(m) }))
                    else if(m.notice!=null) Text(m.notice,Modifier.padding(top=6.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                    if(!state.busy || m.id!=latest?.id)Row {
                        Action(Glyph.COPY,"Copier",tint=colors.onSurfaceVariant){ touch.tick();copyText(context,m.text) }
                        if(!m.fromUser)Action(Glyph.SHARE,"Partager",tint=colors.onSurfaceVariant){ shareText(context,fr.minot.voice.plainText(m.text)) }
                        if(m.fromUser)Action(Glyph.EDIT,"Reprendre dans le brouillon",typing,colors.onSurfaceVariant){edit(m.text)}
                        if(m.id==latest?.id && !state.busy)Action(Glyph.REFRESH,if(m.web && m.sources.isEmpty())"Reprendre la recherche" else "Réessayer",typing,colors.onSurfaceVariant){
                            touch.tick()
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

@Composable
private fun SentFiles(files:List<Attachment>) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom=7.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            if(file.kind==Kind.IMAGE) Thumb(file,Modifier.size(132.dp).clip(RoundedCornerShape(16.dp)))
            else Row(Modifier.clip(MaterialTheme.shapes.small).background(colors.surfaceVariant).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Mark(Glyph.FILE); Text(file.name,Modifier.widthIn(max=190.dp).padding(start=9.dp),style=fonts.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
