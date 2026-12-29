package fr.minot.ui

import android.Manifest
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.Incoming
import fr.minot.MinotApplication
import fr.minot.Quick
import fr.minot.ai.ModelRole
import fr.minot.ui.theme.*
import kotlinx.coroutines.launch

private enum class Page { Welcome, Chat, Models, Settings, Memory, Bench, Camera, Shelf, Connectors, Detector }

@Composable
fun MinotApp(incoming:Incoming?=null, smooth:(Boolean)->Unit={}, handled:()->Unit={}) {
    val app=LocalContext.current.applicationContext as MinotApplication
    val prefs=app.settings.preferences
    val ram=remember { android.app.ActivityManager.MemoryInfo().also { app.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }.totalMem }
    val options by app.settings.options.collectAsStateWithLifecycle()
    val dark=if (options.theme==0) isSystemInDarkTheme() else options.theme>=2
    val activity=LocalActivity.current
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window,window.decorView).apply {
                isAppearanceLightStatusBars=!dark
                isAppearanceLightNavigationBars=!dark
            }
        }
    }
    LaunchedEffect(options.motion) { smooth(options.motion) }
    val models:ModelsViewModel=viewModel()
    val chat:ChatViewModel=viewModel()
    val voice:VoiceViewModel=viewModel()
    val call:CallViewModel=viewModel()
    val updates:AppUpdateViewModel=viewModel()
    val catalog by models.states.collectAsStateWithLifecycle()
    val update by updates.state.collectAsStateWithLifecycle()
    val chatState by chat.state.collectAsStateWithLifecycle()
    val mic by voice.state.collectAsStateWithLifecycle()
    val calling by call.state.collectAsStateWithLifecycle()
    val busy=chatState.busy || mic.mode!=Mic.Idle || calling.on
    var page by rememberSaveable { mutableStateOf(if (prefs.getBoolean("introduced",false)) Page.Chat else Page.Welcome) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableStateOf<Section?>(null) }
    var curtain by remember { mutableStateOf<(()->Unit)?>(null) }
    val active=catalog.firstOrNull { it.selected && it.model.role==ModelRole.CONVERSATION }
    val dictation=catalog.firstOrNull { it.selected && it.model.role==ModelRole.TRANSCRIPTION }
    val drawer=rememberDrawerState(DrawerValue.Closed)
    val scope=rememberCoroutineScope()
    val drafts=remember { mutableStateMapOf<Long,String>() }
    val id=chatState.current.id
    var online by remember(id) { mutableStateOf(false) }
    // Une discussion privée n’apparaît ni dans les captures d’écran ni dans les applications récentes.
    val hidden=chatState.current.private
    DisposableEffect(hidden) {
        if(hidden) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if(hidden) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    // Le menu ne doit jamais faire monter le clavier : le message en cours lâche la saisie dès que le menu bouge.
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(drawer) { snapshotFlow { drawer.targetValue }.collect { if(it==DrawerValue.Open || drawer.isOpen) { focus.clearFocus(true);keyboard?.hide() } } }
    // Le menu ne dépend pas du texte en cours d’écriture : il n’est pas recalculé à chaque mot.
    val shelf=remember(chatState.recent,id,chatState.problem) { chatState }
    fun closeDrawer() { scope.launch { drawer.close() } }
    fun home() {
        prefs.edit { putBoolean("introduced",true) }
        detail=null
        section=null
        page=Page.Chat
    }
    fun browse(index:Int, focus:String?=null) {
        closeDrawer()
        prefs.edit { putBoolean("introduced",true) }
        tab=index
        detail=focus
        page=Page.Models
    }
    fun changeThread(key:Long?, private:Boolean=false) {
        if(!busy) {chat.open(key,private); closeDrawer()}
    }
    val microphone=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if(allowed && dictation?.downloaded==true) call.start(chat,dictation.model) else call.denied()
    }
    // La notification de progression est un confort : le téléchargement démarre même si elle est refusée.
    val notices=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun fetch(model:fr.minot.ai.AiModel) {
        models.download(model)
        if(android.os.Build.VERSION.SDK_INT>=33 && !prefs.getBoolean("notices",false)) {
            prefs.edit { putBoolean("notices",true) }
            notices.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun talk() {
        when {
            active?.downloaded!=true -> browse(0)
            dictation?.downloaded!=true -> browse(1,dictation?.model?.id)
            else -> microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(incoming,busy,id,catalog.isEmpty()) {
        if(incoming==null || busy || catalog.isEmpty()) return@LaunchedEffect
        handled()
        home()
        closeDrawer()
        when(incoming) {
            is Incoming.Link -> {
                val old=drafts[id].orEmpty().trimEnd()
                drafts[id]=old.ifBlank { "Résume cette page" }+"\n"+incoming.url
                online=true
            }
            is Incoming.Text -> {
                // Un texte venu d’ailleurs ouvre une discussion neuve. Il reste à l’utilisateur de dire quoi en faire.
                if(chatState.current.messages.isNotEmpty()) chat.open(null)
                drafts[chat.state.value.current.id]=quoted(incoming.text)
            }
            is Incoming.Files -> incoming.uris.forEach(chat::attach)
            is Incoming.Detector -> page=Page.Detector
            is Incoming.Shortcut -> when(incoming.kind) {
                Quick.CHAT -> if(chatState.current.messages.isNotEmpty() || hidden) chat.open(null)
                Quick.PRIVATE -> chat.open(null,private=true)
                Quick.VOICE -> talk()
                Quick.PHOTO -> page=Page.Camera
            }
        }
    }
    LaunchedEffect(mic.result) {
        mic.result?.let { words ->
            drafts[id]=listOf(drafts[id].orEmpty().trimEnd(),words).filter { it.isNotBlank() }.joinToString(" ")
            voice.reset()
        }
    }
    MinotTheme(dark,options.motion,options.theme==3) {
        CompositionLocalProvider(Haptics provides options.haptics, Calm provides (chatState.preparing || chatState.loading || chatState.replying && chatState.accelerator==fr.minot.ai.Accelerator.GPU)) {
        val duration=if(options.motion) 220 else 0
        Surface(Modifier.fillMaxSize(),color=colors.background) {
            if(calling.on) {
                Box(Modifier.fillMaxSize()) {
                    CallScreen(calling,chatState.ask,call::mouth,call::tap,call::mute,call::hangUp,{ agree,always -> chat.answerAsk(agree,always) },chatState.action,chat::answerAction,chatState.gate,chat::answerGate)
                }
                BackHandler { call.hangUp() }
                return@Surface
            }
            ModalNavigationDrawer(
                drawerState=drawer,
                gesturesEnabled=(page==Page.Chat && mic.mode==Mic.Idle),
                drawerContent={
                    ModalDrawerSheet(drawerContainerColor=colors.background,drawerShape=androidx.compose.ui.graphics.RectangleShape,modifier=Modifier.widthIn(max=340.dp).fillMaxWidth(.88f)) {
                        LibraryDrawer(shelf,busy,drawer.targetValue==DrawerValue.Open,{ changeThread(it) },{ changeThread(null,true) },{ key ->
                            drafts.remove(key);chat.delete(key)
                        },chat::rename,chat::pin,{closeDrawer();page=Page.Shelf},{browse(0)},{closeDrawer();page=Page.Memory},{closeDrawer();page=Page.Settings},::closeDrawer)
                    }
                }
            ) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .statusBarsPadding().navigationBarsPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                    AnimatedContent(
                        targetState=page,
                        modifier=Modifier.widthIn(max=680.dp).fillMaxSize(),
                        transitionSpec={
                            val dir=if(targetState==Page.Chat || initialState==Page.Bench || initialState==Page.Detector) -1 else 1
                            if(!options.motion || initialState==Page.Welcome) EnterTransition.None togetherWith ExitTransition.None
                            else (slideInHorizontally(spring(.9f,380f)) { it*dir/3 }+fadeIn(tween(duration))) togetherWith (slideOutHorizontally(spring(.95f,380f)) { -it*dir/6 }+fadeOut(tween(duration/2)))
                        }, label="écran"
                    ) { screen ->
                        when(screen) {
                            Page.Welcome -> Welcome(catalog,ram,remember { app.facts.firstName.orEmpty() },{ name,model ->
                                if(name.isNotBlank()) app.facts.add("Prénom : "+name.trim())
                                if(model!=null) {
                                    if(!model.selected && !busy) { models.select(model.model);chat.switched() }
                                    if(!model.downloaded && !model.downloading) fetch(model.model)
                                }
                                curtain=::home
                            },{ mode,finder -> app.settings.update { it.copy(web=mode,finder=finder) } }) { browse(0) }
                            Page.Chat -> ChatPage(
                                chat,if(calling.error!=null) chatState.copy(error=calling.error) else chatState,voice,mic,active,dictation,
                                drafts[id].orEmpty(),{call.dismiss();drafts[id]=it},online,{online=it},
                                ChatRoutes({ scope.launch { drawer.open() } }, {changeThread(null)},
                                    {browse(0)},{browse(3)}, {browse(1,dictation?.model?.id)},
                                    {active?.let { if(it.downloading) models.cancel(it.model) else fetch(it.model) } },
                                    {page=Page.Camera},::talk,{page=Page.Shelf},{ changeThread(it) },{ item ->
                                        if(!busy) { app.settings.update { it.copy(auto=false) }; if(!item.selected) { models.select(item.model);chat.switched() } }
                                    },{page=Page.Connectors}),catalog
                            )
                            Page.Models -> ModelsPage(models,catalog,tab,{tab=it},detail,{detail=it},busy,
                                onUse={ item ->
                                    models.select(item.model)
                                    if (item.model.role==ModelRole.CONVERSATION && !item.selected) chat.switched()
                                    home()
                                },onRemove={ item ->
                                    if(item.model.id==chatState.loaded) chat.unload()
                                    models.delete(item.model)
                                },fetch=::fetch,back=::home,detect={ detail=null;page=Page.Detector })
                            Page.Settings -> SettingsPage(app,call,catalog,section,{section=it},SettingsRoutes({page=Page.Memory},{page=Page.Bench},{browse(2)},updates::checkNow,
                                if(chatState.loaded!=null && !busy) chat::unload else null,::home,{page=Page.Welcome},{page=Page.Connectors}))
                            Page.Connectors -> ConnectorsPage(app,(active?.model?.sizeBytes ?: 0)>ChatViewModel.AGENT,{ example ->
                                if(chatState.current.messages.isNotEmpty() && !busy) chat.open(null)
                                drafts[chat.state.value.current.id]=example
                                home()
                            },::home)
                            Page.Memory -> MemoryPage(app,chatState.recent.size,busy,chat::deleteAll,::home,chat::startLearning)
                            Page.Shelf -> catalog.firstOrNull { it.model.role==ModelRole.MEANING }.let { m -> ShelfPage(app,m,{ m?.let { fetch(it.model) } },{ m?.let { models.cancel(it.model) } },::home) }
                            Page.Bench -> BenchPage(active?.takeIf { it.downloaded }?.model,busy) { page=Page.Settings }
                            Page.Detector -> DetectorPage(catalog,busy,::fetch,{ models.cancel(it) },{ item ->
                                models.select(item.model)
                                if(item.model.role==ModelRole.CONVERSATION && !item.selected) chat.switched()
                            }) { page=Page.Models }
                            Page.Camera -> CameraScreen({ chat.attachPhoto(it);home() },::home)
                        }
                    }
                }
            }
            BackHandler(enabled=drawer.isOpen || page!=Page.Chat && page!=Page.Welcome || mic.mode!=Mic.Idle) {
                when {
                    drawer.isOpen -> closeDrawer()
                    mic.mode!=Mic.Idle -> voice.cancel()
                    detail!=null -> detail=null
                    page==Page.Bench -> page=Page.Settings
                    page==Page.Detector -> page=Page.Models
                    page==Page.Settings && section!=null -> section=null
                    else -> home()
                }
            }
            Curtain(curtain!=null,{ curtain?.invoke() }) { curtain=null }
            AppUpdateDialog(update,updates::dismiss,updates::startUpdate,updates::checkNow,updates::cancelDownload)
        }
        }
    }
}
