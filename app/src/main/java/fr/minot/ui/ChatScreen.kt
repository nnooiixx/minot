package fr.minot.ui

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import fr.minot.web.forecastFrom
import fr.minot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ce que Groak sait faire, montré à l’accueil. [draft] prépare le message, sinon [kind] lance directement. */
private data class Prompt(val art:Sprite,val name:String,val hint:String,val draft:String="",val kind:Int=0,val web:Boolean=false)
private const val QUEST=1
private const val WEATHER=2
private const val PHOTO=3
private const val CONNECT=4
private val prompts=listOf(
    Prompt(Sprite.COMPASS,"Enquêter","Rapport sourcé",kind=QUEST,web=true),
    Prompt(Sprite.SUNCLOUD,"Météo","Jour et semaine",kind=WEATHER,web=true),
    Prompt(Sprite.CODE,"Mini-appli","Un jeu, un outil","Crée une mini-application : "),
    Prompt(Sprite.PHOTO,"Photo","Lire, décrire",kind=PHOTO),
    Prompt(Sprite.WRITE,"Écrire","Mail, message","Écris un message pour "),
    Prompt(Sprite.PLUG,"Connecteurs","Téléphone, vols",kind=CONNECT)
)

/** Actions de l’écran de chat qui mènent ailleurs. */
class ChatRoutes(val menu:()->Unit,val fresh:()->Unit,val models:()->Unit,val vision:()->Unit,val voices:()->Unit,
                 val transfer:()->Unit,val camera:()->Unit,val call:()->Unit,val shelf:()->Unit,
                 val resume:(Long)->Unit={},val pick:(ModelUiState)->Unit={},val connect:()->Unit={})

@Composable
fun ChatPage(chat:ChatViewModel,state:ChatUiState,voice:VoiceViewModel,mic:VoiceState,
             selected:ModelUiState?,speech:ModelUiState?,draft:String,edit:(String)->Unit,
             online:Boolean,setOnline:(Boolean)->Unit,go:ChatRoutes,catalog:List<ModelUiState> = emptyList()) {
    val focus=LocalFocusManager.current
    val touch=rememberTouch()
    val field=remember { FocusRequester() }
    var cursor by remember(state.current.id) { mutableStateOf(TextFieldValue(draft,TextRange(draft.length))) }
    val fieldValue = if (cursor.text == draft) cursor else TextFieldValue(draft,TextRange(draft.length))
    val typing=mic.mode==Mic.Idle
    val app=LocalContext.current.applicationContext as MinotApplication
    val options by app.settings.options.collectAsStateWithLifecycle()
    val shelf=app.shelf.docs.collectAsStateWithLifecycle().value.size
    var quest by remember(state.current.id) { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var tickled by remember { mutableIntStateOf(0) }
    LaunchedEffect(tickled) { if(tickled>0) { kotlinx.coroutines.delay(2400);tickled=0 } }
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
        if((!online || quest) && selected?.downloaded!=true) { go.models();return }
        if(chat.send(draft,online=online,quest=quest && state.attached.isEmpty())) { touch.confirm();setOnline(false);quest=false;cursor=TextFieldValue(); edit("");focus.clearFocus() }
    }
    fun launch(p:Prompt) {
        touch.tick()
        when(p.kind) {
            QUEST -> { setOnline(false);quest=true;field.requestFocus() }
            WEATHER -> chat.send("Quel temps fait-il ?")
            PHOTO -> go.camera()
            CONNECT -> go.connect()
            else -> { cursor=TextFieldValue(p.draft,TextRange(p.draft.length));edit(p.draft);field.requestFocus() }
        }
    }
    fun fill(text:String) {
        cursor=TextFieldValue(text,TextRange(text.length))
        edit(text)
        field.requestFocus()
    }
    // Dès que tu écris, la grenouille se prépare au sujet.
    val hint=remember(draft) { if(draft.length<4) null else subjectOf(draft)?.mood }
    val empty=state.current.messages.isEmpty() && state.ask==null && state.action==null && state.gate==null
    val downloading=selected?.downloading==true
    val installed=selected?.downloaded==true
    val fullName=if(options.auto) "Auto"+(state.loaded?.let { id -> app.modelManager.models.firstOrNull { it.id==id } }?.let { " · "+it.name } ?: "") else selected?.model?.name ?: "Modèles"
    val sees=selected?.model?.vision==true || options.auto && catalog.any { it.model.vision && it.downloaded }
    val private=state.current.private
    val ready=draft.isNotBlank() || state.attached.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Action(Glyph.MENU,"Menu",typing,perform=go.menu)
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                Row(Modifier.tile(enabled=typing) { touch.tick();focus.clearFocus();switching=true }.heightIn(min=48.dp).padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(private) Mark(Glyph.LOCK,colors.primary,16.dp)
                    Column(Modifier.weight(1f,fill=false),horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(if(private)"Discussion privée" else if(installed) fullName else "Groak",style=fonts.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(state.preparing && !private) Caption("Préparation…",colors.secondary)
                        else state.accelerator?.takeIf { !private }?.let { Caption(it.label+if(state.filled>0 && !empty) " · ${state.filled} %" else "",colors.secondary) }
                    }
                    Mark(Glyph.DOWN,colors.onSurfaceVariant,15.dp)
                }
            }
            Action(Glyph.NEW,"Nouvelle discussion",typing && !state.busy,perform=go.fresh)
        }
        if(state.filled>=60 && !empty) Box(Modifier.fillMaxWidth().height(3.dp).background(colors.outlineVariant)) { Box(Modifier.fillMaxHeight().fillMaxWidth(state.filled/100f).background(if(state.filled>85) colors.error else Leaf)) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if(empty) {
                val name=remember(state.current.id) { app.facts.firstName }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val tall=maxHeight
                    // Proposé une seule fois, quand il y a déjà quelque chose à apprendre.
                    val offer=installed && !private && !options.learn && !options.offered && state.recent.size>=2
                    val last=state.recent.firstOrNull()?.takeIf { installed && !private && !offer }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min=tall),verticalArrangement=Arrangement.SpaceBetween) {
                        // Clavier ouvert : le décor s’efface pour laisser la place au texte.
                        val stage=(tall-(if(!installed) 330.dp else if(private) 262.dp else 334.dp)-(if(offer) 112.dp else if(last!=null) 76.dp else 0.dp)).coerceIn(0.dp,300.dp)
                        if(stage>84.dp) Box(Modifier.fillMaxWidth().height(stage),contentAlignment=Alignment.BottomCenter) {
                            Horizon(Modifier.matchParentSize())
                            Mascot(Modifier.padding(bottom=stage*.09f).size(stage*.68f).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() },null,onClickLabel="Saluer Groak") { touch.confirm();tickled++ },
                                if(tickled>0) (if(tickled%2==1) Mood.HAPPY else Mood.HELLO) else hint?.takeIf { typing && !state.busy } ?: mascotMood(state,mic,draft.isNotEmpty()),halo=colors.background)
                        }
                        Column(Modifier.padding(horizontal=18.dp)) {
                            Text(if(private)"Rien ne sera gardé." else greeting(name),Modifier.padding(top=16.dp).appear(0),style=fonts.headlineMedium)
                            Text(if(private)"Effacée dès que tu la quittes" else "On parle de quoi ?",Modifier.appear(1),style=if(private) fonts.bodyLarge else fonts.headlineMedium,color=if(private) colors.onSurfaceVariant else colors.primary)
                            Spacer(Modifier.height(14.dp))
                            if(!installed) {
                                if(downloading) Text("Préparation de "+fullName,Modifier.padding(bottom=12.dp),style=fonts.bodyMedium,color=colors.onSurfaceVariant)
                                if(selected!=null) Box(Modifier.appear(2)) { SetupModel(selected,go.models,go.transfer) }
                            } else {
                                if(offer) {
                                    Column(Modifier.fillMaxWidth().appear(2).clip(MaterialTheme.shapes.medium).background(colors.primaryContainer).padding(start=14.dp,end=6.dp,top=11.dp,bottom=2.dp)) {
                                        Text("Je peux apprendre à te connaître",style=fonts.titleMedium)
                                        Text("Au fil des discussions, et sur ce téléphone seulement.",Modifier.padding(top=2.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                                        Row { TextButton(onClick={ touch.confirm();chat.startLearning() },contentPadding=PaddingValues(end=14.dp)) { Text("Activer") }
                                            TextButton(onClick={ app.settings.update { it.copy(offered=true) } }) { Text("Non merci") } }
                                    }
                                    Spacer(Modifier.height(9.dp))
                                }
                                last?.let { thread ->
                                    Row(Modifier.fillMaxWidth().appear(2).tile(colors.primaryContainer,enabled=typing && !state.busy,label="Reprendre la discussion") {go.resume(thread.id)}.padding(horizontal=14.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Caption("Reprendre · "+age(thread.updated),colors.primary)
                                            Text(thread.title,Modifier.padding(top=3.dp),style=fonts.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        }
                                        Mark(Glyph.NEXT,colors.primary,15.dp)
                                    }
                                    Spacer(Modifier.height(9.dp))
                                }
                                Column(Modifier.appear(3),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                                    prompts.filter { !private || !it.web }.chunked(2).forEach { pair ->
                                        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                            pair.forEach { p ->
                                                Row(Modifier.weight(1f).tile(colors.surfaceContainer,colors.outlineVariant,enabled=typing && !state.busy) {launch(p)}.heightIn(min=62.dp).padding(horizontal=12.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                                                    Pixel(p.art,Modifier.size(30.dp))
                                                    Column(Modifier.padding(start=11.dp)) { Text(p.name,style=fonts.titleSmall,maxLines=1);Text(p.hint,style=fonts.labelSmall,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                    }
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
        val edge by androidx.compose.animation.animateColorAsState(if(focused) Leaf else if(private) colors.primary else colors.outlineVariant,label="saisie")
        Column(Modifier.padding(start=13.dp,end=13.dp,bottom=10.dp).fillMaxWidth()
            .clip(MaterialTheme.shapes.large).background(colors.surfaceContainer)
            .border(1.dp,edge,MaterialTheme.shapes.large)) {
            if(state.busy) Running() else Spacer(Modifier.height(4.dp))
            Column(Modifier.padding(start=8.dp,end=8.dp,bottom=8.dp,top=2.dp)) {
            if(!typing) {
                VoiceBar(mic,voice::cancel){touch.confirm();voice.finish()}
            } else {
                if(quest)Text("Groak explore plusieurs angles et rédige un rapport. Compte quelques minutes.",Modifier.padding(start=12.dp,end=12.dp,top=6.dp),color=colors.onSurfaceVariant,style=fonts.bodySmall)
                else if(online)WebHint(draft)
                if(quotation.matches(draft)) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=6.dp,vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    quoteOrders.forEach { (label,order) -> Row(Modifier.tile(colors.primaryContainer,enabled=installed && !state.busy) { if(chat.send(draft.trim()+"\n\n"+order,decided=true)) { touch.confirm();edit("");focus.clearFocus() } }.heightIn(min=40.dp).padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically) { Text(label,style=fonts.titleSmall,color=colors.onPrimaryContainer) } }
                }
                if(state.attached.isNotEmpty() || state.reading>0) PendingFiles(state,chat::detach)
                if(state.attached.any { it.kind==Kind.IMAGE } && installed && !sees)
                    Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("Ce modèle lit seulement le texte des images.",Modifier.weight(1f),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                        TextButton(onClick=go.vision) { Text("Modèles Vision",style=fonts.bodySmall) }
                    }
                BasicTextField(fieldValue,{ cursor=it; edit(it.text) },
                    Modifier.fillMaxWidth().focusRequester(field).onFocusChanged { focused=it.isFocused }.semantics { contentDescription="Message" }.padding(horizontal=12.dp,vertical=9.dp),
                    textStyle=fonts.bodyLarge.copy(color=colors.onSurface),maxLines=5,
                    cursorBrush=SolidColor(Leaf)) { inner ->
                    Box { if(draft.isEmpty())Text(if(quest)"Sur quoi enquêter ?" else "Écris à Groak…",style=fonts.bodyLarge,color=colors.onSurfaceVariant);inner() }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Action(Glyph.PLUS,"Ajouter une photo ou un document",!state.busy) { touch.tick();focus.clearFocus();adding=true }
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        if(shelf>0) ShelfSwitch(options.shelf,!state.busy) { on -> touch.tick();app.settings.update { it.copy(shelf=on) } }
                        WebSwitch(online,!state.busy){touch.tick();quest=false;setOnline(it)}
                        if(state.attached.isEmpty()) QuestSwitch(quest,!state.busy) { touch.tick();setOnline(false);quest=it }
                        if(state.thinks) ThinkSwitch(options.think,!state.busy) { on -> touch.tick();app.settings.update { it.copy(think=on) } }
                    }
                    Action(Glyph.MIC,"Dicter un message",!state.busy,perform=::speak)
                    // Un seul bouton qui change de rôle : parler, envoyer, arrêter.
                    when {
                        state.busy -> Action(Glyph.STOP,"Arrêter",tint=colors.background,fill=colors.onSurface){touch.tick();chat.stop()}
                        ready -> Action(Glyph.SEND,"Envoyer",state.reading==0,tint=OnLeaf,fill=Leaf,perform=::send)
                        else -> Action(Glyph.CALL,"Parler avec Groak",tint=OnLeaf,fill=Leaf){touch.confirm();focus.clearFocus();go.call()}
                    }
                }
            }
            }
        }
    }
    if(adding) AttachSheet({adding=false}) { kind ->
        adding=false
        when(kind) {
            Glyph.CAMERA -> go.camera()
            Glyph.IMAGE -> photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            Glyph.FILE -> documents.launch(DOCUMENT_TYPES)
            else -> go.shelf()
        }
    }
    if(switching) ModelSwitcher(catalog,options.auto,state.busy,{ on -> app.settings.update { it.copy(auto=on) } },{ switching=false;go.pick(it) },{ switching=false;go.models() }) { switching=false }
}

/** Salut selon l’heure, avec le prénom si Groak le connaît. */
internal fun greeting(name:String?,hour:Int=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)):String =
    (when(hour) { in 5..17 -> "Bonjour"; in 18..22 -> "Bonsoir"; else -> "Encore debout" })+(if(name.isNullOrBlank()) "" else ", "+name)+(if(hour in 5..22) "." else " ?")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachSheet(close:()->Unit,choose:(Glyph)->Unit) = ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(true),containerColor=colors.background,shape=MaterialTheme.shapes.extraLarge) {
    Column(Modifier.padding(start=20.dp,end=20.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) { Text("Montre-moi",Modifier.weight(1f),style=fonts.headlineSmall);Mascot(Modifier.size(64.dp),Mood.SEARCHING) }
        listOf(listOf(Triple(Glyph.CAMERA,"Appareil photo","Prendre maintenant"),Triple(Glyph.IMAGE,"Photo","Ou capture d’écran")),
            listOf(Triple(Glyph.FILE,"Document","PDF, Word, texte"),Triple(Glyph.BOOKS,"Bibliothèque","Toujours sous la main"))).forEach { pair ->
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                pair.forEach { (glyph,name,hint) ->
                    Column(Modifier.weight(1f).tile(colors.surfaceContainer,colors.outlineVariant) { choose(glyph) }.padding(15.dp)) {
                        Box(Modifier.size(38.dp).clip(MaterialTheme.shapes.small).background(Leaf),contentAlignment=Alignment.Center) { Mark(glyph,OnLeaf,19.dp) }
                        Text(name,Modifier.padding(top=12.dp),style=fonts.titleMedium);Text(hint,style=fonts.bodySmall,color=colors.onSurfaceVariant)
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
    state.webStatus?.contains("Lecture du document")==true || state.webStatus?.startsWith("Groak lit")==true || state.reading>0 -> Mood.READING
    state.busy && state.webStatus!=null && !state.webStatus.startsWith("Groak réfléchit") -> workMood(state.webStatus) ?: Mood.SEARCHING
    state.busy -> state.current.messages.lastOrNull { it.fromUser }?.text?.let(::subjectOf)?.mood ?: Mood.THINKING
    mic.mode==Mic.Transcribing -> Mood.THINKING
    typing -> Mood.HAPPY
    java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 1..5 -> Mood.SLEEPY
    else -> Mood.IDLE
}

@Composable
private fun PendingFiles(state:ChatUiState,remove:(Attachment)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=6.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        state.attached.forEach { file ->
            Row(Modifier.clip(MaterialTheme.shapes.small).background(colors.surfaceVariant).padding(start=8.dp),verticalAlignment=Alignment.CenterVertically) {
                if(file.kind==Kind.IMAGE) Thumb(file,Modifier.size(38.dp).clip(MaterialTheme.shapes.small)) else Mark(Glyph.FILE)
                Column(Modifier.widthIn(max=150.dp).padding(start=8.dp)) {
                    Text(file.name,style=fonts.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(file.kind==Kind.IMAGE && file.text.isNotBlank()) Text("Texte détecté",style=fonts.labelSmall,color=colors.secondary)
                    if(file.pages>1) Text(file.pages.toString()+" pages",style=fonts.labelSmall,color=colors.onSurfaceVariant)
                }
                Action(Glyph.CLOSE,"Retirer "+file.name,!state.busy,colors.onSurfaceVariant){remove(file)}
            }
        }
        if(state.reading>0) Row(Modifier.heightIn(min=48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Loader(16.dp); Text("Lecture…",style=fonts.bodySmall)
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
    val listening=state.mode==Mic.Listening
    Row(Modifier.fillMaxWidth().heightIn(min=84.dp),verticalAlignment=Alignment.CenterVertically) {
        Action(Glyph.CLOSE,"Annuler la dictée",perform=cancel)
        Mascot(Modifier.size(66.dp),if(listening) Mood.LISTENING else Mood.THINKING)
        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
            Text(when(state.mode){
                Mic.Transcribing -> "Transcription…"
                Mic.Listening -> "Je t’écoute"
                else -> "Ouverture du micro…"
            },style=fonts.titleMedium)
            if(listening) {
                Text(state.seconds.toString()+" s / 90 s",style=fonts.bodySmall,color=colors.onSurfaceVariant)
                Box(Modifier.padding(top=6.dp).fillMaxWidth().height(4.dp).background(colors.outlineVariant)) { Box(Modifier.fillMaxHeight().fillMaxWidth((state.seconds/90f).coerceIn(0f,1f)).background(Leaf)) }
            }
        }
        if(listening)Action(Glyph.CHECK,"Transcrire",tint=OnLeaf,fill=Leaf,perform=finish)
        else Loader(20.dp,Modifier.padding(14.dp))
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
    // Sources ouvertes : la demande qui les porte et le numéro touché.
    var sheet by remember { mutableStateOf<Pair<Long,Int>?>(null) }
    val jump by remember { derivedStateOf { list.firstVisibleItemIndex>0 || list.firstVisibleItemScrollOffset>180 } }
    LaunchedEffect(messages.size,state.ask,state.action,state.gate) { if(latest?.fromUser!=false || state.gate!=null || state.ask!=null || state.action!=null || !jump) list.scrollToItem(0) }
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
            state.gate?.let { gate -> item(key="gate") { GateCard(gate,chat::answerGate) } }
            if (state.busy && state.gate==null && latest?.fromUser==true) item(key="thinking") {
                if(state.steps.isNotEmpty()) QuestCard(state.steps)
                else Row(Modifier.animateItem(fadeInSpec=androidx.compose.animation.core.tween(220),placementSpec=null,fadeOutSpec=null),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Mascot(Modifier.size(74.dp),mascotMood(state,VoiceState()))
                    Text(state.webStatus ?: if(state.loading)(if(state.checking)"Premier chargement : test de précision du GPU…" else "Chargement du modèle…") else "Groak réfléchit…",color=colors.onSurfaceVariant,style=fonts.bodyMedium)
                }
            }
            itemsIndexed(messages.asReversed(),key={_,m->m.id}) { position,m ->
                val question=if(m.fromUser) null else messages.getOrNull(messages.size-2-position)?.takeIf { it.fromUser }
                val writing=state.busy && m.id==latest?.id && !m.fromUser
                var tools by remember(m.id) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().animateItem(fadeInSpec=androidx.compose.animation.core.tween(260),placementSpec=null,fadeOutSpec=null),horizontalAlignment=if(m.fromUser) Alignment.End else Alignment.Start) {
                    if(m.files.isNotEmpty()) SentFiles(m.files)
                    val bubble=if(m.fromUser)Modifier.fillMaxWidth(.90f).wrapContentWidth(Alignment.End)
                        .clip(MaterialTheme.shapes.large).background(colors.primaryContainer).clickable(onClickLabel="Outils du message") { tools=!tools }
                        .padding(horizontal=15.dp,vertical=11.dp) else Modifier.fillMaxWidth()
                    if(m.thought!=null && !writing) Thought(m.thought)
                    val cast=remember(m.card) { m.card?.let(::forecastFrom) }
                    if(cast!=null) { WeatherCard(cast);Spacer(Modifier.height(10.dp)) }
                    if(m.quest) Row(Modifier.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) { Mark(Glyph.SEARCH,colors.primary,12.dp);Caption("Enquête",colors.primary) }
                    SelectionContainer(modifier=bubble) {
                        if(m.fromUser) Text(m.text,style=fonts.bodyLarge,color=colors.onSurface)
                        else MarkdownText(m.text,question?.sources?.size ?: 0) { number ->
                            question?.let { q -> touch.tick();sheet=q.id to number-1 }
                        }
                    }
                    m.memo?.let { memo ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Mark(Glyph.BRAIN,colors.secondary,15.dp)
                            Text(memo,Modifier.padding(start=7.dp).weight(1f,fill=false),style=fonts.bodySmall,color=colors.secondary)
                            if(memo.startsWith("Retenu") && !state.busy) TextButton(onClick={chat.undoMemo(m)}) { Text("Annuler",style=fonts.bodySmall) }
                        }
                    }
                    // Un ordre simple donne le résultat lui-même : le répéter n’apporterait rien.
                    if(!m.fromUser && !writing && question!=null && question.uses.any { it.output!=m.text }) UseStrip(question.uses)
                    // Les sources suivent la réponse. Sans réponse, elles restent sous la demande.
                    if(!m.fromUser && !writing && !question?.sources.isNullOrEmpty()) question?.let { q -> SourceStrip(q.sources) { touch.tick();sheet=q.id to -1 } }
                    if(m.fromUser && m.web && state.webStatus==null && !(state.busy && m.id==latest?.id)) {
                        if(m.sources.isEmpty()) WebNote(m) else if(m.id==latest?.id) SourceStrip(m.sources) { touch.tick();sheet=m.id to -1 }
                    } else if(m.notice!=null && !m.web) Text(m.notice,Modifier.padding(top=6.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                    // Les outils des anciens messages restent repliés.
                    val last=m.id==latest?.id
                    if(writing) Row(Modifier.padding(top=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) { Mascot(Modifier.size(64.dp),remember(question?.text,m.text.count { it=='`' }) { writingMood(question?.text.orEmpty(),m.text) } ?: Mood.SPEAKING,mouth={ chatter() });Loader(14.dp) }
                    else if(!m.fromUser || tools || last) Row(Modifier.padding(top=2.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=if(m.fromUser) Arrangement.End else Arrangement.Start) {
                        if(last || tools) {
                            Action(Glyph.COPY,"Copier",tint=colors.onSurfaceVariant){ touch.tick();copyText(context,m.text) }
                            if(!m.fromUser)Action(if(state.aloud==m.id) Glyph.STOP else Glyph.SOUND,if(state.aloud==m.id)"Arrêter la lecture" else "Écouter",tint=if(state.aloud==m.id) colors.primary else colors.onSurfaceVariant){ touch.tick();chat.listen(m) }
                            if(!m.fromUser)Action(Glyph.SHARE,"Partager",tint=colors.onSurfaceVariant){ shareText(context,fr.minot.voice.plainText(m.text)) }
                            if(m.fromUser)Action(Glyph.EDIT,"Reprendre dans le brouillon",typing,colors.onSurfaceVariant){edit(m.text)}
                            if(last && !state.busy)Action(Glyph.REFRESH,if(m.web && m.sources.isEmpty())"Reprendre la recherche" else "Réessayer",typing,colors.onSurfaceVariant){
                                touch.tick()
                                messages.lastOrNull{it.fromUser}?.let {retry(it)}
                            }
                            if(last && !m.fromUser) { Spacer(Modifier.weight(1f));Mascot(Modifier.size(if(m.card!=null) 72.dp else 46.dp),if(state.aloud==m.id) Mood.SPEAKING else if(state.error!=null) Mood.SAD else remember(m.card) { skyMood(m.card) } ?: Mood.IDLE,mouth={ if(state.aloud==m.id) chatter() else 0f }) }
                        } else Action(Glyph.MORE,"Outils du message",tint=colors.outline) { touch.tick();tools=true }
                    }
                    if(last && !m.fromUser && !state.busy && state.ask==null && state.action==null) (if(m.choices.isNotEmpty()) m.choices.map { Follow(it,it) } else follows(m,question)).takeIf { it.isNotEmpty() }?.let { list ->
                        FollowRow(list,typing) { f -> touch.confirm();chat.send(f.order,quest=f.quest,decided=m.choices.isNotEmpty()) }
                    }
                }
            }
        }
        if(jump)Box(Modifier.align(Alignment.BottomCenter)){
            Action(Glyph.DOWN,"Dernier message",tint=OnLeaf,fill=Leaf){scope.launch{list.animateScrollToItem(0)}}
        }
        sheet?.let { (key,number) -> messages.firstOrNull { it.id==key }?.let { q ->
            SourceSheet(q,number,if(state.busy || !typing) null else ({ sheet=null;chat.compare(q) })) { sheet=null }
        } }
    }
}

/** Mouvement de bouche pendant l’écriture, quand aucune voix ne le guide. */
private fun chatter():Float { val t=android.os.SystemClock.uptimeMillis()/1000f;return (kotlin.math.abs(kotlin.math.sin(t*9f))*.55f*(.5f+.5f*kotlin.math.sin(t*1.9f))) }

@Composable
private fun SentFiles(files:List<Attachment>) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom=7.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            if(file.kind==Kind.IMAGE) Thumb(file,Modifier.size(132.dp).clip(MaterialTheme.shapes.medium))
            else Row(Modifier.clip(MaterialTheme.shapes.small).background(colors.surfaceVariant).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Mark(Glyph.FILE); Text(file.name,Modifier.widthIn(max=190.dp).padding(start=9.dp),style=fonts.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
