package fr.minot.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.BuildConfig
import fr.minot.ai.ModelRole
import fr.minot.ui.theme.*
import kotlinx.coroutines.launch

private enum class Page { Welcome, Chat, Models, Settings }

@Composable
fun MinotApp(sharedLink:String?=null, handled:()->Unit={}) {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("minot_pixel",0) }
    var mode by remember { mutableIntStateOf(prefs.getInt("mode",0)) }
    var motion by remember { mutableStateOf(prefs.getBoolean("motion",true)) }
    val dark=if (mode==0) isSystemInDarkTheme() else mode==2
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window,window.decorView).apply {
                isAppearanceLightStatusBars=!dark
                isAppearanceLightNavigationBars=!dark
            }
        }
    }
    val models:ModelsViewModel=viewModel()
    val chat:ChatViewModel=viewModel()
    val voice:VoiceViewModel=viewModel()
    val updates:AppUpdateViewModel=viewModel()
    val catalog by models.states.collectAsStateWithLifecycle()
    val update by updates.state.collectAsStateWithLifecycle()
    val chatState by chat.state.collectAsStateWithLifecycle()
    val mic by voice.state.collectAsStateWithLifecycle()
    val busy=chatState.busy || mic.mode!=Mic.Idle
    var page by rememberSaveable { mutableStateOf(if (prefs.getBoolean("introduced",false)) Page.Chat else Page.Welcome) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    val active=catalog.firstOrNull { it.selected && it.model.role==ModelRole.CONVERSATION }
    val dictation=catalog.firstOrNull { it.selected && it.model.role==ModelRole.TRANSCRIPTION }
    val drawer=rememberDrawerState(DrawerValue.Closed)
    val scope=rememberCoroutineScope()
    val drafts=remember { mutableStateMapOf<Long,String>() }
    val id=chatState.current.id
    var online by remember(id) { mutableStateOf(false) }
    fun closeDrawer() { scope.launch { drawer.close() } }
    fun home() {
        prefs.edit { putBoolean("introduced",true) }
        detail=null
        page=Page.Chat
    }
    fun browse(index:Int, focus:String?=null) {
        closeDrawer()
        prefs.edit { putBoolean("introduced",true) }
        tab=index
        detail=focus
        page=Page.Models
    }
    fun changeThread(key:Long?) {
        if(!busy) {chat.open(key); closeDrawer()}
    }
    LaunchedEffect(sharedLink,busy,id) {
        if(sharedLink!=null && !busy) {
            home()
            closeDrawer()
            val old=drafts[id].orEmpty().trimEnd()
            drafts[id]=old.ifBlank { "Résume cette page" }+"\n"+sharedLink
            online=true
            handled()
        }
    }
    LaunchedEffect(mic.result) {
        mic.result?.let { words ->
            drafts[id]=listOf(drafts[id].orEmpty().trimEnd(),words).filter { it.isNotBlank() }.joinToString(" ")
            voice.reset()
        }
    }
    MinotTheme(dark,motion) {
        val duration=if(motion) 220 else 0
        Surface(Modifier.fillMaxSize(),color=colors.background) {
            ModalNavigationDrawer(
                drawerState=drawer,
                gesturesEnabled=(page==Page.Chat && mic.mode==Mic.Idle),
                drawerContent={
                    ModalDrawerSheet(drawerContainerColor=colors.background,modifier=Modifier.widthIn(max=340.dp).fillMaxWidth(.88f)) {
                        LibraryDrawer(chatState,busy,{ changeThread(it) },{ key ->
                            drafts.remove(key);chat.delete(key)
                        },{browse(0)},{closeDrawer();page=Page.Settings},::closeDrawer)
                    }
                }
            ) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .statusBarsPadding().navigationBarsPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                    AnimatedContent(
                        targetState=page,
                        modifier=Modifier.widthIn(max=680.dp).fillMaxSize(),
                        transitionSpec={
                            val dir=if(targetState==Page.Chat) -1 else 1
                            (fadeIn(tween(duration)) + slideInHorizontally(tween(duration)){it*dir/13})
                                .togetherWith(fadeOut(tween(duration/2)))
                        }, label="écran"
                    ) { screen ->
                        when(screen) {
                            Page.Welcome -> Welcome(active, {
                                if(active!=null && !active.downloaded && !active.downloading) models.download(active.model)
                                home()
                            }, {browse(0)}, ::home)
                            Page.Chat -> ChatPage(
                                chat,chatState,voice,mic,active,dictation,
                                drafts[id].orEmpty(),{drafts[id]=it},online,{online=it},
                                { scope.launch { drawer.open() } }, {changeThread(null)},
                                {browse(0)}, {browse(1,dictation?.model?.id)},
                                {active?.let { if(it.downloading) models.cancel(it.model) else models.download(it.model) } }
                            )
                            Page.Models -> ModelsPage(models,catalog,tab,{tab=it},detail,{detail=it},busy,
                                onUse={ item ->
                                    if (item.model.role==ModelRole.CONVERSATION && !item.selected) chat.unload()
                                    models.select(item.model)
                                    home()
                                },onRemove={ item ->
                                    if(item.model.id==chatState.loaded) chat.unload()
                                    models.delete(item.model)
                                }, back=::home)
                            Page.Settings -> SettingsPage(mode,{ mode=it; prefs.edit { putInt("mode",it) } },
                                motion,{motion=it;prefs.edit{putBoolean("motion",it)}},catalog,
                                chatState.loaded!=null && !busy,chat::unload,{browse(2)},updates::checkNow,::home)
                        }
                    }
                }
            }
            BackHandler(enabled=drawer.isOpen || page!=Page.Chat || mic.mode!=Mic.Idle) {
                when {
                    drawer.isOpen -> closeDrawer()
                    mic.mode!=Mic.Idle -> voice.cancel()
                    detail!=null -> detail=null
                    else -> home()
                }
            }
            AppUpdateDialog(update,updates::dismiss,updates::startUpdate,updates::checkNow,updates::cancelDownload)
        }
    }
}

@Composable
private fun LibraryDrawer(state:ChatUiState,busy:Boolean,open:(Long?)->Unit,delete:(Long)->Unit,
                          models:()->Unit,settings:()->Unit,close:()->Unit) {
    var deleting by remember { mutableStateOf<Long?>(null) }
    val threads=listOf(state.current).filter { it.messages.isNotEmpty() }+state.recent
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Pixel(Sprite.MINOT,Modifier.size(38.dp))
            Text("Minot",Modifier.weight(1f).padding(start=10.dp),style=fonts.headlineSmall)
            Action(Glyph.CLOSE,"Fermer le menu",perform=close)
        }
        Primary("Nouvelle discussion",Glyph.PLUS,!busy) { open(null) }
        Spacer(Modifier.height(18.dp))
        Caption("Cette session")
        LazyColumn(Modifier.weight(1f).padding(top=8.dp)) {
            if(threads.isEmpty()) item {
                Text("Tes discussions s’afficheront ici.",Modifier.padding(vertical=12.dp),style=fonts.bodyMedium,color=colors.onSurfaceVariant)
            }
            items(threads,key={it.id}) { thread ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if(thread.id==state.current.id)colors.surfaceVariant else colors.background)
                    .clickable(enabled=!busy){open(thread.id)}.padding(start=12.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(thread.title,Modifier.weight(1f),style=fonts.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Action(Glyph.TRASH,"Supprimer la discussion",!busy,colors.onSurfaceVariant){deleting=thread.id}
                }
            }
        }
        Text("Les échanges restent en mémoire le temps de la session.",color=colors.onSurfaceVariant,style=fonts.bodySmall,
            modifier=Modifier.padding(vertical=12.dp))
        HorizontalDivider(color=colors.outlineVariant)
        OptionRow(Glyph.MODELS,"Modèles",click=models)
        OptionRow(Glyph.SETTINGS,"Réglages",click=settings)
    }
    deleting?.let { key -> Decision("Supprimer cet échange ?","La conversation sera retirée de cette session.","Supprimer",{deleting=null}) {
        delete(key);deleting=null
    } }
}

@Composable
fun OptionRow(glyph: Glyph,label:String,detail:String?=null,click:()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick=click)
        .heightIn(min=56.dp).padding(horizontal=6.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Mark(glyph,colors.onSurface,20.dp)
        Column(Modifier.weight(1f).padding(horizontal=16.dp)) {
            Text(label,style=fonts.titleMedium)
            if(detail!=null)Text(detail,style=fonts.bodySmall,color=colors.onSurfaceVariant)
        }
        Mark(Glyph.NEXT,colors.onSurfaceVariant,18.dp)
    }
}

@Composable
private fun SettingsPage(mode:Int,theme:(Int)->Unit,motion:Boolean,animate:(Boolean)->Unit,
                         list:List<ModelUiState>,loaded:Boolean,unload:()->Unit,manage:()->Unit,check:()->Unit,back:()->Unit) {
    Column {
        Bar("Réglages",back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=22.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(114.dp).clip(RoundedCornerShape(22.dp))) {
                Calanques(Modifier.fillMaxWidth().align(Alignment.BottomCenter).wrapContentHeight(unbounded=true,align=Alignment.Bottom))
                Mascot(Modifier.size(70.dp).align(Alignment.Center))
            }
            Caption("Apparence")
            Choices(listOf("Auto","Clair","Sombre"),mode,theme)
            Row(Modifier.fillMaxWidth().heightIn(min=54.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Animations",Modifier.weight(1f),style=fonts.titleMedium)
                Switch(checked=motion,onCheckedChange=animate)
            }
            HorizontalDivider(color=colors.outlineVariant)
            Caption("Sur cet appareil")
            OptionRow(Glyph.DEVICE,"Stockage des modèles",formatBytes(list.sumOf { it.downloadedBytes }),manage)
            if(loaded)OptionRow(Glyph.PAUSE,"Libérer la mémoire","Décharger le modèle actif",unload)
            OptionRow(Glyph.REFRESH,"Vérifier les mises à jour","Minot "+BuildConfig.VERSION_NAME,check)
            HorizontalDivider(color=colors.outlineVariant)
            Row(Modifier.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Pixel(Sprite.TREE,Modifier.size(36.dp))
                Text("Chat et dictée fonctionnent sur ton téléphone. Web envoie uniquement la recherche en cours à DuckDuckGo ou ouvre les liens fournis. Les sites voient ton adresse IP. Le catalogue et les mises à jour utilisent aussi Internet.",
                    Modifier.padding(start=14.dp),style=fonts.bodyMedium,color=colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun Choices(labels:List<String>,index:Int,choose:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant).padding(4.dp)) {
        labels.forEachIndexed { i,name ->
            val fill by animateColorAsState(if(i==index) colors.surface else colors.surfaceVariant,
                tween(if(Motion.current) 160 else 0),label="choix")
            Box(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(fill)
                .clickable{choose(i)}.heightIn(min=44.dp).padding(4.dp),contentAlignment=Alignment.Center) {
                Text(name,style=fonts.titleSmall,color=if(i==index) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
}
